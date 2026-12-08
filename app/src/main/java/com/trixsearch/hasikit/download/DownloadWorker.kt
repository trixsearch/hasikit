package com.trixsearch.hasikit.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.trixsearch.hasikit.domain.model.DownloadState
import com.trixsearch.hasikit.domain.model.DownloadTask
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.telegram.service.TdlibPriorities
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.telegram.service.TelegramFloodWaitException
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import kotlin.coroutines.resume

private const val TAG = "DownloadWorker"

// WorkManager input keys — passed when enqueuing the worker
const val KEY_VIDEO_ID = "videoId"
const val KEY_TELEGRAM_FILE_ID = "telegramFileId"
const val KEY_VIDEO_TITLE = "videoTitle"
const val KEY_DEST_DIR = "destDir"

// WorkManager output/progress keys
const val KEY_PROGRESS = "progress"
const val KEY_LOCAL_PATH = "localPath"
const val KEY_ERROR = "error"

// Stall detection — mark FAILED after this many consecutive silent periods (W8 fix:
// the old code never counted stalls in the file==null branch → infinite loop)
private const val STALL_THRESHOLD = 5
// W8 fix: Result.retry() was never called — the configured exponential backoff was dead
// config. Now transient failures retry up to this many attempts.
private const val MAX_RETRY_ATTEMPTS = 3
private const val DOWNLOAD_CHANNEL_ID = "hasikit_downloads"
private const val DOWNLOAD_NOTIFICATION_ID = 1001

@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val repository: VideoRepository,
    private val telegramClientService: TelegramClientService,
    // v1.1.2: sequential-by-default download scheduling (parallel via Settings)
    private val downloadGate: DownloadGate
) : CoroutineWorker(context, params) {

    private val videoId: String get() = inputData.getString(KEY_VIDEO_ID) ?: ""
    private val fileId: Int get() = inputData.getString(KEY_TELEGRAM_FILE_ID)
        ?.toLongOrNull()?.toInt() ?: 0
    private val title: String get() = inputData.getString(KEY_VIDEO_TITLE) ?: videoId
    private val destDir: String? get() = inputData.getString(KEY_DEST_DIR)

    override suspend fun doWork(): Result {
        if (videoId.isBlank() || fileId == 0) return Result.failure()
        Log.d(TAG, "doWork START videoId=$videoId fileId=$fileId attempt=$runAttemptCount")

        // v1.1.2 sequential mode: stay QUEUED while waiting for the download slot so the
        // UI shows an honest "Queued…" state instead of a phantom active transfer.
        repository.saveDownload(
            DownloadTask(videoId = videoId, state = DownloadState.QUEUED, progress = 0f)
        )

        // P1 Downloads UX: run as a foreground service while active so the download
        // survives Doze and shows live progress in the notification shade. Acquired
        // BEFORE the gate so waiting jobs are also exempt from the 10-minute worker cap.
        try {
            setForeground(createForegroundInfo(title, 0))
        } catch (e: Exception) {
            // Foreground not permitted (e.g. notification permission denied) — the
            // download continues as a normal WorkManager job.
            Log.w(TAG, "setForeground unavailable — downloading in background: ${e.message}")
        }

        // v1.1.2: one transfer at a time by default (fair mutex — queue order preserved);
        // parallel mode runs ungated. Everything inside the slot is the old body.
        return downloadGate.withDownloadSlot { gatedTransfer() }
    }

    private suspend fun gatedTransfer(): Result {
        // Promoted from QUEUED → DOWNLOADING only once the slot is ours
        repository.saveDownload(
            DownloadTask(videoId = videoId, state = DownloadState.DOWNLOADING, progress = 0f)
        )

        // Tell TDLib to start downloading — W2 fix: ACTIVE_DOWNLOAD priority (28),
        // NOT 1 (the lowest). Playback windows (32) still preempt bulk downloads.
        try {
            val started = startTdlibDownload(fileId)
            if (started == null) {
                Log.e(TAG, "doWork TDLib DownloadFile failed videoId=$videoId")
                return fail("TDLib DownloadFile failed")
            }
        } catch (e: TelegramFloodWaitException) {
            // W6: FLOOD_WAIT — honour retry-after via the existing backoff instead of failing
            Log.w(TAG, "doWork FLOOD_WAIT retryAfter=${e.retryAfterSeconds}s videoId=$videoId")
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                delay(e.retryAfterSeconds * 1000L.coerceAtMost(60_000L))
                return Result.retry()
            }
            return fail("FLOOD_WAIT: retry after ${e.retryAfterSeconds}s")
        }

        // W3 fix: event-driven progress. TDLib pushes UpdateFile events; the old code
        // polled GetFile every second and wrote Room on every poll. Now progress waits
        // on the event flow and Room writes are throttled to ~2/s at most.
        return coroutineScopeWithEvents()
    }

    /**
     * State machine: waits on UpdateFile events (with 2 s watchdog timeouts so stalls
     * are still detected), throttles DB writes, and reconciles completion.
     * The event collector is a child of doWork's scope — cancelled automatically
     * when the worker returns.
     */
    private suspend fun coroutineScopeWithEvents(): Result = kotlinx.coroutines.coroutineScope {
        val events = Channel<TdApi.File>(Channel.CONFLATED)
        launch {
            telegramClientService.fileUpdates
                .filter { it.id == fileId }
                .collect { events.trySend(it) }
        }
        try {
            downloadLoop(events)
        } finally {
            events.cancel()
        }
    }

    private suspend fun downloadLoop(events: Channel<TdApi.File>): Result {
        var stallCount = 0
        var lastDbWrite = 0L
        while (true) {
            if (isStopped) {
                Log.d(TAG, "downloadLoop STOPPED videoId=$videoId")
                return Result.failure(workDataOf(KEY_ERROR to "cancelled"))
            }

            // Current truth — from the service's event-fed cache, or a fresh GetFile
            val file = telegramClientService.getFileState(fileId) ?: telegramClientService.getFile(fileId)
            if (file == null) {
                // W8 fix: this branch used to `delay(2000); continue` forever without
                // counting a stall — a persistent TdApi.Error made the worker loop
                // infinitely. Now it counts toward the stall threshold.
                stallCount++
                Log.w(TAG, "downloadLoop no file state videoId=$videoId stall=$stallCount")
                if (stallCount >= STALL_THRESHOLD) {
                    return retryOrFail("file state unavailable")
                }
                withTimeoutOrNull(2_000L) { events.receive() }
                continue
            }

            val local = file.local
            val progress = if (file.size > 0) local.downloadedSize.toFloat() / file.size else 0f

            when {
                local.isDownloadingCompleted -> {
                    // Copy file to permanent destination
                    val destPath = copyToDestination(local.path, title, videoId, destDir)
                    Log.d(TAG, "downloadLoop COMPLETE videoId=$videoId path=$destPath")

                    // W8 fix: stop 2x disk usage — delete the TDLib cache copy now that the
                    // file lives at its destination (unless the "destination" IS the cache
                    // file, i.e. the copy fell back to the source itself).
                    if (destPath != local.path) {
                        telegramClientService.send(TdApi.DeleteFile(fileId)) { result ->
                            Log.d(TAG, "downloadLoop DeleteFile result=$result")
                        }
                    }

                    repository.saveDownload(
                        DownloadTask(
                            videoId = videoId,
                            state = DownloadState.COMPLETED,
                            progress = 1f,
                            localPath = destPath
                        )
                    )
                    // Update video row to reflect downloaded state
                    repository.getVideoById(videoId)?.let { video ->
                        repository.updateVideo(
                            video.copy(isDownloaded = true, localPath = destPath, downloadProgress = 1f)
                        )
                    }
                    return Result.success(workDataOf(KEY_LOCAL_PATH to destPath))
                }

                local.isDownloadingActive -> {
                    stallCount = 0
                    // Report progress to WorkManager so UI can observe it
                    setProgress(workDataOf(KEY_PROGRESS to progress))
                    // Throttled Room write (~every 500 ms) instead of once per poll tick
                    val now = System.currentTimeMillis()
                    if (now - lastDbWrite >= 500L) {
                        lastDbWrite = now
                        repository.saveDownload(
                            DownloadTask(videoId = videoId, state = DownloadState.DOWNLOADING, progress = progress)
                        )
                        // Notification progress refresh (~2 Hz → throttled to 1 Hz here)
                        updateForegroundNotification(progress)
                    }
                    // Wait for the next UpdateFile event, or tick at ~1 s for staleness checks
                    withTimeoutOrNull(1_000L) { events.receive() }
                }

                else -> {
                    stallCount++
                    if (stallCount >= STALL_THRESHOLD) {
                        Log.w(TAG, "downloadLoop STALLED videoId=$videoId after $stallCount silent periods")
                        return retryOrFail("stalled")
                    }
                    withTimeoutOrNull(2_000L) { events.receive() }
                }
            }
        }
    }

    /**
     * W8 fix: transient failures use Result.retry() (activating the exponential backoff
     * configured at enqueue time); only the last allowed attempt is terminal.
     */
    private suspend fun retryOrFail(reason: String): Result {
        return if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Log.w(TAG, "retryOrFail reason=$reason videoId=$videoId attempt=$runAttemptCount → RETRY")
            Result.retry()
        } else {
            fail(reason)
        }
    }

    private suspend fun fail(reason: String): Result {
        Log.e(TAG, "fail reason=$reason videoId=$videoId")
        repository.saveDownload(
            DownloadTask(videoId = videoId, state = DownloadState.FAILED, progress = 0f)
        )
        return Result.failure(workDataOf(KEY_ERROR to reason))
    }

    // ── Foreground notification (P1 Downloads UX) ─────────────────────────────

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(DOWNLOAD_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        DOWNLOAD_CHANNEL_ID,
                        "Downloads",
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
    }

    private fun createForegroundInfo(title: String, progressPct: Int): androidx.work.ForegroundInfo {
        ensureChannel()
        val notification = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(com.trixsearch.hasikit.R.drawable.hasikitsmico)
            .setContentTitle("Downloading $title")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progressPct, progressPct == 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            androidx.work.ForegroundInfo(
                DOWNLOAD_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            androidx.work.ForegroundInfo(DOWNLOAD_NOTIFICATION_ID, notification)
        }
    }

    private suspend fun updateForegroundNotification(progress: Float) {
        val pct = (progress * 100).toInt()
        try {
            setForeground(createForegroundInfo(title, pct))
        } catch (e: Exception) {
            Log.w(TAG, "foreground notification refresh failed: ${e.message}")
        }
    }

    private suspend fun startTdlibDownload(fileId: Int): TdApi.File? =
        suspendCancellableCoroutine { cont ->
            // W2 fix: priority 1 was the LOWEST TDLib priority — active user downloads
            // now use ACTIVE_DOWNLOAD (28) so they outrank thumbnails (5).
            telegramClientService.send(TdApi.DownloadFile(fileId, TdlibPriorities.ACTIVE_DOWNLOAD, 0, 0, false)) { result ->
                cont.resume(result as? TdApi.File)
            }
            cont.invokeOnCancellation {}
        }

    // Copy completed TDLib file to permanent destination.
    // If destDir is a content:// SAF URI, write via DocumentFile so the file lands in the
    // user-selected folder. If it is a plain file path, write directly. Falls back to
    // app-private Movies dir when destDir is null or blank.
    private fun copyToDestination(sourcePath: String, title: String, videoId: String, destDir: String?): String {
        val src = java.io.File(sourcePath)
        if (!src.exists()) {
            Log.w(TAG, "copyToDestination source missing: $sourcePath")
            return sourcePath
        }

        val ext = sourcePath.substringAfterLast('.', "mp4")
        val safeId = videoId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(30)
        val safeTitle = title.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").take(60)
        val fileName = "${safeTitle}_${safeId}.$ext"

        // SAF path: destDir is a content:// tree URI from the folder picker
        if (!destDir.isNullOrBlank() && destDir.startsWith("content://")) {
            return try {
                val treeUri = android.net.Uri.parse(destDir)
                val docDir = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri)
                    ?: throw Exception("DocumentFile.fromTreeUri returned null for $destDir")
                // Delete existing file with same name to allow overwrite
                docDir.findFile(fileName)?.delete()
                val mimeType = when (ext.lowercase()) {
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    "mov" -> "video/quicktime"
                    else -> "video/mp4"
                }
                val destDoc = docDir.createFile(mimeType, fileName)
                    ?: throw Exception("DocumentFile.createFile failed for $fileName in $destDir")
                context.contentResolver.openOutputStream(destDoc.uri)?.use { out ->
                    src.inputStream().use { it.copyTo(out) }
                } ?: throw Exception("openOutputStream returned null for ${destDoc.uri}")
                Log.d(TAG, "[DOWNLOAD_PATH] SAF copy success uri=${destDoc.uri}")
                // Return the content URI string so the player can open it via ContentResolver
                destDoc.uri.toString()
            } catch (e: Exception) {
                Log.e(TAG, "copyToDestination SAF failed, falling back to app-private", e)
                copyToAppPrivate(src, fileName)
            }
        }

        // Plain file path: destDir is an absolute path string
        if (!destDir.isNullOrBlank() && !destDir.startsWith("content://")) {
            return try {
                val dir = java.io.File(destDir).also { it.mkdirs() }
                val dest = java.io.File(dir, fileName)
                src.copyTo(dest, overwrite = true)
                Log.d(TAG, "[DOWNLOAD_PATH] file path copy success path=${dest.absolutePath}")
                dest.absolutePath
            } catch (e: Exception) {
                Log.e(TAG, "copyToDestination file path failed, falling back to app-private", e)
                copyToAppPrivate(src, fileName)
            }
        }

        // No destDir set: use app-private Movies directory
        return copyToAppPrivate(src, fileName)
    }

    // Fallback: copy to app-private Movies directory (always writable, no permissions needed)
    private fun copyToAppPrivate(src: java.io.File, fileName: String): String {
        val dir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)
            ?: context.filesDir
        dir.mkdirs()
        val dest = java.io.File(dir, fileName)
        return try {
            src.copyTo(dest, overwrite = true)
            Log.d(TAG, "[DOWNLOAD_PATH] app-private fallback path=${dest.absolutePath}")
            dest.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "copyToAppPrivate failed", e)
            src.absolutePath
        }
    }

    companion object {
        // Unique work name per video — prevents duplicate workers for the same video
        fun workName(videoId: String) = "download_$videoId"

        fun buildInputData(
            videoId: String,
            telegramFileId: String,
            title: String,
            destDir: String? = null
        ): Data = workDataOf(
            KEY_VIDEO_ID to videoId,
            KEY_TELEGRAM_FILE_ID to telegramFileId,
            KEY_VIDEO_TITLE to title,
            KEY_DEST_DIR to destDir
        )
    }
}
