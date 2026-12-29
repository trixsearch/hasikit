package com.trixsearch.hasikit.telegram.data.repository

import android.util.Log
import com.trixsearch.hasikit.telegram.config.TelegramSource
import com.trixsearch.hasikit.telegram.domain.model.TelegramMedia
import com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository
import com.trixsearch.hasikit.telegram.service.TdlibPriorities
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

private const val TAG = "TelegramChannelRepo"

/**
 * v1.1.14: how far getChannelMedia looks BACK (older) past a page edge for the
 * info post that sits above the page's oldest videos. One extra TDLib call,
 * bounded — the user's pattern is an info block a few messages above its video
 * variants, so 12 comfortably covers it without attaching a different movie's
 * info block.
 */
private const val LOOKBACK_MESSAGES = 12

/**
 * v1.1.15: how many messages above a file "View Info" scans for a NAME-MATCHING
 * info post (InfoMatcher). 6 comfortably covers an info block + a couple of
 * stray notes between the block and the file.
 */
private const val INFO_ABOVE_SCAN = 6

// Extracted from searchChannelMedia local scope to avoid duplicate JVM class name in suspend function
private data class SearchBatchResult(val media: List<TelegramMedia>, val nextFromMessageId: Long)

private val SUPPORTED_MIME = setOf(
    "video/mp4", "video/x-matroska", "video/webm",
    "video/quicktime", "video/x-m4v"
)
private val SUPPORTED_EXT = setOf("mp4", "mkv", "webm", "mov", "m4v")

@Singleton
class TelegramChannelRepositoryImpl @Inject constructor(
    private val clientService: TelegramClientService
) : TelegramChannelRepository {

    // Cache resolved chatIds so we don't re-resolve on every app resume
    private val resolvedChatCache = ConcurrentHashMap<String, Long>()

    // ── Source resolution ─────────────────────────────────────────────────────

    override suspend fun resolveSource(source: TelegramSource): Result<Long> {
        // Return cached result immediately if available
        resolvedChatCache[source.identifier]?.let { cachedId ->
            Log.d(TAG, "resolveSource cache hit identifier=${source.identifier} chatId=$cachedId")
            return Result.success(cachedId)
        }

        val result = when {
            source.isChatId -> resolvePrivateChatId(
                chatId = source.identifier.toLong(),
                inviteLink = source.inviteLink,
                displayName = source.displayName
            )
            source.isInviteLink -> resolveByInviteLink(source.identifier)
            else -> resolvePublicUsername(source.username)
        }

        // Cache on success
        result.onSuccess { chatId ->
            resolvedChatCache[source.identifier] = chatId
            Log.i(TAG, "resolveSource cached identifier=${source.identifier} chatId=$chatId")
        }
        return result
    }

    /**
     * Resolves a private channel by numeric chatId.
     * Step 1: GetChat — works if TDLib already has this chat in local cache.
     * Step 2: Search user's accessible chats for a matching chatId.
     * Step 3: Force-load via CreatePrivateChat / supergroup lookup.
     * Step 4: Invite link fallback if provided.
     */
    private suspend fun resolvePrivateChatId(
        chatId: Long,
        inviteLink: String?,
        displayName: String
    ): Result<Long> {
        Log.d(TAG, "resolvePrivateChatId chatId=$chatId displayName=$displayName")

        // Step 1: GetChat — succeeds if TDLib has this chat cached
        val getChat = getChat(chatId)
        if (getChat.isSuccess) {
            val id = getChat.getOrThrow()
            Log.i(TAG, "resolvePrivateChatId step1 GetChat success chatId=$id")
            clientService.send(TdApi.OpenChat(id)) {}
            return Result.success(id)
        }
        Log.w(TAG, "resolvePrivateChatId step1 GetChat failed: ${getChat.exceptionOrNull()?.message}")

        // Step 2: Search user's accessible chats for matching chatId
        val accessibleChatId = findInAccessibleChats(chatId)
        if (accessibleChatId != null) {
            Log.i(TAG, "resolvePrivateChatId step2 found in accessible chats chatId=$accessibleChatId")
            clientService.send(TdApi.OpenChat(accessibleChatId)) {}
            return Result.success(accessibleChatId)
        }
        Log.w(TAG, "resolvePrivateChatId step2 chatId=$chatId not found in accessible chats")

        // Step 3: Force-load supergroup by extracting supergroup ID from chatId
        // TDLib supergroup chatId = -(1000000000000 + supergroupId)
        // Keep as Long — TdApi.CreateSupergroupChat expects Long
        val supergroupId = if (chatId < -1000000000000L) (-(chatId) - 1000000000000L) else 0L
        if (supergroupId > 0L) {
            Log.d(TAG, "resolvePrivateChatId step3 trying CreateSupergroupChat supergroupId=$supergroupId")
            val sgResult = createSupergroupChat(supergroupId)
            if (sgResult.isSuccess) {
                val id = sgResult.getOrThrow()
                Log.i(TAG, "resolvePrivateChatId step3 CreateSupergroupChat success chatId=$id")
                clientService.send(TdApi.OpenChat(id)) {}
                return Result.success(id)
            }
            Log.w(TAG, "resolvePrivateChatId step3 CreateSupergroupChat failed: ${sgResult.exceptionOrNull()?.message}")
        }

        // Step 4: Invite link fallback
        if (!inviteLink.isNullOrBlank()) {
            Log.d(TAG, "resolvePrivateChatId step4 trying invite link=$inviteLink")
            val inviteResult = resolveByInviteLink(inviteLink)
            if (inviteResult.isSuccess) {
                Log.i(TAG, "resolvePrivateChatId step4 invite link resolved chatId=${inviteResult.getOrThrow()}")
                return inviteResult
            }
            Log.w(TAG, "resolvePrivateChatId step4 invite link failed: ${inviteResult.exceptionOrNull()?.message}")
        }

        return Result.failure(Exception("Cannot access private channel chatId=$chatId displayName=$displayName"))
    }

    /** Forces TDLib to load a supergroup chat by its supergroup ID. */
    private suspend fun createSupergroupChat(supergroupId: Long): Result<Long> =
        suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.CreateSupergroupChat(supergroupId, false)) { result ->
                when (result) {
                    is TdApi.Chat -> cont.resume(Result.success(result.id))
                    is TdApi.Error -> cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    else -> cont.resume(Result.failure(Exception("Unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }

    /** Calls TdApi.GetChat and returns the chatId on success. */
    private suspend fun getChat(chatId: Long): Result<Long> =
        suspendCancellableCoroutine { cont ->
            Log.d(TAG, "getChat chatId=$chatId")
            clientService.send(TdApi.GetChat(chatId)) { result ->
                when (result) {
                    is TdApi.Chat -> {
                        Log.d(TAG, "getChat success id=${result.id} title=${result.title}")
                        cont.resume(Result.success(result.id))
                    }
                    is TdApi.Error -> {
                        Log.d(TAG, "getChat failed ${result.code}: ${result.message}")
                        cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    }
                    else -> cont.resume(Result.failure(Exception("getChat unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }

    /**
     * Fetches the user's accessible chats (GetChats) and checks if the target chatId is present.
     * This works for private channels the user has already joined.
     */
    private suspend fun findInAccessibleChats(targetChatId: Long): Long? =
        suspendCancellableCoroutine { cont ->
            // Load up to 500 chats from the user's chat list
            clientService.send(TdApi.GetChats(TdApi.ChatListMain(), 500)) { result ->
                when (result) {
                    is TdApi.Chats -> {
                        Log.d(TAG, "findInAccessibleChats total=${result.chatIds.size} chats loaded")
                        val found = result.chatIds.firstOrNull { it == targetChatId }
                        if (found != null) {
                            Log.d(TAG, "findInAccessibleChats found chatId=$found")
                        } else {
                            Log.d(TAG, "findInAccessibleChats chatId=$targetChatId not in list")
                        }
                        cont.resume(found)
                    }
                    is TdApi.Error -> {
                        Log.w(TAG, "findInAccessibleChats GetChats error ${result.code}: ${result.message}")
                        cont.resume(null)
                    }
                    else -> cont.resume(null)
                }
            }
            cont.invokeOnCancellation {}
        }

    /** Resolves a private invite link — checks if already joined, joins if not. */
    private suspend fun resolveByInviteLink(inviteLink: String): Result<Long> {
        Log.d(TAG, "resolveByInviteLink link=$inviteLink")
        return suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.CheckChatInviteLink(inviteLink)) { result ->
                when (result) {
                    is TdApi.ChatInviteLinkInfo -> {
                        val chatId = result.chatId
                        if (chatId != 0L) {
                            // Already a member — chatId is directly available
                            Log.i(TAG, "resolveByInviteLink already member chatId=$chatId title=${result.title}")
                            cont.resume(Result.success(chatId))
                        } else {
                            // Not a member — join the chat
                            Log.d(TAG, "resolveByInviteLink not a member, joining title=${result.title}")
                            clientService.send(TdApi.JoinChatByInviteLink(inviteLink)) { joinResult ->
                                when (joinResult) {
                                    is TdApi.Chat -> {
                                        Log.i(TAG, "resolveByInviteLink joined chatId=${joinResult.id}")
                                        cont.resume(Result.success(joinResult.id))
                                    }
                                    is TdApi.Error -> {
                                        Log.e(TAG, "resolveByInviteLink join error ${joinResult.code}: ${joinResult.message}")
                                        cont.resume(Result.failure(Exception("${joinResult.code}: ${joinResult.message}")))
                                    }
                                    else -> cont.resume(Result.failure(Exception("Unexpected join result: $joinResult")))
                                }
                            }
                        }
                    }
                    is TdApi.Error -> {
                        Log.e(TAG, "resolveByInviteLink CheckChatInviteLink error ${result.code}: ${result.message}")
                        cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    }
                    else -> cont.resume(Result.failure(Exception("Unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    /** Resolves a public channel by @username via SearchPublicChat. */
    override suspend fun resolveChannel(username: String): Result<Long> {
        Log.d(TAG, "resolveChannel username=$username")
        return suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.SearchPublicChat(username)) { result ->
                when (result) {
                    is TdApi.Chat -> {
                        val typeLabel = when (val type = result.type) {
                            is TdApi.ChatTypeSupergroup -> if (type.isChannel) "Channel" else "Supergroup"
                            is TdApi.ChatTypeBasicGroup -> "BasicGroup"
                            is TdApi.ChatTypePrivate -> "Private"
                            else -> "Unknown"
                        }
                        Log.i(TAG, "resolveChannel resolved id=${result.id} title=${result.title} type=$typeLabel")
                        cont.resume(Result.success(result.id))
                    }
                    is TdApi.Error -> {
                        Log.e(TAG, "resolveChannel error ${result.code}: ${result.message}")
                        cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    }
                    else -> cont.resume(Result.failure(Exception("Unexpected result: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    /** Resolves a source by username (public) — delegates to resolveChannel. */
    private suspend fun resolvePublicUsername(username: String): Result<Long> =
        resolveChannel(username)

    // ── Media loading ─────────────────────────────────────────────────────────

    /**
     * v1.1.14 (info-BEFORE-video): GetChatHistory yields messages newest→oldest;
     * an info post sits ABOVE its videos = OLDER, so it appears AFTER them in
     * the iteration order.
     *
     * v1.1.15 (NAME GATE — "check the text message before the video or file which
     * contains the same heading or name… if there is no description don't put
     * anything"): an info post is no longer blanket-attached to every buffered
     * video. Each video now takes the NEAREST info post ABOVE it whose text
     * actually NAMES the file (InfoMatcher — the significant tokens of the file
     * name must appear in the text). The old behaviour showed "season 1" as the
     * info of "files.mkv"; now that post does not qualify and the video simply
     * gets NO info. A real info block is still found even when a stray text
     * note sits between it and the file, and the page-edge lookback covers
     * videos whose owning info post lives in the next-older page.
     */
    override suspend fun getChannelMedia(
        chatId: Long,
        offsetMessageId: Long,
        limit: Int
    ): Result<TelegramChannelRepository.ChannelMediaPage> {
        Log.d(TAG, "getChannelMedia chatId=$chatId offset=$offsetMessageId limit=$limit")
        val page = fetchHistoryPage(chatId, offsetMessageId, limit)
            ?: return Result.failure(Exception("getChatHistory failed"))
        if (page.messages.isEmpty()) {
            return Result.success(
                TelegramChannelRepository.ChannelMediaPage(
                    media = emptyList(),
                    rawCount = 0,
                    oldestRawMessageId = offsetMessageId
                )
            )
        }

        // Split the page: videos and info posts, each with their position.
        // v1.1.18 (the uploader's STICKER FORMAT, from the user's own description:
        //   "<line sticker> / movie info + IMDb link / SEASON-or-QUALITY sticker /
        //    [Hindi text] / files… / <line sticker>"):
        //  - a LINE STICKER opens a new upload BLOCK — where one movie's upload
        //    starts and the previous one ends;
        //  - a SHORT text line ("SEASON 1", "सीज़न 3", "S2", "720p") announces the
        //    season for every file below it, until the next sticker boundary —
        //    even when the line is too short/doesn't NAME the file (so the
        //    InfoMatcher name-gate rejects it as info-text, the hint still flows).
        //  v1.1.20 (the user's format ALSO breaks blocks with text): a message
        //   that is ONLY a separator run ("--------------------" / "______")
        //   ends the block exactly like a line sticker.
        var blockIndex = 0
        var seasonHint: Int? = null
        val videos = mutableListOf<Pair<Int, TelegramMedia>>()      // index → media
        val infos = mutableListOf<InfoPost>()
        page.messages.forEachIndexed { idx, msg ->
            when (val content = msg.content) {
                is TdApi.MessageSticker -> {
                    blockIndex++
                    seasonHint = null // a new block never inherits the old season
                }
                is TdApi.MessageText -> {
                    if (SEPARATOR_TEXT_LINE.matches(content.text.text)) {
                        blockIndex++
                        seasonHint = null
                    } else {
                        extractInfoFromMessage(msg)?.let { info ->
                            infos += InfoPost(idx, info.first, info.second, blockIndex)
                        }
                        if (content.text.text.length <= 40) {
                            com.trixsearch.hasikit.util.MediaParse
                                .seasonHintFromText(content.text.text)?.let { seasonHint = it }
                        }
                    }
                }
                else -> msg.toTelegramMedia(chatId)?.let { m ->
                    videos += idx to if (seasonHint != null || blockIndex > 0)
                        m.copy(seasonHint = seasonHint, blockIndex = blockIndex) else m
                }
            }
        }

        // Does the (index, text, url) info post NAME this media file?
        fun names(info: InfoPost, m: TelegramMedia): Boolean =
            com.trixsearch.hasikit.util.InfoMatcher.infoMatchesVideo(info.text, m.fileName, m.title)

        // Lookback (older than this page) — fetched at most once, only when some
        // video has no matching info post inside the page. Lookback info posts
        // get synthetic indexes past the page edge so "above" ordering still holds.
        var lookbackInfos: List<InfoPost> = emptyList()
        val anyUnmatched = videos.any { v -> infos.none { it.idx > v.first && names(it, v.second) } }
        if (anyUnmatched) {
            val lookback = fetchHistoryPage(chatId, page.messages.last().id, LOOKBACK_MESSAGES)
            lookback?.messages?.forEachIndexed { i, msg ->
                extractInfoFromMessage(msg)?.let { info ->
                    lookbackInfos = lookbackInfos + InfoPost(page.messages.size + i, info.first, info.second, -1)
                }
            }
        }

        // Attach to each video the NEAREST matching info post ABOVE it — page
        // posts first (smallest index greater than the video's), then lookback.
        // v1.1.20 (the uploader's format — "the series continues until it gets a
        // line sticker or a '----' break; put ALL the videos' title as the title
        // message's title"): a file with NO name-matching info post falls back
        // to the title message of its own BLOCK — the same line-sticker /
        // separator-delimited upload — even when the file's own spelling
        // differs from the message (that is exactly the mis-spelled-file case).
        val media = videos.sortedBy { it.first }.map { (vi, m) ->
            val inPage = infos
                .filter { it.idx > vi && it.idx < page.messages.size && names(it, m) }
                .minByOrNull { it.idx }
            val matched = inPage
                ?: lookbackInfos.firstOrNull { names(it, m) }
                ?: infos.filter { it.block == m.blockIndex && it.idx > vi }.minByOrNull { it.idx }
            if (matched != null) m.copy(infoText = matched.text, infoUrl = matched.url) else m
        }

        // rawCount: actual messages returned by TDLib before video filter
        // hasMore must be based on rawCount so non-video messages don't stop pagination
        val rawCount = page.messages.size
        // v1.1.17: the pagination cursor is the OLDEST RAW message id (info posts
        // included) — media-only cursors dead-ended the feed on media-less pages.
        val oldestRawMessageId = page.messages.lastOrNull()?.id ?: offsetMessageId
        Log.d(TAG, "getChannelMedia total=${page.totalCount} raw=$rawCount media=${media.size} infoMatched=${media.count { it.infoText != null }} offsetId=$offsetMessageId oldestRaw=$oldestRawMessageId")
        return Result.success(
            TelegramChannelRepository.ChannelMediaPage(
                media = media,
                rawCount = rawCount,
                oldestRawMessageId = oldestRawMessageId
            )
        )
    }

    /**
     * v1.1.14 (DRY): the ONE GetChatHistory wrapper — a page of chat history
     * (newest→oldest) or null on error. getChannelMedia uses it for both the
     * main page and the info lookback, instead of duplicating the
     * suspendCancellableCoroutine plumbing.
     */
    private suspend fun fetchHistoryPage(chatId: Long, fromMessageId: Long, limit: Int): TdApi.Messages? =
        suspendCancellableCoroutine { cont ->
            clientService.send(
                TdApi.GetChatHistory(chatId, fromMessageId, 0, limit, false)
            ) { result ->
                when (result) {
                    is TdApi.Messages -> cont.resume(result)
                    is TdApi.Error -> {
                        Log.e(TAG, "fetchHistoryPage error ${result.code}: ${result.message}")
                        cont.resume(null)
                    }
                    else -> cont.resume(null)
                }
            }
            cont.invokeOnCancellation {}
        }

    // Smart Search V4: searchChannelMedia now accepts a list of query variants produced by
    // SearchEngine.parseIntent().toTelegramQueryVariants(). Each variant is sent as a separate
    // TDLib SearchChatMessages call so Telegram's own index handles language/quality tokens.
    // Stage B history scan uses SearchEngine.normalize() for fuzzy file-name matching.
    override suspend fun searchChannelMedia(
        chatId: Long,
        query: String,
        limit: Int
    ): Result<List<TelegramMedia>> = searchChannelMediaMulti(chatId, listOf(query), limit)

    // Multi-query search entry point — called by HomeViewModel with expanded query variants
    override suspend fun searchChannelMediaMulti(
        chatId: Long,
        queryVariants: List<String>,
        limit: Int
    ): Result<List<TelegramMedia>> {
        val primaryQuery = queryVariants.firstOrNull()?.trim() ?: return Result.success(emptyList())
        Log.d(TAG, "searchChannelMediaMulti START chatId=$chatId variants=$queryVariants")
        val allMedia = mutableListOf<TelegramMedia>()
        val seenIds = mutableSetOf<Long>()
        val batchSize = 100

        // Stage A: TDLib text search for each query variant — video-type messages
        // Telegram's index covers caption text and message text, not raw file names.
        for (variant in queryVariants) {
            var fromMessageId = 0L
            var variantCount = 0
            while (true) {
                // W4 fix: stop paginating as soon as the calling coroutine is cancelled
                // (rapid typing previously stacked cancelled-but-still-running scans).
                if (!coroutineContext.isActive) {
                    Log.d(TAG, "[SEARCH] cancelled between Stage-A video batches — returning ${allMedia.size} so far")
                    return Result.success(allMedia)
                }
                val batch = suspendCancellableCoroutine<Result<SearchBatchResult>> { cont ->
                    clientService.send(
                        TdApi.SearchChatMessages(
                            chatId, null, variant, null, fromMessageId, 0, batchSize,
                            TdApi.SearchMessagesFilterVideo()
                        )
                    ) { result ->
                        when (result) {
                            is TdApi.FoundChatMessages -> {
                                val media = result.messages
                                    .filter { it.id !in seenIds }
                                    .mapNotNull { it.toTelegramMedia(chatId) }
                                Log.d(TAG, "[SEARCH] Stage-A variant='$variant' fromMsgId=$fromMessageId found=${result.messages.size} new=${media.size}")
                                cont.resume(Result.success(SearchBatchResult(media, result.nextFromMessageId)))
                            }
                            is TdApi.Error -> {
                                Log.e(TAG, "[SEARCH] Stage-A error ${result.code}: ${result.message}")
                                cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                            }
                            else -> cont.resume(Result.failure(Exception("Unexpected: $result")))
                        }
                    }
                    cont.invokeOnCancellation {}
                }
                val batchResult = batch.getOrNull() ?: break
                batchResult.media.forEach { seenIds.add(it.messageId) }
                allMedia.addAll(batchResult.media)
                variantCount += batchResult.media.size
                if (batchResult.media.isEmpty() || batchResult.nextFromMessageId == 0L) break
                fromMessageId = batchResult.nextFromMessageId
            }
            Log.d(TAG, "[SEARCH] Stage-A variant='$variant' total=$variantCount")
        }

        // Stage A2: TDLib text search for each variant — document-type messages
        // MKV and large MP4 files are often uploaded as documents, not videos.
        for (variant in queryVariants) {
            var fromMessageId = 0L
            var variantCount = 0
            while (true) {
                // W4 fix: cancellation check between document-search batches too
                if (!coroutineContext.isActive) {
                    Log.d(TAG, "[SEARCH] cancelled between Stage-A2 doc batches — returning ${allMedia.size} so far")
                    return Result.success(allMedia)
                }
                val batch = suspendCancellableCoroutine<Result<SearchBatchResult>> { cont ->
                    clientService.send(
                        TdApi.SearchChatMessages(
                            chatId, null, variant, null, fromMessageId, 0, batchSize,
                            TdApi.SearchMessagesFilterDocument()
                        )
                    ) { result ->
                        when (result) {
                            is TdApi.FoundChatMessages -> {
                                val media = result.messages
                                    .filter { it.id !in seenIds }
                                    .mapNotNull { it.toTelegramMedia(chatId) }
                                Log.d(TAG, "[SEARCH] Stage-A2 doc variant='$variant' found=${result.messages.size} new=${media.size}")
                                cont.resume(Result.success(SearchBatchResult(media, result.nextFromMessageId)))
                            }
                            is TdApi.Error -> {
                                Log.w(TAG, "[SEARCH] Stage-A2 doc error ${result.code}: ${result.message}")
                                cont.resume(Result.success(SearchBatchResult(emptyList(), 0L)))
                            }
                            else -> cont.resume(Result.success(SearchBatchResult(emptyList(), 0L)))
                        }
                    }
                    cont.invokeOnCancellation {}
                }
                val batchResult = batch.getOrNull() ?: break
                batchResult.media.forEach { seenIds.add(it.messageId) }
                allMedia.addAll(batchResult.media)
                variantCount += batchResult.media.size
                if (batchResult.media.isEmpty() || batchResult.nextFromMessageId == 0L) break
                fromMessageId = batchResult.nextFromMessageId
            }
            Log.d(TAG, "[SEARCH] Stage-A2 doc variant='$variant' total=$variantCount")
        }

        // Stage B: Full history scan with SearchEngine fuzzy matching on file names.
        // Telegram's text index does NOT index raw file names (e.g. "Pushpa.2021.1080p.mkv").
        // We walk the channel history and apply normalize()+score() to catch these.
        val normalizedPrimary = com.trixsearch.hasikit.search.SearchEngine.normalize(primaryQuery)
        var historyOffset = 0L
        var historyBatches = 0
        val maxHistoryBatches = 20 // cap at 2000 messages to avoid infinite scan
        while (historyBatches < maxHistoryBatches) {
            // W4 fix: cancellation check between history-scan batches
            if (!coroutineContext.isActive) {
                Log.d(TAG, "[SEARCH] cancelled between Stage-B history batches — returning ${allMedia.size} so far")
                return Result.success(allMedia)
            }
            val historyResult = suspendCancellableCoroutine<TdApi.Messages?> { cont ->
                clientService.send(
                    TdApi.GetChatHistory(chatId, historyOffset, 0, 100, false)
                ) { result ->
                    cont.resume(if (result is TdApi.Messages) result else null)
                }
                cont.invokeOnCancellation {}
            } ?: break

            if (historyResult.messages.isEmpty()) break

            val matched = historyResult.messages.mapNotNull { msg ->
                if (msg.id in seenIds) return@mapNotNull null
                val media = msg.toTelegramMedia(chatId) ?: return@mapNotNull null
                // Smart matching: normalize file name, title, caption and score against query
                val fileScore = com.trixsearch.hasikit.search.SearchEngine.score(
                    normalizedPrimary,
                    com.trixsearch.hasikit.search.SearchEngine.normalize(media.fileName)
                )
                val titleScore = com.trixsearch.hasikit.search.SearchEngine.score(
                    normalizedPrimary,
                    com.trixsearch.hasikit.search.SearchEngine.normalize(media.title)
                )
                val captionScore = com.trixsearch.hasikit.search.SearchEngine.score(
                    normalizedPrimary,
                    com.trixsearch.hasikit.search.SearchEngine.normalize(media.caption)
                )
                val best = maxOf(fileScore, titleScore, captionScore)
                if (best >= com.trixsearch.hasikit.search.SearchEngine.SCORE_IGNORE_BELOW) {
                    seenIds.add(msg.id)
                    media
                } else null
            }
            allMedia.addAll(matched)

            val oldestId = historyResult.messages.minOfOrNull { it.id } ?: break
            historyOffset = oldestId
            historyBatches++
            Log.d(TAG, "[SEARCH] Stage-B batch=$historyBatches msgs=${historyResult.messages.size} matched=${matched.size} oldestId=$oldestId")

            if (historyResult.messages.size < 100) break
        }

        Log.d(TAG, "[SEARCH] COMPLETE chatId=$chatId total=${allMedia.size} historyBatches=$historyBatches")
        return Result.success(allMedia)
    }

    // ── File URL resolution ───────────────────────────────────────────────────

    override suspend fun resolveFileUrl(fileId: Long): Result<String> {
        Log.d(TAG, "resolveFileUrl fileId=$fileId")
        return suspendCancellableCoroutine { cont ->
            clientService.send(
                TdApi.DownloadFile(fileId.toInt(), 1, 0, 1, true)
            ) { result ->
                when (result) {
                    is TdApi.File -> {
                        val path = result.local.path
                        Log.d(TAG, "resolveFileUrl fileId=$fileId path=$path isDownloading=${result.local.isDownloadingActive}")
                        if (path.isNotBlank()) cont.resume(Result.success(path))
                        else cont.resume(Result.failure(Exception("TDLib returned empty path for fileId=$fileId")))
                    }
                    is TdApi.Error -> {
                        Log.e(TAG, "resolveFileUrl error ${result.code}: ${result.message}")
                        cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    }
                    else -> cont.resume(Result.failure(Exception("Unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    // ── Thumbnail download ────────────────────────────────────────────────────

    override suspend fun downloadThumbnail(thumbnailFileId: Long): String? {
        Log.d(TAG, "downloadThumbnail fileId=$thumbnailFileId")
        return suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.GetFile(thumbnailFileId.toInt())) { fileResult ->
                if (fileResult is TdApi.File && fileResult.local.isDownloadingCompleted && fileResult.local.path.isNotBlank()) {
                    Log.d(TAG, "downloadThumbnail fileId=$thumbnailFileId already cached path=${fileResult.local.path}")
                    cont.resume(fileResult.local.path)
                    return@send
                }
                // W2 fix: thumbnails must not preempt active playback — THUMBNAIL priority (5).
                clientService.send(
                    TdApi.DownloadFile(thumbnailFileId.toInt(), TdlibPriorities.THUMBNAIL, 0, 0, true)
                ) { result ->
                    when (result) {
                        is TdApi.File -> {
                            val path = result.local.path.takeIf { it.isNotBlank() }
                            Log.d(TAG, "downloadThumbnail fileId=$thumbnailFileId path=$path")
                            cont.resume(path)
                        }
                        else -> cont.resume(null)
                    }
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    // ── PDF-requested features ─────────────────────────────────────────────────

    override suspend fun getChatTitle(chatId: Long): Result<String> {
        Log.d(TAG, "getChatTitle chatId=$chatId")
        return suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.GetChat(chatId)) { result ->
                when (result) {
                    is TdApi.Chat -> cont.resume(Result.success(result.title))
                    is TdApi.Error -> cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    else -> cont.resume(Result.failure(Exception("getChatTitle unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    override suspend fun getMyUserId(): Result<Long> {
        Log.d(TAG, "getMyUserId")
        return suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.GetMe()) { result ->
                when (result) {
                    is TdApi.User -> cont.resume(Result.success(result.id))
                    is TdApi.Error -> cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    else -> cont.resume(Result.failure(Exception("getMyUserId unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    /**
     * v1.1.4: IN-APP channel join (request: the join popup's link used to open in
     * Chrome — the app is a Telegram client, so it joins through TDLib itself).
     * CheckChatInviteLink first: already-member → its chatId; otherwise
     * JoinChatByInviteLink. Errors surface the real TDLib code+message.
     */
    override suspend fun joinChatByInviteLink(inviteLink: String): Result<Long> {
        Log.i(TAG, "joinChatByInviteLink link=$inviteLink")
        return suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.CheckChatInviteLink(inviteLink)) { result ->
                when (result) {
                    is TdApi.ChatInviteLinkInfo -> {
                        if (result.chatId != 0L) {
                            Log.i(TAG, "joinChatByInviteLink already member chatId=${result.chatId}")
                            cont.resume(Result.success(result.chatId))
                        } else {
                            clientService.send(TdApi.JoinChatByInviteLink(inviteLink)) { joinResult ->
                                when (joinResult) {
                                    is TdApi.Chat -> {
                                        Log.i(TAG, "joinChatByInviteLink joined chatId=${joinResult.id} title=${joinResult.title}")
                                        cont.resume(Result.success(joinResult.id))
                                    }
                                    is TdApi.Error -> {
                                        Log.e(TAG, "joinChatByInviteLink join error ${joinResult.code}: ${joinResult.message}")
                                        cont.resume(Result.failure(Exception("${joinResult.code}: ${joinResult.message}")))
                                    }
                                    else -> cont.resume(Result.failure(Exception("Unexpected join result: $joinResult")))
                                }
                            }
                        }
                    }
                    is TdApi.Error -> {
                        Log.w(TAG, "joinChatByInviteLink CheckChatInviteLink error ${result.code}: ${result.message}")
                        cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    }
                    else -> cont.resume(Result.failure(Exception("Unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    override suspend fun isChatMember(chatId: Long, userId: Long): Boolean {
        Log.d(TAG, "isChatMember chatId=$chatId userId=$userId")
        return suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId))) { result ->
                when (result) {
                    is TdApi.ChatMember -> {
                        // Member / Admin / Creator count as joined; Left / Restricted do not.
                        val status = result.status
                        val joined = when (status) {
                            is TdApi.ChatMemberStatusMember,
                            is TdApi.ChatMemberStatusAdministrator,
                            is TdApi.ChatMemberStatusCreator -> true
                            else -> false
                        }
                        Log.d(TAG, "isChatMember chatId=$chatId joined=$joined status=${status::class.java.simpleName}")
                        cont.resume(joined)
                    }
                    is TdApi.Error -> {
                        Log.w(TAG, "isChatMember error ${result.code}: ${result.message}")
                        cont.resume(false)
                    }
                    else -> cont.resume(false)
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    override suspend fun fetchInfoAbove(
        chatId: Long,
        messageId: Long,
        fileName: String?,
        title: String?
    ): Result<TelegramChannelRepository.ChannelInfo?> {
        Log.d(TAG, "fetchInfoAbove chatId=$chatId belowMessageId=$messageId nameGate=${fileName != null || title != null}")
        // GetChatHistory starting at the file's own message id returns the messages with
        // SMALLER ids — a handful of messages covers the info block plus any stray
        // text notes posted between the block and the file.
        return suspendCancellableCoroutine { cont ->
            clientService.send(TdApi.GetChatHistory(chatId, messageId, 0, INFO_ABOVE_SCAN, false)) { result ->
                when (result) {
                    is TdApi.Messages -> {
                        val candidates = result.messages.mapNotNull { extractInfoFromMessage(it) }
                        // v1.1.15 NAME GATE: the first info post above that NAMES the file;
                        // without a name to check against, the nearest info post wins (legacy).
                        val info = candidates.firstOrNull { c ->
                            fileName == null && title == null ||
                                com.trixsearch.hasikit.util.InfoMatcher.infoMatchesVideo(c.first, fileName, title)
                        } ?: candidates.firstOrNull()?.takeIf { fileName == null && title == null }
                        Log.d(TAG, "fetchInfoAbove candidates=${candidates.size} matched=${info != null}")
                        cont.resume(Result.success(info?.let { TelegramChannelRepository.ChannelInfo(it.first, it.second) }))
                    }
                    is TdApi.Error -> {
                        Log.w(TAG, "fetchInfoAbove error ${result.code}: ${result.message}")
                        cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    }
                    else -> cont.resume(Result.failure(Exception("fetchInfoAbove unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }
    }

    override suspend fun getForwardableChats(limit: Int): Result<List<TelegramChannelRepository.ForwardTarget>> {
        Log.d(TAG, "getForwardableChats limit=$limit")
        val chatIds = suspendCancellableCoroutine<List<Long>> { cont ->
            clientService.send(TdApi.GetChats(TdApi.ChatListMain(), limit)) { result ->
                when (result) {
                    is TdApi.Chats -> cont.resume(result.chatIds.toList())
                    else -> cont.resume(emptyList())
                }
            }
            cont.invokeOnCancellation {}
        }
        if (chatIds.isEmpty()) return Result.failure(Exception("No chats available"))
        // Sequential loop — suspend calls cannot run inside mapNotNull's plain lambda.
        val targets = mutableListOf<TelegramChannelRepository.ForwardTarget>()
        for (id in chatIds) {
            val chat = suspendCancellableCoroutine<TdApi.Chat?> { cont ->
                clientService.send(TdApi.GetChat(id)) { result ->
                    cont.resume(result as? TdApi.Chat)
                }
                cont.invokeOnCancellation {}
            }
            if (chat != null) {
                targets.add(
                    TelegramChannelRepository.ForwardTarget(
                        chatId = chat.id,
                        title = chat.title.ifBlank { "Chat ${chat.id}" },
                        isChannel = (chat.type as? TdApi.ChatTypeSupergroup)?.isChannel == true
                    )
                )
            }
        }
        return Result.success(targets)
    }

    override suspend fun forwardMessage(fromChatId: Long, messageId: Long, toChatId: Long): Result<Unit> {
        Log.d(TAG, "forwardMessage from=$fromChatId msg=$messageId to=$toChatId")
        return suspendCancellableCoroutine { cont ->
            clientService.send(
                TdApi.ForwardMessages(
                    toChatId, null, fromChatId, longArrayOf(messageId), null, false, false
                )
            ) { result ->
                when (result) {
                    is TdApi.Messages -> cont.resume(Result.success(Unit))
                    is TdApi.Error -> {
                        Log.w(TAG, "forwardMessage error ${result.code}: ${result.message}")
                        cont.resume(Result.failure(Exception("${result.code}: ${result.message}")))
                    }
                    else -> cont.resume(Result.failure(Exception("forwardMessage unexpected: $result")))
                }
            }
            cont.invokeOnCancellation {}
        }
    }

}

/** Plain text of a TDLib message (MessageText → formatted text content). */
private fun extractMessageText(message: TdApi.Message): String {
    val content = message.content
    return when (content) {
        is TdApi.MessageText -> {
            // FormattedText entities carry markup; the plain .text is what we display.
            content.text.text
        }
        else -> ""
    }
}

/**
 * v1.1.2 info-above-file: an info text message and its first URL (usually the IMDb
 * link). Only non-trivial text posts count — tiny replies/pins are ignored, and
 * video/document messages return null (they are media, not info).
 */
/**
 * v1.1.20 — one channel text post that describes an upload block: its position
 * in the fetched page, its text, its link (usually IMDb) and the upload block
 * (between line stickers / separator lines) it belongs to.
 */
private data class InfoPost(
    val idx: Int,
    val text: String,
    val url: String?,
    val block: Int
)

/** v1.1.20 — a text message that is ONLY a separator run breaks the block. */
private val SEPARATOR_TEXT_LINE = Regex("""^\s*[-_=–—~*·•]{6,}\s*$""")

private fun extractInfoFromMessage(message: TdApi.Message): Pair<String, String?>? {
    val content = message.content as? TdApi.MessageText ?: return null
    val text = content.text.text.trim()
    if (text.isBlank() || text.length < 8) return null
    var url: String? = null
    content.text.entities?.forEach { entity ->
        if (url != null) return@forEach
        when (entity.type) {
            is TdApi.TextEntityTypeTextUrl ->
                url = (entity.type as TdApi.TextEntityTypeTextUrl).url
            is TdApi.TextEntityTypeUrl ->
                url = text.substring(entity.offset, entity.offset + entity.length)
            else -> Unit
        }
    }
    if (url == null) url = content.linkPreview?.url
    return text to url
}

// ── Message → TelegramMedia extraction ───────────────────────────────────────

private fun TdApi.Message.toTelegramMedia(chatId: Long): TelegramMedia? {
    return when (val content = this.content) {
        is TdApi.MessageVideo -> {
            val video = content.video
            if (!isSupportedMime(video.mimeType) && !isSupportedExt(video.fileName)) return null
            TelegramMedia(
                messageId = id,
                fileId = video.video.id.toLong(),
                channelId = chatId,
                fileName = video.fileName,
                title = cleanTitle(video.fileName),
                caption = content.caption.text,
                duration = video.duration,
                size = video.video.size,
                thumbnailFileId = video.thumbnail?.file?.id?.toLong(),
                mimeType = video.mimeType,
                uploadDate = date,
                // MessageVideo is always streamable — TDLib can progressive-download it
                isStreamable = true
            )
        }
        is TdApi.MessageDocument -> {
            val doc = content.document
            // v1.1.17 SRT (request: "in between all the files there can be a .srt too
            // — show it as a subtitle file and use it for the matching movie"):
            // .srt documents used to be silently DROPPED here (unsupported ext).
            // They now flow through as isSubtitle media — never rendered as video
            // rows; the feed's SubtitleMatcher pairs them with the movie files
            // (exact base-name match, or the same-LENGTH variant trick: the srt of
            // "Pushpa2020 hin 1080p.mkv" also covers "2020 Pushpa tamil-tel
            // 720p.mkv" when both have the same runtime).
            if (isSubtitleExt(doc.fileName)) {
                return TelegramMedia(
                    messageId = id,
                    fileId = doc.document.id.toLong(),
                    channelId = chatId,
                    fileName = doc.fileName,
                    title = cleanTitle(doc.fileName),
                    caption = content.caption.text,
                    duration = 0,
                    size = doc.document.size,
                    thumbnailFileId = null,
                    mimeType = doc.mimeType,
                    uploadDate = date,
                    isStreamable = false,
                    isSubtitle = true
                )
            }
            if (!isSupportedMime(doc.mimeType) && !isSupportedExt(doc.fileName)) return null
            TelegramMedia(
                messageId = id,
                fileId = doc.document.id.toLong(),
                channelId = chatId,
                fileName = doc.fileName,
                title = cleanTitle(doc.fileName),
                caption = content.caption.text,
                duration = 0,
                size = doc.document.size,
                thumbnailFileId = doc.thumbnail?.file?.id?.toLong(),
                mimeType = doc.mimeType,
                uploadDate = date,
                // W7 fix: TDLib offset downloads (TdlibStreamDataSource) can stream any
                // byte range of any file, so MessageDocument items are streamable now.
                isStreamable = true
            )
        }
        else -> null
    }
}

private fun isSupportedMime(mime: String): Boolean = mime in SUPPORTED_MIME
private fun isSupportedExt(fileName: String): Boolean =
    fileName.substringAfterLast('.', "").lowercase() in SUPPORTED_EXT

/** v1.1.17 SRT: subtitle containers are recognized by extension (mime is often a
 *  generic application/octet-stream from Telegram). */
private fun isSubtitleExt(fileName: String): Boolean =
    fileName.substringAfterLast('.', "").lowercase() in SUBTITLE_EXT

private val SUBTITLE_EXT = setOf("srt", "vtt", "ass", "ssa")

private fun cleanTitle(raw: String): String {
    val noExt = raw.substringBeforeLast(".")
    val cleaned = noExt
        .replace(Regex("[._]"), " ")
        .replace(
            Regex(
                "\\b(1080p|720p|480p|360p|x264|x265|BluRay|WEB-DL|HDRip|DVDRip|HEVC|AAC|mp4|mkv|webm)\\b",
                RegexOption.IGNORE_CASE
            ), ""
        )
        .replace(Regex("\\s{2,}"), " ")
        .trim()
    // If cleaning produced a blank or purely numeric string, fall back to the raw filename without extension
    return if (cleaned.isBlank() || cleaned.all { it.isDigit() }) noExt.ifBlank { raw } else cleaned
}
