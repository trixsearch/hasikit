package com.trixsearch.hasikit.download

import android.app.PendingIntent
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
import com.trixsearch.hasikit.telegram.streaming.TelegramFileIdResolver
import com.trixsearch.hasikit.util.AppLanguage
import com.trixsearch.hasikit.util.tStatic
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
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
// v1.1.6 (issue #13): PER-VIDEO foreground notification ids. The old single shared
// id (1001) meant every active worker fought over ONE notification: completing
// worker A cancelled the shared notification, which killed the WorkManager
// foreground service and took the STILL-QUEUED worker B down with it — the exact
// "one video downloads and the next one never starts" bug. Now each transfer owns
// its own notification slot, and the completion update REUSES the same id so the
// user sees "Downloading…" flip to "Downloaded" in the SAME notification
// (request: "when a video is downloaded its notification should also been
// updated as completed in the same notification", Metrolist-style).
private const val DOWNLOAD_NOTIFICATION_BASE = 1_100_000

/** Stable per-video notification id (progress AND completion share it). */
internal fun downloadNotificationId(videoId: String): Int =
    DOWNLOAD_NOTIFICATION_BASE + (kotlin.math.abs(videoId.hashCode()) % 90_000)

// v1.1.7 (issue #15 pt.27): the COMPLETED notification posts on its OWN id. Posting
// "Downloaded" on the progress id raced the WorkManager foreground-service teardown:
// the FGS stop re-published the last foreground ("Downloading…") notification AFTER
// our delayed post, so a finished download sometimes showed "downloading" again —
// and its Pause/Stop buttons were dead (no worker behind them). A separate id is
// invisible to the FGS lifecycle; both slots are cancelled by the action receiver.
internal const val COMPLETED_NOTIFICATION_OFFSET = 500_000

/** Stable per-video notification id for the completed card. */
internal fun downloadCompletedNotificationId(videoId: String): Int =
    downloadNotificationId(videoId) + COMPLETED_NOTIFICATION_OFFSET

@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val repository: VideoRepository,
    private val telegramClientService: TelegramClientService,
    // v1.1.2: sequential-by-default download scheduling (parallel via Settings)
    private val downloadGate: DownloadGate,
    // v1.1.11: shared stale-file-id recovery (the SAME root cause as the player's
    // error-2000 — ids die with the TDLib session; the message is the stable identity)
    private val fileIdResolver: TelegramFileIdResolver
) : CoroutineWorker(context, params) {

    private val videoId: String get() = inputData.getString(KEY_VIDEO_ID) ?: ""
    // v1.1.11: MUTABLE — a stale id from inputData can be swapped for a fresh one
    // mid-flight (post-restart TDLib ids are dead; see TelegramFileIdResolver).
    private var fileId: Int = 0
    private val title: String get() = inputData.getString(KEY_VIDEO_TITLE) ?: videoId
    private val destDir: String? get() = inputData.getString(KEY_DEST_DIR)

    override suspend fun doWork(): Result {
        fileId = inputData.getString(KEY_TELEGRAM_FILE_ID)?.toLongOrNull()?.toInt() ?: 0
        if (videoId.isBlank() || fileId == 0) return Result.failure()
        Log.d(TAG, "doWork START videoId=$videoId fileId=$fileId attempt=$runAttemptCount")

        // v1.1.14 (PHANTOM-TRANSFER PRE-FLIGHT — the heal-vs-worker fight): a
        // worker must never START a transfer for a video whose DB row already
        // says downloaded with the file present on disk. v1.1.13 healed such
        // rows repeatedly while the worker kept re-marking them DOWNLOADING —
        // the Library flickered (videos hiding and reappearing) and the phantom
        // transfer burned bandwidth for nothing. If the file is already there,
        // record the completion honestly and exit WITHOUT touching TDLib.
        if (videoAlreadyDownloaded()) {
            Log.w(TAG, "doWork — videoId=$videoId already downloaded — completing without transfer")
            val video = repository.getVideoById(videoId)
            val destPath = video?.localPath
            if (destPath != null) {
                saveTask(DownloadState.COMPLETED, 1f, destPath)
            } else {
                runCatching { repository.deleteDownload(videoId) }
            }
            DownloadNotifs.cancelSlots(context, videoId)
            return Result.success(workDataOf(KEY_LOCAL_PATH to (destPath ?: "")))
        }

        // v1.1.2 sequential mode: stay QUEUED while waiting for the download slot so the
        // UI shows an honest "Queued…" state instead of a phantom active transfer.
        saveTask(DownloadState.QUEUED, 0f)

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

    /**
     * v1.1.14: true when the video row already says downloaded AND the file is
     * present at a PERMANENT location (not TDLib's volatile cache). Used as the
     * worker's pre-flight guard so a phantom transfer never starts.
     */
    private suspend fun videoAlreadyDownloaded(): Boolean {
        val video = runCatching { repository.getVideoById(videoId) }.getOrNull() ?: return false
        val path = video.localPath ?: return false
        if (!video.isDownloaded || path.isBlank()) return false
        if (path.startsWith(context.filesDir.resolve("tdlib").absolutePath)) return false
        if (path.startsWith("content://")) return true
        return java.io.File(path).exists()
    }

    /**
     * v1.1.11 (DRY + queuedAt fix): the ONE task-write helper. Every worker write
     * previously constructed a FRESH DownloadTask with the default queuedAt=0 — the
     * REPLACE insert wiped the enqueue timestamp, the Library's stable-order sort
     * degraded to videoId order and the downloading list visibly reshuffled on every
     * progress tick. All writes now MERGE onto the existing row (queuedAt and
     * localPath survive state/progress updates).
     *
     * v1.1.14 (NO RESURRECTION — "after deleting the download the glitches keep
     * coming"): if the task row is GONE (user deleted the download while the
     * worker was mid-flight) the worker must NOT re-insert it — the old upsert
     * resurrected the deleted row on every progress tick, so a deleted download
     * kept reappearing in the Downloading section forever. A deleted row means a
     * deleted download; writes into it are dropped. A COMPLETED row is likewise
     * never downgraded (a finished download always wins).
     */
    private suspend fun saveTask(state: DownloadState, progress: Float, localPath: String? = null) {
        val existing = runCatching { repository.getDownload(videoId) }.getOrNull() ?: return
        if (existing.state == DownloadState.COMPLETED && state != DownloadState.COMPLETED) return
        repository.saveDownload(
            DownloadTask(
                videoId = videoId,
                state = state,
                progress = progress,
                localPath = localPath ?: existing.localPath,
                queuedAt = existing.queuedAt
            )
        )
    }

    private suspend fun gatedTransfer(): Result {
        // Promoted from QUEUED → DOWNLOADING only once the slot is ours
        saveTask(DownloadState.DOWNLOADING, 0f)

        // Tell TDLib to start downloading — W2 fix: ACTIVE_DOWNLOAD priority (28),
        // NOT 1 (the lowest). Playback windows (32) still preempt bulk downloads.
        try {
            var started = startTdlibDownload(fileId)
            if (started == null) {
                // v1.1.11 STALE-FILE-ID RECOVERY (the "3 of 4 simultaneous downloads
                // fail instantly" bug from the user's screen recording): TDLib ids are
                // only valid inside the session that created them — after an app
                // restart every cached id is dead, DownloadFile returns an Error and
                // the worker gave up as "Download failed — tap retry" (retry then hit
                // the SAME dead id and failed again). The id is refreshed from the
                // stable (chatId, messageId) via the shared resolver, persisted into
                // the video row, and the transfer retried ONCE before failing.
                val fresh = runCatching {
                    fileIdResolver.liveFileIdFor(videoId, fileId.toLong())
                }.getOrNull()
                if (fresh != null && fresh != fileId.toLong()) {
                    Log.w(TAG, "gatedTransfer — STALE fileId=$fileId refreshed → $fresh videoId=$videoId")
                    fileId = fresh.toInt()
                    started = startTdlibDownload(fileId)
                }
            }
            if (started == null) {
                Log.e(TAG, "doWork TDLib DownloadFile failed videoId=$videoId fileId=$fileId")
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
                    // v1.1.13 CRITICAL FIX ("100% downloading it is showing in library
                    // but it is not completing for a minute" + the pause/resume-from-25%
                    // dance): the copy from TDLib's cache to the destination can take a
                    // WHILE on big files. Three things now happen:
                    //   1. the card flips to an honest indeterminate "Saving…" state
                    //      BEFORE the copy (the old card sat at 98-99% "Downloading…"
                    //      for the whole copy, looking exactly like a stuck download),
                    //   2. the DB row marks progress 1.0,
                    //   3. the WHOLE completion sequence runs under NonCancellable —
                    //      a Pause mid-copy cancels the worker's coroutine, and the
                    //      old code lost the finished file (the cancellation fired at
                    //      the first suspension point AFTER the copy, before the
                    //      COMPLETED row was written — the transfer then restarted from
                    // TDLib's partial cache: the exact "resumes from 25%, then 33%,
                    // 43%, 47%..." pattern). Now the finished file is recorded
                    //      deterministically whatever the user taps.
                    return withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
                        saveTask(DownloadState.DOWNLOADING, 1f)
                        runCatching { updateFinalizingNotification() }
                        Log.d(TAG, "downloadLoop COMPLETE — finalizing (copying to destination) videoId=$videoId")
                        val destPath = copyToDestination(local.path, title, videoId, destDir)
                        if (destPath == null) {
                            Log.w(TAG, "downloadLoop copy failed videoId=$videoId — retrying")
                            return@withContext retryOrFail("copy to destination failed")
                        }
                        Log.d(TAG, "downloadLoop COMPLETE videoId=$videoId path=$destPath")

                        // v1.1.14 (DELETED-DURING-COPY GUARD): if the user deleted or
                        // stopped the download while the copy was running, the task row
                        // is gone — the copy result is discarded (file removed, nothing
                        // recorded) instead of resurrecting a download the user
                        // explicitly removed.
                        if (runCatching { repository.getDownload(videoId) }.getOrNull() == null) {
                            Log.w(TAG, "downloadLoop — task row deleted during copy videoId=$videoId — discarding result")
                            if (!destPath.startsWith("content://")) {
                                runCatching { java.io.File(destPath).takeIf { it.isFile }?.delete() }
                            }
                            DownloadNotifs.cancelSlots(context, videoId)
                            return@withContext Result.success(workDataOf(KEY_LOCAL_PATH to ""))
                        }

                        // W8 fix: stop 2x disk usage — delete the TDLib cache copy now that the
                        // file lives at its destination (unless the "destination" IS the cache
                        // file, i.e. the copy fell back to the source itself).
                        if (destPath != local.path) {
                            runCatching {
                                telegramClientService.send(TdApi.DeleteFile(fileId)) { result ->
                                    Log.d(TAG, "downloadLoop DeleteFile result=$result")
                                }
                            }
                        }

                        // v1.1.11 (DRY): the one saveTask helper — preserves queuedAt/localPath
                        saveTask(DownloadState.COMPLETED, 1f, destPath)
                        // Update video row to reflect downloaded state
                        repository.getVideoById(videoId)?.let { video ->
                            // v1.1.15: documents carry no TDLib duration (they indexed
                            // as 0, which broke the Library duration sort and the info
                            // sheet) — probe the REAL duration off the finished file.
                            val probed = if (video.duration <= 0)
                                com.trixsearch.hasikit.util.MediaProbe.durationMs(context, destPath) else 0L
                            repository.updateVideo(
                                video.copy(
                                    isDownloaded = true,
                                    localPath = destPath,
                                    downloadProgress = 1f,
                                    duration = if (video.duration <= 0 && probed > 0) probed else video.duration
                                )
                            )
                            if (video.duration <= 0 && probed > 0) {
                                Log.d(TAG, "downloadLoop probed duration ${probed}ms for videoId=$videoId")
                            }
                            // v1.1.17 SRT (request: "these srt will automatically
                            // download when someone downloads the movie tamil-tel"):
                            // the companion .srt matched to this video (exact name or
                            // same runtime — SubtitleMatcher) downloads now and lands
                            // BESIDE the video with the same base name, VLC sidecar
                            // style. Failures are silent — the video download itself
                            // is already complete and must never be affected.
                            if (video.subtitleFileId.isNotBlank()) {
                                val srtPath = runCatching {
                                    downloadCompanionSubtitle(video.subtitleFileId, destPath, video.subtitleFileName)
                                }.getOrNull()
                                if (srtPath != null) {
                                    Log.d(TAG, "companion subtitle saved videoId=$videoId path=$srtPath")
                                    runCatching {
                                        repository.updateVideo(
                                            video.copy(
                                                isDownloaded = true,
                                                localPath = destPath,
                                                downloadProgress = 1f,
                                                subtitlePath = srtPath
                                            )
                                        )
                                    }
                                } else {
                                    Log.w(TAG, "companion subtitle skipped videoId=$videoId (fetch or copy failed)")
                                }
                            }
                        }
                        // v1.1.14 (Metrolist parity — "their notification vanish after
                        // the file is downloaded"): no completed card is posted anymore;
                        // every slot for this video is cleared a beat after the worker
                        // finishes, so the WorkManager FGS teardown cannot re-post the
                        // last progress card. The shade simply ends up clean.
                        DownloadNotifs.vanishOnComplete(context, videoId)
                        Result.success(workDataOf(KEY_LOCAL_PATH to destPath))
                    }
                }

                local.isDownloadingActive -> {
                    stallCount = 0
                    // v1.1.10 PAUSE RACE FIX: check isStopped ONE more time right before
                    // the DB write — pauseDownload cancels the worker and then writes the
                    // authoritative PAUSED row; a progress tick landing in between used to
                    // overwrite PAUSED back to DOWNLOADING (a phantom "downloading" row with
                    // no live worker — the "vanished/stuck" download). Stopped workers
                    // never write progress again.
                    if (isStopped) {
                        Log.d(TAG, "downloadLoop STOPPED before DB write videoId=$videoId")
                        return Result.failure(workDataOf(KEY_ERROR to "cancelled"))
                    }
                    // Report progress to WorkManager so UI can observe it
                    setProgress(workDataOf(KEY_PROGRESS to progress))
                    // Throttled Room write (~every 500 ms) instead of once per poll tick
                    val now = System.currentTimeMillis()
                    if (now - lastDbWrite >= 500L) {
                        lastDbWrite = now
                        saveTask(DownloadState.DOWNLOADING, progress)
                        // Notification progress refresh (~2 Hz → throttled to 1 Hz here)
                        updateForegroundNotification(progress)
                    }
                    // Wait for the next UpdateFile event, or tick at ~1 s for staleness checks
                    withTimeoutOrNull(1_000L) { events.receive() }
                }

                else -> {
                    // v1.1.14 SELF-HEAL ("downloading is not completing / glitches"):
                    // the transfer dropped without completing — TDLib downloads are
                    // FILE-level, so the player's windowed streaming of the same file
                    // CANCELS this transfer on close; network switches and FLOOD_WAIT
                    // do the same. The old code just counted a stall and retried the
                    // whole worker with a 30 s backoff — downloads sat "not completing
                    // for a long time". The transfer is now re-issued immediately
                    // (TDLib resumes from its partial cache, never from zero) and
                    // only a PERSISTENT failure escalates to retry/backoff. A pause/
                    // stop landing in the microseconds between the isStopped check
                    // and the re-issue is detected and undone so a cancelled worker
                    // can never leave a headless TDLib transfer running.
                    if (!isStopped) {
                        Log.w(TAG, "downloadLoop transfer inactive videoId=$videoId — re-issuing DownloadFile")
                        runCatching { startTdlibDownload(fileId) }
                        if (isStopped) {
                            runCatching {
                                telegramClientService.send(TdApi.CancelDownloadFile(fileId, false)) { }
                            }
                            return Result.failure(workDataOf(KEY_ERROR to "cancelled"))
                        }
                    }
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
        // v1.1.12: a terminal failure clears the worker's cards — the shade must
        // never keep a "downloading" ghost for a transfer that is already dead.
        DownloadNotifs.cancelSlots(context, videoId)
        // v1.1.5: a late worker failure must NOT clobber an already-completed
        // download — after watching a fully downloaded video the main screen kept
        // showing "Failed" because a stale/stalled worker overwrote the COMPLETED
        // task row. A finished download always wins.
        val existingTask = repository.getDownload(videoId)
        val existingVideo = repository.getVideoById(videoId)
        val alreadyDone = existingTask?.state == DownloadState.COMPLETED || (existingVideo?.isDownloaded == true)
        if (!alreadyDone) {
            saveTask(DownloadState.FAILED, 0f)
        } else {
            Log.w(TAG, "fail suppressed — videoId=$videoId is already downloaded")
        }
        return Result.failure(workDataOf(KEY_ERROR to reason))
    }

    // ── Foreground notification (P1 Downloads UX) ─────────────────────────────

    // ── Foreground notification (P1 Downloads UX) ─────────────────────────────
    // v1.1.12 (DRY): every notification helper now lives in DownloadNotifs — the
    // language resolution, channel, completed card and slot cancelling are shared
    // with DownloadActionReceiver and HasikitDownloadManager. This worker only
    // builds the ONGOING foreground progress card (it owns setForeground semantics).

    /** Pause/Stop notification action buttons (v1.1.4 request). */
    private fun actionButtons(): List<NotificationCompat.Action> {
        val pausePi = PendingIntent.getBroadcast(
            context, videoId.hashCode(),
            com.trixsearch.hasikit.download.DownloadActionReceiver.pauseIntent(context, videoId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getBroadcast(
            context, (videoId + "_stop").hashCode(),
            com.trixsearch.hasikit.download.DownloadActionReceiver.stopIntent(context, videoId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val lang = DownloadNotifs.language(context)
        return listOf(
            NotificationCompat.Action(0, tStatic(lang, "notif_pause"), pausePi),
            NotificationCompat.Action(0, tStatic(lang, "notif_stop"), stopPi)
        )
    }

    private fun createForegroundInfo(title: String, progressPct: Int): androidx.work.ForegroundInfo {
        DownloadNotifs.ensureChannel(context)
        val lang = DownloadNotifs.language(context)
        val notification = NotificationCompat.Builder(context, DownloadNotifs.CHANNEL_ID)
            .setSmallIcon(com.trixsearch.hasikit.R.drawable.hasikitsmico)
            .setContentTitle(tStatic(lang, "notif_downloading").replace("%1", title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progressPct, progressPct == 0)
            // v1.1.4: pause + stop straight from the notification shade
            // (addAction per action — NotificationCompat.Builder has no List variant)
            .apply { actionButtons().forEach { addAction(it) } }
            .build()
        return foregroundInfo(notification)
    }

    private suspend fun updateForegroundNotification(progress: Float) {
        val pct = (progress * 100).toInt()
        try {
            setForeground(createForegroundInfo(title, pct))
        } catch (e: Exception) {
            Log.w(TAG, "foreground notification refresh failed: ${e.message}")
        }
    }

    /**
     * v1.1.13: the FINALIZING card — indeterminate "Saving…" while the completed
     * file copies to its destination. The old card froze at the last progress tick
     * (98-99% "Downloading…") for the whole copy duration, which looked exactly like
     * a stuck download.
     */
    private suspend fun updateFinalizingNotification() {
        try {
            setForeground(createFinalizingInfo(title))
        } catch (e: Exception) {
            Log.w(TAG, "finalizing notification failed: ${e.message}")
        }
    }

    private fun createFinalizingInfo(title: String): androidx.work.ForegroundInfo {
        DownloadNotifs.ensureChannel(context)
        val lang = DownloadNotifs.language(context)
        val notification = NotificationCompat.Builder(context, DownloadNotifs.CHANNEL_ID)
            .setSmallIcon(com.trixsearch.hasikit.R.drawable.hasikitsmico)
            .setContentTitle(tStatic(lang, "notif_saving").replace("%1", title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .build()
        return foregroundInfo(notification)
    }

    /**
     * v1.1.14 (DRY): the ONE ForegroundInfo wrapper — the per-SDK type flag and
     * the per-video notification slot were previously copy-pasted in both
     * createForegroundInfo and createFinalizingInfo.
     */
    private fun foregroundInfo(notification: android.app.Notification): androidx.work.ForegroundInfo {
        val notifId = downloadNotificationId(videoId)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            androidx.work.ForegroundInfo(
                notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            androidx.work.ForegroundInfo(notifId, notification)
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

    /**
     * v1.1.17 SRT: fetch the matched .srt channel document and save it BESIDE the
     * just-finished video with the SAME base name (VLC sidecar convention), so
     * the player auto-attaches it and it shows in the subtitle picker. Runs
     * strictly AFTER the video is complete; every failure returns null quietly.
     */
    private suspend fun downloadCompanionSubtitle(
        subtitleFileId: String,
        videoDestPath: String,
        subtitleFileName: String
    ): String? = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val srtId = subtitleFileId.toLongOrNull()?.toInt()
        if (srtId == null || srtId == 0) {
            Log.w(TAG, "companion subtitle: unusable file id '$subtitleFileId'")
            return@withContext null
        }

        // 1. TDLib download — subtitle files are tiny; 60 s is generous.
        var srcPath: String? = null
        withTimeoutOrNull(60_000L) {
            while (srcPath == null) {
                val f = telegramClientService.getFileState(srtId) ?: telegramClientService.getFile(srtId)
                val local = f?.local
                when {
                    local != null && local.isDownloadingCompleted && local.path.isNotBlank() ->
                        srcPath = local.path
                    // TDLib refused/abandoned the transfer (e.g. stale id) — stop waiting.
                    local != null && !local.isDownloadingActive && !local.isDownloadingCompleted ->
                        return@withTimeoutOrNull
                    else -> kotlinx.coroutines.delay(400)
                }
            }
        }
        val src = srcPath?.let { java.io.File(it) }?.takeIf { it.exists() }
        if (src == null) {
            Log.w(TAG, "companion subtitle: TDLib fetch failed for id=$srtId")
            return@withContext null
        }

        val srtExt = subtitleFileName.substringAfterLast('.', "srt").lowercase().ifBlank { "srt" }
        // v1.1.17: destDir is a property with a getter — capture it once so the
        // smart-cast below works.
        val destinationDir = destDir

        // 2a. SAF destination — create the .srt in the SAME tree as the video.
        if (!destinationDir.isNullOrBlank() && destinationDir.startsWith("content://")) {
            try {
                val docDir = androidx.documentfile.provider.DocumentFile.fromTreeUri(
                    context, android.net.Uri.parse(destinationDir)
                ) ?: return@withContext null
                // The video's document name → same base name for the subtitle.
                val videoName = runCatching {
                    context.contentResolver.query(android.net.Uri.parse(videoDestPath), null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
                    }
                }.getOrNull()
                val srtName = "${(videoName ?: title).substringBeforeLast('.')}.$srtExt"
                docDir.findFile(srtName)?.delete()
                val mime = if (srtExt == "vtt") "text/vtt" else "application/x-subrip"
                val destDoc = docDir.createFile(mime, srtName) ?: return@withContext null
                context.contentResolver.openOutputStream(destDoc.uri)?.use { out ->
                    src.inputStream().use { it.copyTo(out) }
                } ?: return@withContext null
                return@withContext destDoc.uri.toString()
            } catch (e: Exception) {
                Log.w(TAG, "companion subtitle: SAF copy failed (${e.message}) — trying file path")
            }
        }

        // 2b. Plain file path — the .srt becomes a SIBLING of the video file.
        if (videoDestPath.startsWith("content://")) return@withContext null
        val videoFile = java.io.File(videoDestPath)
        val dest = java.io.File(videoFile.parentFile, videoFile.nameWithoutExtension + "." + srtExt)
        runCatching {
            src.copyTo(dest, overwrite = true)
            Log.d(TAG, "[DOWNLOAD_PATH] companion subtitle path=${dest.absolutePath}")
            dest.absolutePath
        }.getOrNull()
    }

    // Copy completed TDLib file to permanent destination.
    // If destDir is a content:// SAF URI, write via DocumentFile so the file lands in the
    // user-selected folder. If it is a plain file path, write directly. Falls back to
    // app-private Movies dir when destDir is null or blank.
    //
    // v1.1.8 (issue #17): THE SERIES-DELETE ROOT CAUSE — this function used to
    // return the TDLib CACHE path (local.path) whenever the copy failed or the
    // source went missing, and a COMPLETED row was recorded against that cache
    // path. TDLib's file cache is volatile: once E3/E4/E5 start downloading, the
    // new cached files evict the OLD ones (E1/E2's), so fileExists() on E1/E2's
    // "permanent" path later fails and the downloads-table observer's
    // verifyDownloadedFiles() heals them to not-downloaded — the exact
    // "canceling E3-E5 also deleted E1 and E2" phenomenon. A cache path is now
    // NEVER recorded as the permanent download: a failed copy retries honestly
    // instead of silently lying in the DB.
    private fun copyToDestination(sourcePath: String, title: String, videoId: String, destDir: String?): String? {
        val src = java.io.File(sourcePath)
        if (!src.exists()) {
            Log.w(TAG, "copyToDestination source missing: $sourcePath — retrying (never record the volatile cache path)")
            return null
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

    // Fallback: copy to app-private Movies directory (always writable, no permissions needed).
    // v1.1.8 (issue #17): returns null on failure — NEVER the TDLib cache source path.
    private fun copyToAppPrivate(src: java.io.File, fileName: String): String? {
        val dir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)
            ?: context.filesDir
        dir.mkdirs()
        val dest = java.io.File(dir, fileName)
        return try {
            src.copyTo(dest, overwrite = true)
            Log.d(TAG, "[DOWNLOAD_PATH] app-private fallback path=${dest.absolutePath}")
            dest.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "copyToAppPrivate failed — worker will retry (cache path never recorded)", e)
            null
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
