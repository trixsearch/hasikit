package com.trixsearch.hasikit.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntent
import com.trixsearch.hasikit.util.AppLanguage
import com.trixsearch.hasikit.util.tStatic

/**
 * v1.1.12 (DRY): the ONE download-notification toolkit.
 *
 * Before this, the notification lifecycle was split across DownloadWorker
 * (foreground progress + completed card), DownloadActionReceiver (slot cancels)
 * and nothing at all for PAUSE — the exact user report:
 *   - a finished download left a SECOND "downloading 98-99%" card stuck in the
 *     shade forever (the foreground slot was never cancelled after completion),
 *   - Pause in the notification killed the worker and left a dead card whose
 *     buttons did nothing (no Resume entry point).
 *
 * Every card now posts on the SAME per-video slot so the shade always shows
 * ONE card per video whose state flips Downloading → Paused → Downloaded:
 *   [postProgressCard]   — ongoing, Pause + Stop actions (posted via ForegroundInfo)
 *   [postPausedCard]     — replaces the foreground card when the worker is
 *                          cancelled, carries Resume + Stop (NOT ongoing — it must
 *                          outlive the foreground service teardown)
 *   [postCompletedCard]  — the final "Downloaded" state
 *   [cancelSlots]        — clears everything for a video
 */
internal object DownloadNotifs {

    const val CHANNEL_ID = "hasikit_downloads"

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Channel creation — safe to call repeatedly. */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        tStatic(language(context), "notif_channel_downloads"),
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
    }

    /** The saved app language (same prefs the language screen writes). */
    fun language(context: Context): AppLanguage {
        val code = context.getSharedPreferences("hasikit_lang_prefs", Context.MODE_PRIVATE)
            .getString("app_language_code", AppLanguage.HINDI.code) ?: AppLanguage.HINDI.code
        return AppLanguage.fromCode(code)
    }

    // ── Actions ──────────────────────────────────────────────────────────────

    private fun action(
        context: Context,
        titleKey: String,
        intent: android.content.Intent
    ): NotificationCompat.Action {
        val pi = PendingIntent.getBroadcast(
            context, intent.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action(0, tStatic(language(context), titleKey), pi)
    }

    /**
     * The PAUSED card (v1.1.12): posted on the worker's foreground slot when the
     * user taps Pause — the transfer stops but the card STAYS with working
     * Resume + Stop buttons. Not ongoing on purpose: the WorkManager foreground
     * service is being torn down with the cancelled worker and would otherwise
     * swallow/re-post its own card over this one.
     */
    fun postPausedCard(context: Context, videoId: String, title: String, progressPct: Int) {
        ensureChannel(context)
        val lang = language(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val resume = DownloadActionReceiver.resumeIntent(context, videoId)
        val stop = DownloadActionReceiver.stopIntent(context, videoId)
        val card = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.trixsearch.hasikit.R.drawable.hasikitsmico)
            .setContentTitle(tStatic(lang, "notif_paused").replace("%1", title))
            .setProgress(100, progressPct, false)
            .setOngoing(false)          // survives the FGS teardown
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(action(context, "notif_resume", resume))
            .addAction(action(context, "notif_stop", stop))
            .build()
        runCatching { nm.notify(downloadNotificationId(videoId), card) }
    }

    /**
     * The COMPLETED card (v1.1.12 moved here from DownloadWorker): final state on
     * its own slot, AND the stuck foreground "Downloading…" slot is cancelled right
     * after — the "downloaded but the shade still says downloading" bug.
     */
    fun postCompletedCard(context: Context, videoId: String, title: String) {
        ensureChannel(context)
        val lang = language(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val card = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.trixsearch.hasikit.R.drawable.hasikitsmico)
            .setContentTitle(tStatic(lang, "notif_download_complete"))
            .setContentText(tStatic(lang, "notif_downloaded").replace("%1", title))
            .setAutoCancel(true)
            .setSilent(true)
            .setOngoing(false)
            .build()
        // Post the completed card; then clear the progress slot (a beat later so
        // the WorkManager FGS teardown cannot re-post the last progress card
        // after our cancel — the v1.1.7 race, now won deterministically).
        mainHandler.postDelayed({
            runCatching { nm.notify(downloadCompletedNotificationId(videoId), card) }
            runCatching { nm.cancel(downloadNotificationId(videoId)) }
        }, 400L)
    }

    /** Cancel BOTH slots for a video — whatever is on screen leaves. */
    fun cancelSlots(context: Context, videoId: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.cancel(downloadNotificationId(videoId)) }
        runCatching { nm.cancel(downloadCompletedNotificationId(videoId)) }
    }
}
