package com.trixsearch.hasikit.telegram.domain.repository

import com.trixsearch.hasikit.telegram.config.TelegramSource
import com.trixsearch.hasikit.telegram.domain.model.TelegramMedia

interface TelegramChannelRepository {

    /**
     * v1.1.17: one page of channel media.
     *  - [media] — the playable media (videos + v1.1.17 subtitle documents)
     *  - [rawCount] — how many raw messages the page held (hasMore signal)
     *  - [oldestRawMessageId] — the OLDEST raw message id in the batch, including
     *    info/text posts. This is the pagination cursor: computing it from media
     *    alone dead-ended the feed on pages that contained no playable media at
     *    all (the same offset was refetched forever).
     */
    data class ChannelMediaPage(
        val media: List<TelegramMedia>,
        val rawCount: Int,
        val oldestRawMessageId: Long
    )

    /**
     * Resolve a source to a numeric chat ID.
     * Handles @username, numeric chat IDs, and private invite links.
     */
    suspend fun resolveSource(source: TelegramSource): Result<Long>

    /** Legacy — resolve by username only */
    suspend fun resolveChannel(username: String): Result<Long>

    /**
     * Load up to [limit] media messages from [chatId].
     * Pass [offsetMessageId] = 0 for the first page.
     */
    suspend fun getChannelMedia(
        chatId: Long,
        offsetMessageId: Long = 0,
        limit: Int = 50
    ): Result<ChannelMediaPage>

    /**
     * Search the channel history by [query].
     * Single-query entry point — delegates to searchChannelMediaMulti.
     */
    suspend fun searchChannelMedia(
        chatId: Long,
        query: String,
        limit: Int = 50
    ): Result<List<TelegramMedia>>

    /**
     * Smart Search V4: search with multiple query variants produced by
     * SearchEngine.parseIntent().toTelegramQueryVariants().
     * Each variant is sent as a separate TDLib SearchChatMessages call.
     */
    suspend fun searchChannelMediaMulti(
        chatId: Long,
        queryVariants: List<String>,
        limit: Int = 50
    ): Result<List<TelegramMedia>>

    /**
     * Resolve a streaming/download URL for [fileId].
     * Returns the local path after TDLib downloads the file header.
     */
    suspend fun resolveFileUrl(fileId: Long): Result<String>

    /**
     * Download a thumbnail file and return its local path.
     * Returns null if no thumbnail or download fails.
     */
    suspend fun downloadThumbnail(thumbnailFileId: Long): String?

    // ── PDF-requested features ─────────────────────────────────────────────────

    /**
     * Real Telegram chat title for [chatId] (GetChat). Used so the Home filter
     * chips show the channel's actual name instead of the configured seed name.
     */
    suspend fun getChatTitle(chatId: Long): Result<String>

    /** The logged-in user's TDLib user id (GetMe) — used by the main-channel gate. */
    suspend fun getMyUserId(): Result<Long>

    /**
     * Membership check for the main channel gate (GetChatMember). Returns true
     * when the user is a member/admin/creator of [chatId].
     */
    suspend fun isChatMember(chatId: Long, userId: Long): Boolean

    /**
     * v1.1.4: join a chat by its invite link IN-APP via TDLib (request: "the link
     * is opening in chrome, I want it inside the app, since the app already is
     * working as a telegram client"). Returns the joined chat id, or a failure
     * with the real TDLib error (FLOOD_WAIT / invite revoked / already member).
     */
    suspend fun joinChatByInviteLink(inviteLink: String): Result<Long>

    /**
     * v1.1.2: info-above-file — fetch the text message posted immediately ABOVE the
     * file message [messageId] in [chatId] (movie description / director / IMDb link).
     * Returns null when there is no info message. (The @IMDbxTMDB bot feature was
     * removed in v1.1.2 — "Tmdb bot is not working, so remove it for now".)
     */
    data class ChannelInfo(val text: String, val url: String?)

    /**
     * v1.1.15 (NAME GATE): when [fileName]/[title] are supplied the info post
     * must also NAME the file (InfoMatcher) — a handful of messages above are
     * scanned, so a stray note like "season 1" directly above the file no
     * longer masks the real info block further up. Nothing matches → null
     * (the UI then shows NO info at all, per the user's rule).
     */
    suspend fun fetchInfoAbove(
        chatId: Long,
        messageId: Long,
        fileName: String? = null,
        title: String? = null
    ): Result<ChannelInfo?>

    /** A chat the user can forward messages into (id + display title). */
    data class ForwardTarget(val chatId: Long, val title: String, val isChannel: Boolean)

    /** Loads the user's chat list (GetChats + GetChat titles) for the forward picker. */
    suspend fun getForwardableChats(limit: Int = 60): Result<List<ForwardTarget>>

    /**
     * Forward a video message to another Telegram chat. Fails when the source
     * channel forbids forwarding — callers fall back to share-link / save-to-gallery.
     */
    suspend fun forwardMessage(fromChatId: Long, messageId: Long, toChatId: Long): Result<Unit>
}
