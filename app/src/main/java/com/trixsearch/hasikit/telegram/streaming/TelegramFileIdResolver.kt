package com.trixsearch.hasikit.telegram.streaming

import android.util.Log
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "FileIdResolver"

/**
 * v1.1.11 (DRY — the ONE stale-file-id recovery path, shared by everyone).
 *
 * TDLib file ids are only valid inside the TDLib session that created them: after an
 * app restart every cached id in the `videos` table is dead, so `GetFile` /
 * `DownloadFile` return `TdApi.Error` instantly. The stable identity is the videoId
 * ("${chatId}_${messageId}") — the message is re-fetched, the FRESH file id is taken
 * from its media content, and the video row is persisted so every future caller
 * (player, download worker, manager) starts from a live id.
 *
 * Before v1.1.11 this recovery existed ONLY in PlayerViewModel (v1.1.10) — the
 * DownloadWorker path was missing it, which is exactly why 3 of 4 simultaneous
 * downloads failed instantly with "Download failed — tap retry" in the user's
 * screen recording: each worker's `DownloadFile` hit a dead id and gave up.
 * One resolver, used everywhere: player resolution, download start, worker retry.
 */
@Singleton
class TelegramFileIdResolver @Inject constructor(
    private val repository: VideoRepository,
    private val telegramClientService: TelegramClientService
) {

    /**
     * Returns a LIVE file id for [videoId]:
     *  1. the id stored on the video row, when TDLib still recognizes it (GetFile
     *     returns a File, not an Error);
     *  2. otherwise the FRESH id re-read from the message (GetMessage), persisted
     *     back into the row before returning;
     *  3. null when neither the row nor the message can supply a usable id.
     *
     * Returns the id WITHOUT the TDLib file state — callers then GetFile/DownloadFile
     * as they need. Safe to call repeatedly; only refreshes when the cached id is dead.
     */
    suspend fun liveFileIdFor(videoId: String): Long? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        val row = runCatching { repository.getVideoById(videoId) }.getOrNull()
        val cached = row?.telegramFileId?.toLongOrNull()
        if (cached != null && telegramClientService.getFile(cached.toInt()) != null) {
            return@withContext cached
        }
        if (cached == null) {
            Log.w(TAG, "liveFileIdFor — no stored fileId for videoId=$videoId; trying the message")
        } else {
            Log.w(TAG, "liveFileIdFor — STALE fileId=$cached for videoId=$videoId; refreshing from the message")
        }
        val fresh = refreshFromMessage(videoId)
        if (fresh == null) {
            Log.w(TAG, "liveFileIdFor — unresolvable videoId=$videoId (row=${row != null})")
        }
        fresh
    }

    /**
     * Same as [liveFileIdFor] but accepts the caller's already-known id (e.g. the
     * id passed to a worker's inputData) — avoids one DB read when the id is in hand.
     */
    suspend fun liveFileIdFor(videoId: String, knownFileId: Long): Long? = withContext(Dispatchers.IO) {
        if (telegramClientService.getFile(knownFileId.toInt()) != null) return@withContext knownFileId
        Log.w(TAG, "liveFileIdFor — STALE known fileId=$knownFileId for videoId=$videoId; refreshing")
        refreshFromMessage(videoId) ?: knownFileId.takeIf { it != 0L }
    }

    /**
     * videoId "${chatId}_${messageId}" → fresh TDLib file id via GetMessage; the id
     * is ALSO persisted into the videos row so future plays, downloads and
     * CancelDownloadFile/DeleteFile calls use a live id. Returns null when the
     * message can't be fetched or carries no media file.
     */
    private suspend fun refreshFromMessage(videoId: String): Long? {
        val chatId = videoId.substringBeforeLast('_').toLongOrNull() ?: return null
        val messageId = videoId.substringAfterLast('_').toLongOrNull() ?: return null
        val message = runCatching {
            telegramClientService.getMessage(chatId, messageId)
        }.getOrNull() ?: return null
        val freshId = runCatching {
            telegramClientService.mediaFileIdOf(message)
        }.getOrNull() ?: return null
        // Persist so the row never carries a dead id again.
        runCatching {
            repository.getVideoById(videoId)?.let { row ->
                repository.updateVideo(row.copy(telegramFileId = freshId.toString()))
            }
        }.onFailure { Log.w(TAG, "refreshFromMessage — persist failed for $videoId: ${it.message}") }
        Log.w(TAG, "refreshFromMessage — videoId=$videoId freshFileId=$freshId")
        return freshId
    }
}
