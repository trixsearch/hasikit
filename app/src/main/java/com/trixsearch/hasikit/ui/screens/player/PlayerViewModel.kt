package com.trixsearch.hasikit.ui.screens.player

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.graphics.Bitmap
import com.trixsearch.hasikit.data.local.entities.WatchHistoryEntity
import com.trixsearch.hasikit.domain.model.WatchProgress
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.player.SeekThumbnailEngine
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.telegram.streaming.TdlibStreamDataSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import javax.inject.Inject

private const val TAG = "PLAYER_DEBUG"

// P1: controls auto-hide delay (W9) — was a dead constant, now actually used.
const val CONTROLS_HIDE_DELAY = 3000L
// Locked-tap unlock chip auto-dismiss (vega pattern)
const val LOCKED_TAP_DISMISS_MS = 10_000L
// Double Tap Seek Duration — ms seeked per double-tap on left/right zones
const val SEEK_INCREMENT_MS = 10_000L
const val LONG_PRESS_THRESHOLD_MS = 500L
// Horizontal Seek Sensitivity — total ms seeked per full screen width swipe
const val SEEK_SWIPE_RANGE_MS = 120_000L
// Brightness Gesture Sensitivity — percent change per full screen height swipe
const val BRIGHTNESS_SWIPE_SENSITIVITY = 100
// Volume Gesture Sensitivity — one full vertical swipe covers exactly 100%
const val VOLUME_SWIPE_SENSITIVITY = 100
// Gesture direction lock threshold — px of movement before axis is locked
const val GESTURE_LOCK_THRESHOLD_PX = 20f
// Double Tap Zone — left 40% = backward, center 20% = play/pause, right 40% = forward
const val DOUBLE_TAP_LEFT_ZONE = 0.40f
const val DOUBLE_TAP_RIGHT_ZONE = 0.60f
// Queue/Up Next — auto-advance fraction and pre-buffer threshold (vega WATCHED_FRACTION)
const val WATCHED_FRACTION_AUTO_ADVANCE = 0.95f
const val PREBUFFER_FRACTION = 0.90f

// v1.1.8 (issue #17 — VLC parity): a horizontal swipe of at least this many px on
// the LOCKED player screen unlocks it (VLC's swipe-to-unlock gesture)
const val SWIPE_UNLOCK_THRESHOLD_PX = 220f

val SPEED_OPTIONS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val repository: VideoRepository,
    private val telegramClientService: TelegramClientService,
    private val seekThumbnailEngine: SeekThumbnailEngine
) : ViewModel() {

    fun saveProgress(videoId: String, position: Long, duration: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveWatchProgress(
                WatchProgress(videoId = videoId, lastPosition = position, duration = duration, lastWatchedAt = System.currentTimeMillis())
            )
            // v1.1.2: keep the Library History tab's "most recently watched" ordering live —
            // bump watchedAt on the history row created when playback started.
            repository.touchWatchHistory(videoId)
        }
    }

    /**
     * v1.1.2 History-tab fix: the DAO method existed but was never called — playback never
     * wrote a watch_history row, so the Library History tab was always empty ("No watch
     * history"). Called once when playback starts; saveProgress refreshes watchedAt above.
     */
    fun recordWatchHistory(videoId: String, title: String, thumbnail: String?, source: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.addToWatchHistory(
                WatchHistoryEntity(
                    videoId = videoId,
                    title = title,
                    thumbnail = thumbnail,
                    source = source,
                    watchedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun getInitialPosition(videoId: String): Long = withContext(Dispatchers.IO) {
        repository.getWatchProgress(videoId)?.lastPosition ?: 0L
    }

    /**
     * W1 fix (Sprint item 1): replaced the old DownloadFile(priority=1, synchronous=true)
     * + 60×500 ms GetFile poll loop. If TDLib already holds the complete file, play it
     * directly via file://; otherwise hand ExoPlayer a tdlib-stream:// URI — the
     * TdlibStreamDataSource requests offset windows itself (seekable streaming for
     * videos AND documents).
     *
     * v1.1.10 STALE-FILE-ID FIX — the actual "internal player broken since 1.1.3" root
     * cause found in the user's logs: `open fileId=…` failing after ~1 s ×4 retries →
     * ExoPlayer error 2000. TDLib file ids are ONLY valid inside the TDLib session that
     * created them; after an app restart every cached id is dead, so GetFile returns an
     * Error → the stream DataSource throws IOException instantly and playback dies.
     * Now: when GetFile can't see the id, the videoId ("${chatId}_${messageId}", both
     * STABLE across restarts) is used to re-fetch the message, pull the FRESH file id,
     * persist it into the video row, and play that instead.
     */
    suspend fun resolvePlayUrl(telegramFileId: String, fileName: String, videoId: String = ""): String? = withContext(Dispatchers.IO) {
        var fileId = telegramFileId.toLongOrNull()?.toInt() ?: return@withContext null
        Log.d(TAG, "resolvePlayUrl fileId=$fileId videoId=$videoId")

        var existing = telegramClientService.getFile(fileId)
        if (existing == null && videoId.isNotBlank()) {
            // Stale id (post-restart TDLib) — recover via the message, then persist.
            val refreshed = refreshTelegramFileId(videoId)
            if (refreshed != null && refreshed != fileId.toLong()) {
                Log.w(TAG, "resolvePlayUrl — STALE fileId=$fileId refreshed → $refreshed for videoId=$videoId")
                com.trixsearch.hasikit.util.DiagLog.log(
                    TAG, "resolvePlayUrl — STALE fileId=$fileId refreshed → $refreshed for videoId=$videoId"
                )
                fileId = refreshed.toInt()
                existing = telegramClientService.getFile(fileId)
            }
        }

        if (existing?.local?.isDownloadingCompleted == true && existing.local.path.isNotBlank()) {
            // v1.1.9: TDLib's DB can claim a file is fully downloaded while the bytes
            // were evicted/cleared (Clear Player Cache, cache eviction between runs).
            // Playing a vanished path made ExoPlayer fail instantly ("file not found"
            // error overlay). The path is VERIFIED now — a missing file falls through
            // to the streaming URI, which re-downloads from offset 0.
            val pathExists = java.io.File(existing.local.path).exists()
            Log.d(TAG, "resolvePlayUrl fileId=$fileId complete path=${existing.local.path} exists=$pathExists")
            if (pathExists) {
                return@withContext "file://${existing.local.path}"
            }
            com.trixsearch.hasikit.util.DiagLog.log(TAG, "resolvePlayUrl fileId=$fileId — TDLib says complete but the file is MISSING; re-streaming")
        }

        val ext = fileName.substringAfterLast('.', "").takeIf { it.isNotBlank() }
        Log.d(TAG, "resolvePlayUrl → tdlib-stream URI fileId=$fileId ext=$ext")
        // v1.1.8 (issue #17): playback diagnostics — the debug-report file shows the
        // exact resolution the pipeline took for THIS video.
        com.trixsearch.hasikit.util.DiagLog.log(TAG, "resolvePlayUrl fileId=$fileId → tdlib-stream ext=$ext")
        TdlibStreamDataSource.uriFor(fileId.toLong(), ext)
    }

    /**
     * v1.1.10: videoId "${chatId}_${messageId}" → fresh TDLib file id via GetMessage,
     * ALSO persisted into the videos row so future plays (and the download manager's
     * CancelDownloadFile/DeleteFile calls) use a live id. Returns the fresh id or null.
     */
    private suspend fun refreshTelegramFileId(videoId: String): Long? {
        val chatId = videoId.substringBeforeLast('_').toLongOrNull() ?: return null
        val messageId = videoId.substringAfterLast('_').toLongOrNull() ?: return null
        val message = telegramClientService.getMessage(chatId, messageId) ?: return null
        val freshId = telegramClientService.mediaFileIdOf(message) ?: return null
        // Persist so the row never carries a dead id again.
        runCatching {
            repository.getVideoById(videoId)?.let { row ->
                repository.updateVideo(row.copy(telegramFileId = freshId.toString()))
            }
        }
        return freshId
    }

    /**
     * P1 Queue/Up Next: pre-buffer the next queue item's first window when the current
     * video approaches its end, so the transition is instant. A small 1 MB prefix at
     * moderate priority — lower than the active playback window, higher than thumbnails.
     */
    // P1 Seek UX: seek-preview thumbnails (see SeekThumbnailEngine)
    fun preloadSeekThumbnails(videoId: String, filePath: String?, durationMs: Long) {
        val path = filePath?.removePrefix("file://")?.takeIf { it.isNotBlank() } ?: return
        if (durationMs <= 0L) return
        seekThumbnailEngine.preloadEvenly(videoId, path, durationMs)
    }

    fun getSeekThumbnail(videoId: String, positionMs: Long): Bitmap? =
        seekThumbnailEngine.get(videoId, positionMs)

    fun prebuffer(telegramFileId: String) {
        val fileId = telegramFileId.toLongOrNull()?.toInt() ?: return
        Log.d(TAG, "prebuffer next fileId=$fileId")
        viewModelScope.launch(Dispatchers.IO) {
            telegramClientService.send(
                TdApi.DownloadFile(fileId, 16, 0L, 1L * 1024 * 1024, false)
            ) { /* progress arrives via UpdateFile events */ }
        }
    }
}
