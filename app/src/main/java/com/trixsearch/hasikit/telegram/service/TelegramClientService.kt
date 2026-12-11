package com.trixsearch.hasikit.telegram.service

import android.content.Context
import android.util.Log
import com.trixsearch.hasikit.BuildConfig
import com.trixsearch.hasikit.BuildConfig.TELEGRAM_API_HASH
import com.trixsearch.hasikit.BuildConfig.TELEGRAM_API_ID
import com.trixsearch.hasikit.telegram.config.TelegramSourceConfig
import com.trixsearch.hasikit.telegram.domain.model.AuthResult
import com.trixsearch.hasikit.telegram.domain.model.TelegramUser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "TelegramClientService"

// TDLib download priorities (docs: 1–32, higher = downloaded earlier).
// W2 fix — previous code inverted these (playback at 1 while thumbnails ran at 32).
object TdlibPriorities {
    /** Active playback window / foreground download — must preempt everything. */
    const val PLAYBACK = 32
    /** Background user-initiated download. */
    const val ACTIVE_DOWNLOAD = 28
    /** Thumbnails / profile photos — decorative, must never preempt playback. */
    const val THUMBNAIL = 5
}

/**
 * Typed FLOOD_WAIT / Too Many Requests error — W6 fix.
 * TDLib surfaces 429 with "Too Many Requests: retry after N".
 */
class TelegramFloodWaitException(val retryAfterSeconds: Int) :
    Exception("FLOOD_WAIT: retry after $retryAfterSeconds seconds")

@Singleton
class TelegramClientService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val config: TelegramSourceConfig
) {
    @Volatile private var client: Client? = null

    @Volatile private var currentAuthState: TdApi.AuthorizationState? = null

    // Single pending slot — only one coroutine waits at a time
    @Volatile private var pendingAuthHandler: ((TdApi.AuthorizationState) -> Unit)? = null

    private val tdlibDbDir: String
        get() = File(context.filesDir, "tdlib").absolutePath

    // ── UpdateFile event pipeline (W3 fix) ────────────────────────────────────
    // TDLib pushes download progress as TdApi.UpdateFile events. Previously these
    // fell into `else -> Unit` and were dropped; everything polled GetFile at 1 Hz.
    // ExtraBufferCapacity so the TDLib thread never blocks on a slow collector.
    private val _fileUpdates = MutableSharedFlow<TdApi.File>(
        replay = 64, extraBufferCapacity = 256
    )

    /** Live download progress for every file TDLib is touching, event-driven. */
    val fileUpdates: SharedFlow<TdApi.File> = _fileUpdates.asSharedFlow()

    // Current truth per file — kept fresh by UpdateFile events (W3).
    private val fileStates = ConcurrentHashMap<Int, TdApi.File>()

    // No-replay change signal per fileId — collectors only see future events,
    // so waiters can block until the next real change without replay-looping.
    private val _fileChanges = MutableSharedFlow<Int>(extraBufferCapacity = 256)
    val fileChanges: SharedFlow<Int> = _fileChanges.asSharedFlow()

    // ── New-message event pipeline (PDF request: IMDb/TMDB bot replies) ────────
    // TDLib pushes incoming messages as UpdateNewMessage; previously dropped in
    // `else -> Unit`. ChatId + the raw message are emitted so repositories can
    // await a bot reply (e.g. @IMDbxTMDB movie info) without polling.
    private val _newMessages = MutableSharedFlow<Pair<Long, TdApi.Message>>(extraBufferCapacity = 64)
    val newMessages: SharedFlow<Pair<Long, TdApi.Message>> = _newMessages.asSharedFlow()

    /** Latest known state of a TDLib file, or null if never seen. */
    fun getFileState(fileId: Int): TdApi.File? = fileStates[fileId]

    /** Synchronous GetFile — refreshes the cached state and returns it. */
    suspend fun getFile(fileId: Int): TdApi.File? {
        val result = suspendCancellableCoroutine<TdApi.Object?> { cont ->
            send(TdApi.GetFile(fileId)) { r -> cont.resume(r) }
            cont.invokeOnCancellation {}
        }
        val f = result as? TdApi.File
        if (f != null) fileStates[fileId] = f
        return f
    }

    /**
     * Blocks (suspending) until the predicate holds for the latest state of [fileId],
     * or the timeout expires. Returns the satisfying state or null on timeout.
     * Used by TdlibStreamDataSource to await byte availability.
     */
    suspend fun awaitFileState(
        fileId: Int,
        timeoutMs: Long,
        predicate: (TdApi.File) -> Boolean
    ): TdApi.File? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            fileStates[fileId]?.let { f -> if (predicate(f)) return f }
            val waited = withTimeoutOrNull(1_000L) {
                _fileChanges.first { it == fileId }
            }
            // On 1 s of silence, refresh the state via GetFile — covers the case where
            // the subscription raced between the map check and the flow collection.
            if (waited == null) getFile(fileId)?.let { f -> if (predicate(f)) return f }
        }
        return fileStates[fileId]?.takeIf(predicate)
    }

    // ── Init ──────────────────────────────────────────────────────────────────

    fun initClient() {
        try {
            Client.execute(TdApi.SetLogVerbosityLevel(1))
        } catch (e: Client.ExecutionException) {
            Log.w(TAG, "SetLogVerbosityLevel failed: ${e.message}")
        }
        createClient()
    }

    private fun createClient() {
        Log.d(TAG, "createClient — previous=${client != null}")
        client = Client.create(
            { update -> handleUpdate(update) },
            { e -> Log.e(TAG, "TDLib update exception", e) },
            { e -> Log.e(TAG, "TDLib default exception", e) }
        )
    }

    private fun handleUpdate(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> {
                val state = update.authorizationState
                currentAuthState = state
                Log.d(TAG, "AUTH_STATE=${state::class.java.simpleName}")

                when (state) {
                    is TdApi.AuthorizationStateWaitTdlibParameters -> sendTdlibParameters()
                    is TdApi.AuthorizationStateWaitPhoneNumber     -> Log.i(TAG, "AUTH_WAIT_PHONE")
                    is TdApi.AuthorizationStateWaitCode            -> Log.i(TAG, "AUTH_WAIT_CODE")
                    is TdApi.AuthorizationStateWaitPassword        -> Log.i(TAG, "AUTH_WAIT_PASSWORD")
                    is TdApi.AuthorizationStateReady               -> Log.i(TAG, "AUTH_READY")
                    is TdApi.AuthorizationStateLoggingOut          -> Log.i(TAG, "AUTH_LOGGING_OUT")
                    is TdApi.AuthorizationStateClosed -> {
                        Log.i(TAG, "AUTH_CLOSED")
                        // Deliver CLOSED to any pending handler BEFORE creating a new client.
                        // This lets logout() resolve cleanly without racing against the new client.
                        pendingAuthHandler?.invoke(state)
                        pendingAuthHandler = null
                        createClient()
                        return // handler already invoked above — skip the invoke at the bottom
                    }
                    else -> Unit
                }

                pendingAuthHandler?.invoke(state)
            }
            is TdApi.UpdateOption -> {
                if (update.name == "version" && update.value is TdApi.OptionValueString) {
                    Log.i(TAG, "TDLIB_VERSION=${(update.value as TdApi.OptionValueString).value}")
                }
            }
            is TdApi.UpdateFile -> {
                // W3: route download progress into the flow instead of dropping it.
                val f = update.file
                fileStates[f.id] = f
                _fileUpdates.tryEmit(f)
                _fileChanges.tryEmit(f.id)
            }
            is TdApi.UpdateNewMessage -> {
                // PDF request: route incoming messages so the IMDb/TMDB bot reply
                // can be awaited event-driven (chatId → message).
                val chatId = update.message.chatId
                if (chatId != 0L) _newMessages.tryEmit(chatId to update.message)
            }
            else -> Unit
        }
    }

    private fun sendTdlibParameters() {
        val dbDir = tdlibDbDir
        val filesDir = File(dbDir, "files").absolutePath
        File(dbDir).mkdirs()
        File(filesDir).mkdirs()

        Log.i(TAG, "SetTdlibParameters — " +
            "API_ID=$TELEGRAM_API_ID " +
            "API_HASH_PRESENT=${TELEGRAM_API_HASH.isNotBlank()} " +
            "databaseDirectory=$dbDir " +
            "filesDirectory=$filesDir " +
            "useMessageDatabase=true " +
            "useSecretChats=false"
        )

        client?.send(
            TdApi.SetTdlibParameters().apply {
                databaseDirectory = dbDir
                this.filesDirectory = filesDir
                useMessageDatabase = true
                useSecretChats = false
                apiId = TELEGRAM_API_ID
                apiHash = TELEGRAM_API_HASH
                systemLanguageCode = "en"
                deviceModel = android.os.Build.MODEL
                applicationVersion = BuildConfig.VERSION_NAME
            }
        ) { result ->
            if (result is TdApi.Error) {
                Log.e(TAG, "SetTdlibParameters error ${result.code}: ${result.message}")
            } else {
                Log.d(TAG, "SetTdlibParameters OK")
            }
            // v1.1.2 max-bandwidth request: raise TDLib's per-file parallel part count so
            // a single download can saturate the connection (observed: one file capped
            // at ~4 MB/s while two files together pulled 8 MB/s — each transfer was
            // individually limited by its part/connection count). Best-effort: unknown
            // option names on older TDLib builds are answered with an Error here and
            // ignored — they never abort startup.
            setOptionBestEffort("download_multipart_max_count", TdApi.OptionValueInteger(16))
        }
    }

    /** Sets a TDLib option, swallowing errors (unknown option / wrong value type). */
    private fun setOptionBestEffort(name: String, value: TdApi.OptionValue) {
        client?.send(TdApi.SetOption(name, value)) { result ->
            if (result is TdApi.Error) {
                Log.w(TAG, "SetOption('$name') ignored — ${result.code}: ${result.message}")
            } else {
                Log.d(TAG, "SetOption('$name') OK")
            }
        }
    }

    // ── Auth ──────────────────────────────────────────────────────────────────

    suspend fun sendCode(phoneNumber: String): AuthResult {
        Log.d(TAG, "sendCode phone=$phoneNumber currentState=${currentAuthState?.javaClass?.simpleName}")
        val cleaned = phoneNumber.filter { it.isDigit() || it == '+' }
        if (cleaned.length < 7) return AuthResult.Failure("Invalid phone number format")

        if (currentAuthState !is TdApi.AuthorizationStateWaitPhoneNumber) {
            Log.d(TAG, "sendCode — waiting for WaitPhoneNumber")
            val reached = waitForState { it is TdApi.AuthorizationStateWaitPhoneNumber }
            if (!reached) return AuthResult.Failure("TDLib did not reach WaitPhoneNumber state")
        }

        return suspendCancellableCoroutine { cont ->
            pendingAuthHandler = handler@{ state ->
                when (state) {
                    is TdApi.AuthorizationStateWaitCode -> {
                        pendingAuthHandler = null
                        Log.d(TAG, "sendCode — WaitCode received")
                        cont.resume(AuthResult.CodeSent(phoneCodeHash = ""))
                    }
                    is TdApi.AuthorizationStateWaitPassword -> {
                        pendingAuthHandler = null
                        cont.resume(AuthResult.Failure("2FA password required — not supported yet"))
                    }
                    is TdApi.AuthorizationStateClosed -> {
                        // handler already cleared in handleUpdate before createClient()
                        if (cont.isActive) cont.resume(AuthResult.Failure("TDLib client closed unexpectedly"))
                    }
                    else -> return@handler
                }
            }
            Log.d(TAG, "sendCode — sending SetAuthenticationPhoneNumber")
            client?.send(TdApi.SetAuthenticationPhoneNumber(cleaned, null)) { result ->
                if (result is TdApi.Error) {
                    pendingAuthHandler = null
                    Log.e(TAG, "SetAuthenticationPhoneNumber error ${result.code}: ${result.message}")
                    if (cont.isActive) cont.resume(AuthResult.Failure(result.message))
                }
            }
            cont.invokeOnCancellation { pendingAuthHandler = null }
        }
    }

    suspend fun verifyCode(phoneNumber: String, phoneCodeHash: String, code: String): AuthResult {
        Log.d(TAG, "verifyCode phone=$phoneNumber")
        return suspendCancellableCoroutine { cont ->
            pendingAuthHandler = handler@{ state ->
                when (state) {
                    is TdApi.AuthorizationStateReady -> {
                        pendingAuthHandler = null
                        client?.send(TdApi.GetMe()) { meResult ->
                            if (meResult is TdApi.User) {
                                cont.resume(AuthResult.Success(meResult.toTelegramUser()))
                            } else {
                                cont.resume(AuthResult.Failure("Login succeeded but GetMe failed"))
                            }
                        }
                    }
                    is TdApi.AuthorizationStateWaitPassword -> {
                        pendingAuthHandler = null
                        cont.resume(AuthResult.Failure("2FA password required — not supported yet"))
                    }
                    is TdApi.AuthorizationStateClosed -> {
                        if (cont.isActive) cont.resume(AuthResult.Failure("TDLib client closed unexpectedly"))
                    }
                    else -> return@handler
                }
            }
            client?.send(TdApi.CheckAuthenticationCode(code)) { result ->
                if (result is TdApi.Error) {
                    pendingAuthHandler = null
                    Log.e(TAG, "CheckAuthenticationCode error ${result.code}: ${result.message}")
                    if (cont.isActive) cont.resume(AuthResult.Failure(result.message))
                }
            }
            cont.invokeOnCancellation { pendingAuthHandler = null }
        }
    }

    suspend fun exportSession(): String = tdlibDbDir

    /**
     * Called during session restore. TDLib may still be cycling through
     * WaitTdlibParameters when this is called — wait for a stable state first.
     */
    suspend fun importSession(sessionString: String): TelegramUser? {
        Log.d(TAG, "importSession dbDir=$sessionString")
        if (!File(sessionString).exists()) {
            Log.w(TAG, "importSession — db dir missing")
            return null
        }
        // Wait until TDLib is no longer in the parameters/initialising states
        val stableState = waitForStableAuthState()
        Log.d(TAG, "importSession — stable state=${stableState?.javaClass?.simpleName}")

        return when (stableState) {
            is TdApi.AuthorizationStateReady -> {
                suspendCancellableCoroutine { cont ->
                    client?.send(TdApi.GetMe()) { meResult ->
                        cont.resume(if (meResult is TdApi.User) meResult.toTelegramUser() else null)
                    }
                    cont.invokeOnCancellation {}
                }
            }
            else -> null
        }
    }

    suspend fun logout() {
        Log.d(TAG, "logout — currentState=${currentAuthState?.javaClass?.simpleName}")
        suspendCancellableCoroutine { cont ->
            pendingAuthHandler = handler@{ state ->
                // Resolve as soon as TDLib confirms the session is closed.
                // AUTH_CLOSED handler in handleUpdate clears pendingAuthHandler and
                // calls createClient() — so this lambda fires, then the slot is cleared.
                if (state is TdApi.AuthorizationStateClosed) {
                    if (cont.isActive) cont.resume(Unit)
                }
                // Also resolve if TDLib skips straight to WaitPhoneNumber (rare)
                if (state is TdApi.AuthorizationStateWaitPhoneNumber) {
                    pendingAuthHandler = null
                    if (cont.isActive) cont.resume(Unit)
                }
            }
            client?.send(TdApi.LogOut()) { result ->
                if (result is TdApi.Error) {
                    Log.e(TAG, "LogOut error ${result.code}: ${result.message}")
                    pendingAuthHandler = null
                    if (cont.isActive) cont.resume(Unit)
                }
            }
            cont.invokeOnCancellation { pendingAuthHandler = null }
        }
        Log.d(TAG, "logout — complete, new state=${currentAuthState?.javaClass?.simpleName}")
    }

    // ── Media access ──────────────────────────────────────────────────────────

    /**
     * Exposes the live TDLib client for use by media repositories.
     * Only valid when [currentAuthState] is [TdApi.AuthorizationStateReady].
     */
    fun getClient(): Client? = client

    fun isReady(): Boolean = currentAuthState is TdApi.AuthorizationStateReady

    /**
     * Send a TDLib request and deliver the result to [handler].
     * Logs an error if the client is null or not ready.
     */
    fun send(query: TdApi.Function<*>, handler: Client.ResultHandler) {
        val c = client
        if (c == null) {
            Log.e(TAG, "send() called but client is null — query=${query::class.java.simpleName}")
            // Deliver an error so suspendCancellableCoroutine callers don't hang forever
            handler.onResult(TdApi.Error(500, "TDLib client not initialised"))
            return
        }
        @Suppress("UNCHECKED_CAST")
        c.send(query as TdApi.Function<TdApi.Object>, handler)
    }

    /**
     * Send a TDLib request and suspend for its result, mapping 429 FLOOD_WAIT into
     * [TelegramFloodWaitException] (W6) so callers can back off deterministically.
     * Awaits are best-effort; TDLib always answers, so no separate timeout is needed here —
     * callers that need a wall-clock bound wrap this in withTimeout.
     */
    suspend fun sendSuspend(query: TdApi.Function<*>): TdApi.Object = suspendCancellableCoroutine { cont ->
        send(query) { result ->
            if (result is TdApi.Error && result.code == 429) {
                val retryAfter = parseRetryAfterSeconds(result.message)
                Log.w(TAG, "FLOOD_WAIT code=429 retryAfter=${retryAfter}s msg=${result.message}")
                cont.resumeWithException(TelegramFloodWaitException(retryAfter))
                return@send
            }
            cont.resume(result)
        }
        cont.invokeOnCancellation {}
    }

    /** Parses "Too Many Requests: retry after N" — W6. */
    private fun parseRetryAfterSeconds(message: String): Int {
        val match = Regex("retry after (\\d+)", RegexOption.IGNORE_CASE).find(message)
        return match?.groupValues?.get(1)?.toIntOrNull() ?: 30
    }

    /**
     * v1.1.10 PLAYER FIX: fetch a message by (chatId, messageId). Chat and message ids
     * are STABLE across TDLib restarts — unlike file ids, which are only valid inside
     * the TDLib session that created them. This is the recovery path that turns a
     * stale cached file id back into a fresh one: read the message, take the
     * document/video file it carries, use THAT file id.
     */
    suspend fun getMessage(chatId: Long, messageId: Long): TdApi.Message? {
        val result = sendSuspend(TdApi.GetMessage(chatId, messageId))
        if (result is TdApi.Error) {
            Log.w(TAG, "GetMessage($chatId, $messageId) error ${result.code}: ${result.message}")
            return null
        }
        return result as? TdApi.Message
    }

    /**
     * v1.1.10 PLAYER FIX: extracts the media file id carried by a message
     * (MessageVideo → video.video.id, MessageDocument → document.document.id).
     */
    fun mediaFileIdOf(message: TdApi.Message): Long? = when (val content = message.content) {
        is TdApi.MessageVideo -> content.video.video.id.toLong()
        is TdApi.MessageDocument -> content.document.document.id.toLong()
        else -> null
    }

    /**
     * Downloads the current user's profile photo small thumbnail.
     * TDLib caches the file locally — subsequent calls return the same path without re-downloading.
     */
    suspend fun loadProfilePhoto(): String? = suspendCancellableCoroutine { cont ->
        client?.send(TdApi.GetMe()) { meResult ->
            if (meResult !is TdApi.User || meResult.profilePhoto == null) {
                cont.resume(null)
                return@send
            }
            val smallFileId = meResult.profilePhoto!!.small.id
            // Check if already downloaded locally — avoid redundant network call
            client?.send(TdApi.GetFile(smallFileId)) { fileResult ->
                if (fileResult is TdApi.File && fileResult.local.isDownloadingCompleted && fileResult.local.path.isNotBlank()) {
                    cont.resume(fileResult.local.path)
                    return@send
                }
                // W2 fix: thumbnails must NOT preempt media playback — use THUMBNAIL (low) priority.
                client?.send(TdApi.DownloadFile(smallFileId, TdlibPriorities.THUMBNAIL, 0, 0, true)) { dlResult ->
                    cont.resume(if (dlResult is TdApi.File && dlResult.local.path.isNotBlank()) dlResult.local.path else null)
                }
            }
        }
        cont.invokeOnCancellation {}
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private suspend fun waitForState(predicate: (TdApi.AuthorizationState) -> Boolean): Boolean {
        currentAuthState?.let { if (predicate(it)) return true }
        return suspendCancellableCoroutine { cont ->
            pendingAuthHandler = handler@{ state ->
                when {
                    predicate(state) -> {
                        pendingAuthHandler = null
                        if (cont.isActive) cont.resume(true)
                    }
                    // AUTH_CLOSED triggers createClient() → new cycle → keep waiting
                    state is TdApi.AuthorizationStateClosed -> return@handler
                    else -> return@handler
                }
            }
            cont.invokeOnCancellation { pendingAuthHandler = null }
        }
    }

    /**
     * Waits until TDLib is past the initialisation phase.
     * Returns the first state that is not WaitTdlibParameters.
     */
    private suspend fun waitForStableAuthState(): TdApi.AuthorizationState? {
        val current = currentAuthState
        if (current != null && current !is TdApi.AuthorizationStateWaitTdlibParameters) {
            return current
        }
        return suspendCancellableCoroutine { cont ->
            pendingAuthHandler = handler@{ state ->
                if (state !is TdApi.AuthorizationStateWaitTdlibParameters) {
                    pendingAuthHandler = null
                    if (cont.isActive) cont.resume(state)
                }
            }
            cont.invokeOnCancellation { pendingAuthHandler = null }
        }
    }
}

// ── Extension ─────────────────────────────────────────────────────────────────

private fun TdApi.User.toTelegramUser() = TelegramUser(
    id = id.toLong(),
    firstName = firstName,
    lastName = lastName,
    username = usernames?.activeUsernames?.firstOrNull(),
    phoneNumber = phoneNumber,
    // profilePhotoUrl populated separately via loadProfilePhoto() after auth
    profilePhotoUrl = null
)
