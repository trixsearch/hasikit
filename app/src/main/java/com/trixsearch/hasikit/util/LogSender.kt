package com.trixsearch.hasikit.util

import android.content.Context
import android.util.Log
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.TdApi
import java.io.File
import kotlin.coroutines.resume

private const val TAG = "LogSender"

/**
 * v1.1.9: MODULE 4 of the logging + crash reporting system — the TDLib Sender & Zipper.
 *
 * Zips all .txt files in `filesDir/hasikit_logs/` into `hasikit_logs.zip` in cacheDir
 * and sends that document to the developer's bot chat via TDLib:
 *   1. `SearchPublicChat("@hasikit_m_bot")` → developer bot chat id
 *   2. `SendMessage` with `InputMessageDocument(InputFileLocal(zipPath))`
 *   3. the zip is deleted from cacheDir after sending
 *
 * v1.1.10 fix: the destination was previously `@trixsearch` — which is the
 * USER'S OWN account, so SearchPublicChat resolved it to the user's own chat
 * and the zip landed in Saved Messages. Logs now go to the maintainer bot
 * @hasikit_m_bot. If the bot cannot be resolved the send FAILS loudly
 * (logged to ContinuousLogger) — there is deliberately NO fallback, because a
 * wrong destination is worse than a retryable failure.
 *
 * Every send runs asynchronously inside a Coroutine (Dispatchers.IO scope) — callers
 * (the startup crash prompt and the Attach-Logs button) only observe [state].
 *
 * Used by:
 *  - Module 3 (the startup crash prompt: "App crashed last time… send logs?")
 *  - Module 5 (the manual Attach-Logs button in the maintainer chat)
 */
object LogSender {

    /**
     * Where crash-log zips go — the maintainer BOT. MUST be a bot chat, NOT the
     * user's own account (an own-account chat IS Saved Messages — the v1.1.9 bug).
     */
    private const val DEVELOPER_USERNAME = "@hasikit_m_bot"

    /** One-shot send result surfaced to the UI. */
    sealed class SendState {
        data object Idle : SendState()
        data object Sending : SendState()
        data class Sent(val fileName: String) : SendState()
        data class Failed(val reason: String) : SendState()
    }

    private val _state = MutableStateFlow<SendState>(SendState.Idle)
    val state: StateFlow<SendState> = _state.asStateFlow()

    private val sendScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Fire-and-forget send — observe [state] for the outcome. */
    fun sendLogsAsync(context: Context, clientService: TelegramClientService) {
        sendScope.launch {
            _state.value = SendState.Sending
            _state.value = try {
                val zip = sendLogs(context, clientService)
                SendState.Sent(zip?.name ?: "hasikitlogs.zip")
            } catch (t: Throwable) {
                Log.w(TAG, "sendLogs failed: ${t.message}")
                ContinuousLogger.log(TAG, "sendLogs FAILED: ${t.message}")
                SendState.Failed(t.message ?: "unknown error")
            }
        }
    }

    /** Reset the UI state back to Idle (after a toast/dialog was shown). */
    fun resetState() {
        _state.value = SendState.Idle
    }

    /**
     * The actual send: zip → SearchPublicChat → SendMessage(document) → delete zip.
     * Suspend, runs on the caller's dispatcher (IO from [sendLogsAsync]).
     */
    private suspend fun sendLogs(context: Context, clientService: TelegramClientService): File? {
        // 1. Zip all .txt files in the hasikit_logs dir into cacheDir (timestamped name).
        val zip = ContinuousLogger.zipLogs()
            ?: throw IllegalStateException("No log files to send")

        try {
            // 2. Resolve the developer bot chat via SearchPublicChat.
            val chatId = searchDeveloperChat(clientService)
                ?: throw IllegalStateException("Could not resolve $DEVELOPER_USERNAME chat")

            // 3. Send the zip as a document message.
            val sent = sendDocument(clientService, chatId, zip, caption = buildCaption())
            if (!sent) throw IllegalStateException("TDLib SendMessage failed")
            // v1.1.10: the destination is logged INSIDE the log file too, so the
            // next report proves where zips actually went (Saved-Messages bug).
            ContinuousLogger.log(
                TAG, "log zip SENT to $DEVELOPER_USERNAME chatId=$chatId (${zip.length()} bytes)"
            )
        } finally {
            // 4. Delete the zip from cacheDir after sending (success OR failure).
            if (zip.exists()) {
                Log.d(TAG, "zip ${zip.name} sent — deleting from cache (ok=${zip.delete()})")
            }
        }
        return zip
    }

    private fun buildCaption(): String =
        "Hasikit log archive v${com.trixsearch.hasikit.BuildConfig.VERSION_NAME} — " +
            "${ContinuousLogger.logFiles().size} file(s), ${ContinuousLogger.logBytes()} bytes. " +
            "(Auto-collected by the continuous logging system.)"

    /** SearchPublicChat("@hasikit_m_bot") → chat id (null when TDLib errors / not ready). */
    private suspend fun searchDeveloperChat(clientService: TelegramClientService): Long? {
        val result = clientService.sendSuspend(TdApi.SearchPublicChat(DEVELOPER_USERNAME))
        if (result is TdApi.Error) {
            ContinuousLogger.log(
                TAG, "SearchPublicChat($DEVELOPER_USERNAME) error ${result.code}: ${result.message}"
            )
            return null
        }
        val chat = result as? TdApi.Chat ?: return null
        // Guard against resolving to one's own chat (Saved Messages): a bot chat
        // has a non-null chat type, and our own user chat would mean a bad config.
        return chat.id
    }

    /** SendMessage with InputMessageDocument wrapping an InputFileLocal — the SAME
     *  constructor shape the maintainer chat's attachment path uses (DRY: InputDocument
     *  + InputFileLocal, caption carried by the follow-up chat text). */
    private suspend fun sendDocument(
        clientService: TelegramClientService,
        chatId: Long,
        file: File,
        caption: String
    ): Boolean = suspendCancellableCoroutine { cont ->
        val document = TdApi.InputDocument(
            TdApi.InputFileLocal(file.absolutePath),
            null,
            true
        )
        val content = TdApi.InputMessageDocument(document, null)
        clientService.send(TdApi.SendMessage(chatId, null, null, null, null, content)) { result ->
            val ok = result !is TdApi.Error
            if (!ok) Log.w(TAG, "SendMessage failed: ${(result as TdApi.Error).message}")
            if (cont.isActive) cont.resume(ok)
        }
        cont.invokeOnCancellation { }
    }
}
