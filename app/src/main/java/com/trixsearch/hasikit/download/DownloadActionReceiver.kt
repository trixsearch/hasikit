package com.trixsearch.hasikit.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

private const val TAG = "DownloadActionReceiver"

/**
 * v1.1.4: notification action receiver (request: "I want options like pause and
 * resume option in the notification too, also stop option too there").
 *
 * The download notification's Pause / Resume / Stop buttons land here; the
 * intent carries the videoId that uniquely identifies the transfer. All three
 * delegate to HasikitDownloadManager, which owns the WorkManager job, the
 * TDLib transfer and the Room task row.
 *
 * v1.1.12: the three actions now manage the notification lifecycle through
 * DownloadNotifs — Pause REPLACES the foreground card with the Paused card
 * (working Resume + Stop), Resume clears the cards for the restarted worker's
 * own foreground card, Stop clears everything. Only a card with NO live task
 * behind it (a ghost) is simply dismissed.
 */
@AndroidEntryPoint
class DownloadActionReceiver : BroadcastReceiver() {

    @Inject lateinit var downloadManager: HasikitDownloadManager

    override fun onReceive(context: Context, intent: Intent) {
        val videoId = intent.getStringExtra(KEY_VIDEO_ID) ?: return
        val active = downloadManager.isDownloadActive(videoId)
        when (intent.action) {
            ACTION_PAUSE -> {
                if (active) {
                    Log.d(TAG, "notification PAUSE videoId=$videoId")
                    // The manager cancels the worker and posts the PAUSED card on the
                    // SAME slot — do NOT cancel here (that would kill the fresh card).
                    downloadManager.pauseDownload(videoId)
                } else {
                    // Ghost card (worker already gone) — just dismiss it.
                    Log.d(TAG, "notification PAUSE ignored — no active task videoId=$videoId")
                    DownloadNotifs.cancelSlots(context, videoId)
                }
            }
            ACTION_RESUME -> {
                if (active) {
                    Log.d(TAG, "notification RESUME videoId=$videoId")
                    // Manager clears the Paused card; the re-enqueued worker posts its
                    // own foreground progress card on the same slot.
                    downloadManager.resumeDownloadById(videoId)
                } else {
                    Log.d(TAG, "notification RESUME ignored — no active task videoId=$videoId")
                    DownloadNotifs.cancelSlots(context, videoId)
                }
            }
            ACTION_STOP -> {
                if (active) {
                    Log.d(TAG, "notification STOP videoId=$videoId")
                    downloadManager.stopDownload(videoId) // clears both slots itself
                } else {
                    Log.d(TAG, "notification STOP ignored — no active task videoId=$videoId")
                    DownloadNotifs.cancelSlots(context, videoId)
                }
            }
            else -> Log.w(TAG, "unknown action ${intent.action}")
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.trixsearch.hasikit.download.PAUSE"
        const val ACTION_RESUME = "com.trixsearch.hasikit.download.RESUME"
        const val ACTION_STOP = "com.trixsearch.hasikit.download.STOP"

        fun pauseIntent(context: Context, videoId: String): Intent =
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = ACTION_PAUSE
                setPackage(context.packageName)
                putExtra(KEY_VIDEO_ID, videoId)
            }

        fun resumeIntent(context: Context, videoId: String): Intent =
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = ACTION_RESUME
                setPackage(context.packageName)
                putExtra(KEY_VIDEO_ID, videoId)
            }

        fun stopIntent(context: Context, videoId: String): Intent =
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = ACTION_STOP
                setPackage(context.packageName)
                putExtra(KEY_VIDEO_ID, videoId)
            }
    }
}
