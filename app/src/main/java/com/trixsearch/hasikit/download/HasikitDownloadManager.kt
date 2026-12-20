package com.trixsearch.hasikit.download

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.trixsearch.hasikit.domain.model.DownloadState
import com.trixsearch.hasikit.domain.model.DownloadTask
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

private const val TAG = "HasikitDownload"

@Singleton
class HasikitDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: VideoRepository,
    private val telegramClientService: TelegramClientService
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val workManager = WorkManager.getInstance(context)

    private val _downloadTasks = MutableStateFlow<Map<String, DownloadTask>>(emptyMap())
    val downloadTasks: StateFlow<Map<String, DownloadTask>> = _downloadTasks

    // Custom download path — set by SettingsViewModel when user picks a folder
    val customDownloadPath = MutableStateFlow("")

    // Gallery visibility — synced from SettingsViewModel; used by DownloadWorker to decide storage location
    val galleryVisible = MutableStateFlow(false)

    // Delete files when deleted in app — true = immediate delete, false = move to trash
    val deleteFilesOnDelete = MutableStateFlow(true)

    // Bug fix #4: Thumbnail cache invalidation signal — SettingsViewModel increments this after
    // clearing thumbnail cache; HomeViewModel observes it and calls invalidateAndReloadThumbnails()
    val thumbnailCacheVersion = MutableStateFlow(0)

    // P1 Downloads UX fix: the "Wi-Fi only" setting was previously shown in Settings but
    // NEVER enforced — WorkManager constraints were always NetworkType.CONNECTED. Now the
    // manager reads the same preference (same DataStore instance as SettingsScreen) and
    // builds UNMETERED constraints when enabled.
    private val KEY_WIFI_ONLY_MGR = booleanPreferencesKey("wifi_only_downloads")
    val wifiOnly: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_WIFI_ONLY_MGR] ?: false }
        .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), false)

    init {
        // Sync in-memory state from Room DB on startup
        scope.launch {
            repository.getAllDownloads().collect { tasks ->
                _downloadTasks.value = tasks.associateBy { it.videoId }
                // v1.1.11 ("downloads shown twice — 0% in Downloading AND in
                // Downloaded"): a task row stuck in a non-terminal state while the
                // video row already says DOWNLOADED (and the file exists on disk) is
                // a stale duplicate — the user's screen recording showed S03E02 at
                // "Downloading 0%" while the same episode sat completed in "Downloaded
                // (1)". Heal the task row to COMPLETED so the two lists can never
                // disagree again.
                healStaleTasksAgainstVideoRows(tasks)
                // v1.1.6 (issue #13): QUEUE PUMP — every time the downloads table
                // changes (a video completes, pauses, stops or is deleted) make sure a
                // live WorkManager job exists for EVERY row still marked QUEUED. The
                // old flow relied solely on the DownloadGate mutex releasing; a worker
                // killed by the shared-notification bug (or by process death) left the
                // queue stuck — "it doesn't start the next one". The pump re-enqueues
                // (ExistingWorkPolicy.KEEP — live work is never duplicated) so the next
                // video in line always starts after the previous one finishes.
                pumpQueuedDownloads(tasks)
                // v1.1.7 (issues #15 pt.1 + pt.11): FILE EXISTENCE RECONCILIATION —
                // every time the table settles, COMPLETED rows whose localPath no
                // longer exists on disk (file deleted externally, cleared by Storage
                // Management, or the TDLib cache evicted it) are HEALED back to
                // not-downloaded so the Download button works again. This is the
                // "app is maybe thinking the file is already in it while the file is
                // not there" bug: the Room row said COMPLETED/isDownloaded while the
                // bytes were gone, so re-download never started.
                verifyDownloadedFiles(tasks)
                // v1.1.10 ("downloads stop / vanish after tab switches"): STALE-ROW
                // reconciliation now runs periodically (debounced here, not only at app
                // start) — a DOWNLOADING row whose worker died mid-session heals to
                // PAUSED (resumable, visible) instead of spinning forever, which
                // previously made the list look stuck/empty after coming back to the tab.
                reconcileStaleDownloadsIfNeeded(tasks)
            }
        }
        // W8 fix: reconcile stale DOWNLOADING/QUEUED rows after process death. A worker
        // killed with the process leaves the DB row stuck at DOWNLOADING forever; there
        // is no live WorkManager job after restart, so mark them PAUSED (resumable).
        scope.launch { reconcileStaleDownloads() }
        Log.d(TAG, "HasikitDownloadManager initialized (WorkManager mode)")
    }

    /**
     * v1.1.7 (issues #15 pt.1 + pt.11): heal phantom "already downloaded" rows.
     *
     * A COMPLETED task whose localPath no longer exists on disk is reset to
     * not-downloaded: the downloads row is deleted, the video row's
     * isDownloaded/localPath cleared, and any lingering TDLib cache copy of the
     * file is dropped so the next DownloadFile genuinely re-fetches. Runs after
     * every downloads-table change and on demand from Storage Management after a
     * cache clear (which deletes physical files without touching the DB).
     */
    private suspend fun verifyDownloadedFiles(tasks: List<DownloadTask>) {
        for (task in tasks) {
            if (task.state != DownloadState.COMPLETED) continue
            val path = task.localPath ?: continue
            // v1.1.8 (issue #17): a localPath inside TDLib's own files cache is NEVER a
            // valid permanent download (that cache is volatile and gets evicted as soon
            // as later episodes download — the "canceling E3-E5 deleted E1/E2" bug).
            // Such rows heal immediately so the Download button offers a clean re-download.
            if (path.startsWith(tdlibCacheDir())) {
                Log.w(TAG, "verifyDownloadedFiles — COMPLETED row points into the volatile " +
                    "TDLib cache videoId=${task.videoId} — healing to not-downloaded")
                repository.deleteDownload(task.videoId)
                repository.getVideoById(task.videoId)?.let {
                    repository.updateVideo(it.copy(isDownloaded = false, localPath = null, downloadProgress = 0f))
                }
                continue
            }
            if (fileExists(path)) continue
            val video = repository.getVideoById(task.videoId)
            Log.w(TAG, "verifyDownloadedFiles — COMPLETED row but file missing " +
                "videoId=${task.videoId} path=$path — healing to not-downloaded")
            // Drop the DB row so the queue/Downloading list loses the phantom too
            repository.deleteDownload(task.videoId)
            video?.let {
                repository.updateVideo(it.copy(isDownloaded = false, localPath = null, downloadProgress = 0f))
            }
            // Purge any TDLib-side cache copy so a re-download re-fetches bytes
            video?.telegramFileId?.toLongOrNull()?.let { fileId ->
                runCatching {
                    telegramClientService.send(TdApi.DeleteFile(fileId.toInt())) { }
                }
            }
        }
    }

    /** v1.1.8 (issue #17): the directory TDLib caches its downloads in — a localPath
     *  under here was never a permanent download. Matches SetTdlibParameters' files dir. */
    private fun tdlibCacheDir(): String =
        File(context.filesDir, "tdlib").absolutePath

    /**
     * v1.1.14 (DRY): cancel the WorkManager job AND the TDLib transfer for a
     * video — the pair every pause/stop/delete/heal/resume path needs. Errors
     * are swallowed on purpose: every caller treats an already-dead transfer as
     * success (idempotent cleanup).
     */
    private fun killTransfer(videoId: String, telegramFileId: String?) {
        runCatching { workManager.cancelUniqueWork(DownloadWorker.workName(videoId)) }
        telegramFileId?.toLongOrNull()?.let { fileId ->
            runCatching {
                telegramClientService.send(TdApi.CancelDownloadFile(fileId.toInt(), false)) { }
            }
        }
    }

    /** True when a stored download path is live on disk (plain path or SAF URI). */
    private fun fileExists(path: String): Boolean = runCatching {
        if (path.startsWith("content://")) {
            val doc = androidx.documentfile.provider.DocumentFile.fromSingleUri(
                context, android.net.Uri.parse(path)
            )
            doc?.exists() == true
        } else {
            java.io.File(path).exists()
        }
    }.getOrDefault(false)

    /**
     * v1.1.11: a task row in a non-terminal state (QUEUED/DOWNLOADING/PAUSED/FAILED)
     * whose video row is ALREADY downloaded with the file present on disk is a stale
     * duplicate — usually a re-download enqueued over a completed transfer (catalog
     * snapshots lag the DB row, so the Home button showed "download" for a finished
     * video and the tap re-enqueued it). Healed to COMPLETED so:
     *   - the Library "Downloading" section stops showing a phantom "0%" card,
     *   - the video stays exactly once, in "Downloaded",
     *   - the queue stops feeding the phantom worker transfer bandwidth.
     *
     * v1.1.14 (the heal-vs-worker FIGHT — "library glitch / videos hide and
     * reappear"): the user's log showed this heal firing every ~500 ms forever.
     * Root cause: the heal flipped the row to COMPLETED but LEFT the phantom
     * worker alive — the worker's next throttled progress write flipped it back to
     * DOWNLOADING, the heal flipped it again, and the Library list flickered
     * between the sections (the item "hiding" and reappearing) while a dead-weight
     * TDLib transfer ran in the background. The heal now KILLS the phantom first:
     * WorkManager job cancelled, TDLib transfer cancelled, notification slots
     * cleared — THEN the row is healed. The fight is structurally impossible now.
     */
    private suspend fun healStaleTasksAgainstVideoRows(tasks: List<DownloadTask>) {
        for (task in tasks) {
            if (task.state == DownloadState.COMPLETED) continue
            val video = repository.getVideoById(task.videoId) ?: continue
            if (!video.isDownloaded || video.localPath.isNullOrBlank()) continue
            if (!fileExists(video.localPath)) continue
            // The file IS on disk — the non-terminal task row is a phantom.
            Log.w(
                TAG, "healStaleTasks — task state=${task.state} but video already " +
                    "downloaded videoId=${task.videoId} — killing phantom worker and healing task to COMPLETED"
            )
            // v1.1.14: kill the phantom worker BEFORE healing the row, so no live
            // progress write can flip it back (the flicker loop).
            killTransfer(task.videoId, video.telegramFileId)
            DownloadNotifs.cancelSlots(context, task.videoId)
            repository.saveDownload(
                task.copy(state = DownloadState.COMPLETED, progress = 1f, localPath = video.localPath)
            )
        }
    }

    /**
     * v1.1.7: on-demand reconciliation hook — Storage Management calls this after
     * Clear Cache / Clear Player Cache deleted physical files, so the DB heals
     * immediately instead of only on the next app start (issue #15 pt.11: after a
     * cache clear the app "recognised" deleted videos as already downloaded).
     */
    fun reconcileNow() {
        scope.launch {
            val all = repository.getAllDownloadsOnce()
            verifyDownloadedFiles(all)
            reconcileStaleDownloads()
        }
    }

    /**
     * v1.1.6 (issue #13): safety net for the sequential queue. For each download row
     * still in QUEUED state, checks whether a live (pending or running) WorkManager job
     * exists for that video; if not, re-enqueues it. KEEP policy means a healthy,
     * already-waiting worker is never replaced or duplicated — this only rescues the
     * dead ones (the "next download never started" case).
     */
    private suspend fun pumpQueuedDownloads(tasks: List<DownloadTask>) {
        var rescued = 0
        for (task in tasks) {
            if (task.state != DownloadState.QUEUED) continue
            val video = repository.getVideoById(task.videoId) ?: continue
            if (video.telegramFileId.toLongOrNull() == null) continue
            try {
                val workInfos = workManager.getWorkInfosForUniqueWork(DownloadWorker.workName(task.videoId)).get()
                val live = workInfos.any { !it.state.isFinished && it.state != WorkInfo.State.CANCELLED }
                if (!live) {
                    Log.w(TAG, "pumpQueuedDownloads — rescuing dead QUEUED videoId=${task.videoId}")
                    enqueueDownloadWork(video)
                    rescued++
                }
            } catch (e: Exception) {
                Log.w(TAG, "pumpQueuedDownloads — check failed for ${task.videoId}: ${e.message}")
            }
        }
        if (rescued > 0) Log.d(TAG, "pumpQueuedDownloads re-enqueued $rescued stalled download(s)")
    }

    /**
     * v1.1.10 (DRY): the ONE enqueue helper. Previously the identical request-build
     * block was copy-pasted in startDownload / resumeDownload / pumpQueuedDownloads —
     * three places to forget a constraint change. Policy: KEEP for new queue entries
     * (a live worker is never duplicated), REPLACE for resume (any stale worker dies).
     */
    private fun enqueueDownloadWork(video: Video, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val destDir = customDownloadPath.value.takeIf { it.isNotBlank() }
        val inputData = DownloadWorker.buildInputData(
            videoId = video.id,
            telegramFileId = video.telegramFileId,
            title = video.title,
            destDir = destDir
        )
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(inputData)
            .setConstraints(buildConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(DownloadWorker.workName(video.id), policy, request)
    }

    /**
     * v1.1.10: DEBOUNCED periodic reconciliation — the downloads table changes ~2×/s
     * during an active transfer, so the (relatively expensive) worker-liveness check
     * runs at most every 10 s and only while a DOWNLOADING row exists.
     */
    private var lastReconcileAt = 0L
    private suspend fun reconcileStaleDownloadsIfNeeded(tasks: List<DownloadTask>) {
        if (tasks.none { it.state == DownloadState.DOWNLOADING }) return
        val now = System.currentTimeMillis()
        if (now - lastReconcileAt < 10_000L) return
        lastReconcileAt = now
        reconcileStaleDownloads()
    }

    /**
     * W8: rows marked DOWNLOADING/QUEUED with no matching live WorkManager job are
     * reset to PAUSED so the UI shows a resumable state instead of a phantom spinner.
     */
    private suspend fun reconcileStaleDownloads() {
        try {
            val active = repository.getAllDownloadsOnce()
            for (task in active) {
                val video = repository.getVideoById(task.videoId)
                // v1.1.5 HEAL: rows stuck at FAILED while the video IS downloaded
                // (leftovers from pre-v1.1.5 late-failures — the main screen showed
                // "Failed" on fully downloaded videos) are restored to COMPLETED.
                if (task.state == DownloadState.FAILED && video?.isDownloaded == true) {
                    Log.w(TAG, "reconcileStaleDownloads — healing FAILED→COMPLETED videoId=${task.videoId}")
                    repository.saveDownload(
                        task.copy(state = DownloadState.COMPLETED, progress = 1f, localPath = task.localPath ?: video?.localPath)
                    )
                    continue
                }
                // v1.1.6: QUEUED rows are left alone — the queue pump (init collector)
                // re-enqueues them so the NEXT download starts automatically
                // (issue #13). Only DOWNLOADING rows with no live worker reset to PAUSED.
                if (task.state != DownloadState.DOWNLOADING) continue
                val workInfos = workManager.getWorkInfosForUniqueWork(DownloadWorker.workName(task.videoId)).get()
                val running = workInfos.any { !it.state.isFinished && it.state != WorkInfo.State.CANCELLED }
                if (!running) {
                    Log.w(TAG, "reconcileStaleDownloads — resetting stale ${task.state} → PAUSED for videoId=${task.videoId}")
                    repository.saveDownload(task.copy(state = DownloadState.PAUSED))
                }
            }
            Log.d(TAG, "reconcileStaleDownloads done — checked ${active.size} download rows")
        } catch (e: Exception) {
            Log.e(TAG, "reconcileStaleDownloads failed", e)
        }
    }

    // Bug fix #12: Download location — always read customDownloadPath at enqueue time
    // so re-downloads after deletion use the current selected folder, not a stale path
    fun startDownload(video: Video) {
        val fileId = video.telegramFileId.toLongOrNull()
        if (fileId == null || fileId == 0L) {
            Log.e(TAG, "startDownload — no valid telegramFileId for videoId=${video.id}")
            return
        }
        Log.d(TAG, "startDownload videoId=${video.id} fileId=$fileId title='${video.title}'")
        scope.launch { startDownloadInner(video, fileId) }
    }

    /**
     * v1.1.14: the ONE suspend start path (DRY) — startDownload and retryDownload
     * previously each launched their OWN coroutine, so retry's row-delete could
     * land AFTER start's fresh-row save and wipe it, leaving the enqueued worker
     * headless (nothing to write progress into). Sequential in one coroutine now.
     */
    private suspend fun startDownloadInner(video: Video, fileId: Long) {
        // v1.1.11 ALREADY-DOWNLOADED GUARD: the passed `video` is a UI snapshot
        // (catalog/search card) that can be STALE — the DB row may already say
        // downloaded+file-exists. Re-downloading a finished video re-enqueued a
        // phantom "0%" transfer (the duplicate card in the user's recording) and
        // threw away the completed file's TDLib cache. The DB-fresh row decides.
        val fresh = runCatching { repository.getVideoById(video.id) }.getOrNull() ?: video
        if (fresh.isDownloaded && !fresh.localPath.isNullOrBlank() && fileExists(fresh.localPath)) {
            Log.w(TAG, "startDownload — videoId=${video.id} already downloaded (${fresh.localPath}) — no-op")
            // Any stale task row is healed by the collector's
            // healStaleTasksAgainstVideoRows (the DB write below re-triggers it).
            return
        }

        // Trash restore: if deleteFilesOnDelete=false and a matching file exists in trash,
        // restore it immediately instead of downloading again
        val restoredPath = if (!deleteFilesOnDelete.value) restoreFromTrash(video.title) else null
        if (restoredPath != null) {
            Log.d(TAG, "startDownload restored from trash videoId=${video.id} path=$restoredPath")
            repository.insertVideo(video)
            repository.saveDownload(
                DownloadTask(videoId = video.id, state = DownloadState.COMPLETED, progress = 1f, localPath = restoredPath)
            )
            repository.updateVideo(video.copy(isDownloaded = true, localPath = restoredPath, downloadProgress = 1f))
            return
        }

        repository.saveDownload(
            // v1.1.7 (issue #15 pt.2): queuedAt = selection order — the Library
            // download list sorts by this so rows KEEP their position and the
            // app "knows which file I selected first to download".
            DownloadTask(
                videoId = video.id,
                state = DownloadState.QUEUED,
                progress = 0f,
                queuedAt = System.currentTimeMillis()
            )
        )
        repository.insertVideo(video)

        // Bug fix #12: read current customDownloadPath at enqueue time — never cache old path
        // v1.1.10 (DRY): single enqueue helper, KEEP policy (no duplicate live worker).
        Log.d(TAG, "[DOWNLOAD_PATH] startDownload videoId=${video.id} destDir=${customDownloadPath.value.takeIf { it.isNotBlank() }}")
        enqueueDownloadWork(video, ExistingWorkPolicy.KEEP)
        Log.d(TAG, "startDownload enqueued WorkManager job for videoId=${video.id} (wifiOnly=${wifiOnly.value})")
    }

    /** P1: honours the Wi-Fi only setting — UNMETERED + battery-not-low when enabled. */
    private fun buildConstraints(): Constraints {
        val builder = Constraints.Builder()
        if (wifiOnly.value) {
            builder.setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
        } else {
            builder.setRequiredNetworkType(NetworkType.CONNECTED)
        }
        return builder.build()
    }

    // Pause — cancels the WorkManager worker and marks state as PAUSED in DB
    fun pauseDownload(videoId: String) {
        scope.launch {
            val task = repository.getDownload(videoId) ?: return@launch
            if (task.state != DownloadState.DOWNLOADING && task.state != DownloadState.QUEUED) return@launch
            Log.d(TAG, "pauseDownload videoId=$videoId")

            // Cancel the WorkManager worker and the TDLib transfer (DRY helper)
            val video = repository.getVideoById(videoId)
            killTransfer(videoId, video?.telegramFileId)

            // v1.1.14 (pause/completion race): the task row is RE-READ after the
            // cancel — between the guard above and this write the worker may have
            // finished (the v1.1.13 NonCancellable completion sequence). The old
            // code wrote the STALE snapshot, flipping a just-COMPLETED row back to
            // PAUSED: the notification then offered Resume on a finished video and
            // the next resume re-downloaded an already-present file from zero (the
            // "pause/resume restarts the whole download" report). A completed
            // download is never downgraded; its slots simply show the final state.
            val fresh = repository.getDownload(videoId)
            if (fresh == null || fresh.state == DownloadState.COMPLETED) {
                Log.w(TAG, "pauseDownload — task finished during pause videoId=$videoId — keeping COMPLETED")
                return@launch
            }
            repository.saveDownload(fresh.copy(state = DownloadState.PAUSED))

            // v1.1.12: the worker is cancelled, its foreground service dies with it and
            // the shade would keep a dead "Downloading…" card. Replace it IN PLACE with
            // the Paused card — same slot, working Resume + Stop buttons (the user
            // report: "pause and stop is not working in the same notification").
            DownloadNotifs.postPausedCard(
                context, videoId, video?.title ?: videoId,
                (fresh.progress * 100).toInt().coerceIn(0, 99)
            )
        }
    }

    // Resume — re-enqueues the WorkManager worker from current TDLib progress.
    // v1.1.14 ("downloading is not resuming"): accepts ANY non-terminal state.
    // The old PAUSED-only guard made Resume a dead button exactly when users
    // needed it — rows left DOWNLOADING/QUEUED with a dead worker (process death,
    // the healed phantom fight) failed the guard silently and nothing happened.
    // Any non-terminal row is now resumable: stale work is cancelled, the row is
    // promoted and a fresh worker REPLACE-enqueued.
    fun resumeDownload(video: Video) {
        scope.launch {
            val task = repository.getDownload(video.id) ?: return@launch
            if (task.state == DownloadState.COMPLETED) {
                Log.w(TAG, "resumeDownload — already COMPLETED videoId=${video.id} — no-op")
                return@launch
            }
            Log.d(TAG, "resumeDownload videoId=${video.id} fromState=${task.state}")

            // Kill any zombie worker for this video first (REPLACE would too, but
            // being explicit also covers workers stuck BEFORE the unique name).
            killTransfer(video.id, video.telegramFileId)

            // Update state to DOWNLOADING before re-enqueuing
            repository.saveDownload(task.copy(state = DownloadState.DOWNLOADING))

            // v1.1.12: clear the Paused card — the re-enqueued worker posts its own
            // foreground progress card on the same slot when the slot is acquired.
            DownloadNotifs.cancelSlots(context, video.id)
            // Bug fix #12: read current customDownloadPath at resume time — user may have changed folder
            // v1.1.10 (DRY): single enqueue helper; REPLACE cancels any stale worker first.
            Log.d(TAG, "[DOWNLOAD_PATH] resumeDownload videoId=${video.id} destDir=${customDownloadPath.value.takeIf { it.isNotBlank() }}")
            enqueueDownloadWork(video, ExistingWorkPolicy.REPLACE)
            Log.d(TAG, "resumeDownload re-enqueued WorkManager job for videoId=${video.id}")
        }
    }

    fun retryDownload(video: Video) {
        // v1.1.14: delete + restart SEQUENTIALLY in one coroutine (the old shape
        // raced its own delete against startDownload's fresh-row save — see
        // startDownloadInner).
        scope.launch {
            killTransfer(video.id, video.telegramFileId)
            repository.deleteDownload(video.id)
            val fileId = video.telegramFileId.toLongOrNull()
            if (fileId == null || fileId == 0L) {
                Log.e(TAG, "retryDownload — no valid telegramFileId for videoId=${video.id}")
            } else {
                startDownloadInner(video, fileId)
            }
        }
    }

    // v1.1.4: RESUME by videoId only — used by the notification action receiver
    // (request: "I want options like pause and resume option in the notification
    // too, also stop option too there") which only carries ids from the worker.
    fun resumeDownloadById(videoId: String) {
        scope.launch {
            val video = repository.getVideoById(videoId) ?: return@launch
            resumeDownload(video)
        }
    }

    // v1.1.4: STOP a download from the notification — cancels the worker and the
    // TDLib transfer, clears the task row and resets the video to not-downloaded.
    // Unlike deleteDownload there is no completed file to remove; partial TDLib
    // cache is dropped via CancelDownloadFile.
    // v1.1.8 (issue #17): a stop on an already-COMPLETED task is a NO-OP for the DB —
    // stopping E3-E5 can never reset E1/E2's (or any finished) downloads.
    fun stopDownload(videoId: String) {
        scope.launch {
            val task = repository.getDownload(videoId)
            val video = repository.getVideoById(videoId)
            Log.d(TAG, "stopDownload videoId=$videoId state=${task?.state}")

            if (task?.state == DownloadState.COMPLETED) {
                Log.w(TAG, "stopDownload — task already COMPLETED videoId=$videoId — no DB reset")
                return@launch
            }

            killTransfer(videoId, video?.telegramFileId)
            // v1.1.12: whatever card (progress / paused / completed) is showing leaves.
            DownloadNotifs.cancelSlots(context, videoId)

            repository.deleteDownload(videoId)
            video?.let {
                repository.updateVideo(it.copy(isDownloaded = false, localPath = null, downloadProgress = 0f))
            }
            Log.d(TAG, "stopDownload complete videoId=$videoId")
        }
    }

    // Trash folder path — files moved here when deleteFilesOnDelete=false
    private fun trashDir(): File {
        val base = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)
            ?: context.filesDir
        return File(base.parentFile ?: base, ".trash").also { it.mkdirs() }
    }

    // Delete download — removes or trashes physical file, clears DB entry, cancels active worker.
    // Behaviour controlled by deleteFilesOnDelete flag:
    //   true  → delete file immediately from storage
    //   false → move file to .trash folder; re-download checks trash first
    fun deleteDownload(videoId: String) {
        scope.launch {
            val task = repository.getDownload(videoId)
            val video = repository.getVideoById(videoId)
            Log.d(TAG, "deleteDownload videoId=$videoId localPath=${video?.localPath} taskPath=${task?.localPath} deleteImmediate=${deleteFilesOnDelete.value}")

            // Cancel WorkManager worker and the TDLib transfer (DRY helper)
            killTransfer(videoId, video?.telegramFileId)

            // Collect all physical file paths to handle
            val paths = buildSet {
                task?.localPath?.let { add(it) }
                video?.localPath?.let { add(it) }
            }

            if (deleteFilesOnDelete.value) {
                // Immediate delete — remove files from storage
                paths.forEach { path ->
                    val deleted = File(path).delete()
                    Log.d(TAG, "deleteDownload deleted $path: $deleted")
                }
            } else {
                // Trash mode — move files to .trash folder and record metadata
                val trash = trashDir()
                paths.forEach { path ->
                    val src = File(path)
                    if (src.exists()) {
                        val dest = File(trash, src.name)
                        val moved = src.renameTo(dest)
                        Log.d(TAG, "deleteDownload trashed $path → ${dest.absolutePath}: $moved")
                    }
                }
            }

            // Remove download record from DB
            repository.deleteDownload(videoId)

            // v1.1.2: also clear watch progress so the video disappears from
            // Continue Watching immediately ("download → watch → delete" previously
            // left a persistent phantom card). Watch history is kept intentionally.
            repository.deleteWatchProgress(videoId)

            // Update video row: mark as NOT DOWNLOADED, clear localPath
            // Video row is kept so history and metadata are preserved
            video?.let {
                repository.updateVideo(
                    it.copy(isDownloaded = false, localPath = null, downloadProgress = 0f)
                )
            }

            Log.d(TAG, "deleteDownload complete videoId=$videoId")
        }
    }

    // Check trash for a previously deleted file and restore it if found.
    // Called by startDownload before enqueuing a new WorkManager job.
    // Returns the restored local path if successful, null otherwise.
    // P1 fix: prefix matching used take(80) here while DownloadWorker writes take(60)
    // names — the prefix never matched, so trash restore was dead. Also restores into
    // customDownloadPath when set instead of always app-private Movies.
    fun restoreFromTrash(title: String): String? {
        val trash = trashDir()
        if (!trash.exists()) return null
        // Same sanitisation + truncation the worker uses when naming files
        val sanitised = title.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").take(60)
        val match = trash.listFiles()?.firstOrNull { it.name.startsWith(sanitised) } ?: return null
        val destDir = customDownloadPath.value
            ?.takeIf { it.isNotBlank() && !it.startsWith("content://") }
            ?.let(::File)
        val dest = if (destDir != null) {
            destDir.mkdirs()
            File(destDir, match.name)
        } else {
            File(
                context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: context.filesDir,
                match.name
            )
        }
        return if (match.renameTo(dest)) {
            Log.d(TAG, "restoreFromTrash restored ${match.name} → ${dest.absolutePath}")
            dest.absolutePath
        } else null
    }

    /**
     * v1.1.7 (issue #15 pt.27): true while a transfer could still react to a
     * notification button. The state-aware DownloadActionReceiver consults this so
     * pause/stop on a notification that outlived its worker (ghost card after
     * completion) just dismisses instead of acting on a dead transfer.
     */
    fun isDownloadActive(videoId: String): Boolean {
        val state = _downloadTasks.value[videoId]?.state ?: return false
        return state == DownloadState.DOWNLOADING || state == DownloadState.QUEUED || state == DownloadState.PAUSED
    }

    // Observe WorkManager state for a specific video — used by UI to show live progress
    fun getWorkInfoFlow(videoId: String) =
        workManager.getWorkInfosForUniqueWorkLiveData(DownloadWorker.workName(videoId))

    // Cancel TDLib streaming cache for a video — called when clearing temporary cache
    // Does NOT affect permanently downloaded files
    fun clearStreamingCache(fileId: Long) {
        scope.launch {
            telegramClientService.send(TdApi.DeleteFile(fileId.toInt())) { result ->
                Log.d(TAG, "clearStreamingCache fileId=$fileId result=$result")
            }
        }
    }
}
