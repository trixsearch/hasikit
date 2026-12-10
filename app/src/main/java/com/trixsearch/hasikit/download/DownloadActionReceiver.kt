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
 */
@AndroidEntryPoint
class DownloadActionReceiver : BroadcastReceiver() {

    @Inject lateinit var downloadManager: HasikitDownloadManager

    override fun onReceive(context: Context, intent: Intent) {
        val videoId = intent.getStringExtra(KEY_VIDEO_ID) ?: return
        when (intent.action) {
            ACTION_PAUSE -> {
                Log.d(TAG, "notification PAUSE videoId=$videoId")
                downloadManager.pauseDownload(videoId)
            }
            ACTION_RESUME -> {
                Log.d(TAG, "notification RESUME videoId=$videoId")
                downloadManager.resumeDownloadById(videoId)
            }
            ACTION_STOP -> {
                Log.d(TAG, "notification STOP videoId=$videoId")
                downloadManager.stopDownload(videoId)
            }
            else -> Log.w(TAG, "unknown action ${intent.action}")
        }
        // v1.1.6: cancel ONLY this video's notification slot. The old code cancelled
        // the single SHARED progress id (1001), which — while another video's worker
        // still ran as a foreground service — tore down that service and killed the
        // queued worker with it (issue #13: "it doesn't start the next one").
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        runCatching { nm.cancel(com.trixsearch.hasikit.download.downloadNotificationId(videoId)) }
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
