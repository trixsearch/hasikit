package com.trixsearch.hasikit.util

import android.os.Build
import android.util.Log
import com.trixsearch.hasikit.BuildConfig

private const val TAG = "FeedbackReporter"

/**
 * v1.1.7 (issue #15 pt.9): crash/playback-error feedback with a full debug report.
 *
 * Request: "There are too many crashes or sometimes the app doesn't work, the
 * player doesn't work and player just give retry option, each of these time give
 * a send feedback option, with whole debug report in text, so the developer can
 * check it later, this report is sent through the chat screen of chat with
 * maintainer."
 *
 * The player's ErrorOverlay composes the report via [build] and hands it to
 * [PendingFeedback]; navigating to the MaintainerChat screen picks it up and
 * pre-fills the input box, so the user reviews it and hits send — the message
 * goes to @hasikit_m_bot as a normal chat message.
 */
object PendingFeedback {
    @Volatile var report: String? = null

    /** Stash a report and return whether it was accepted. */
    fun offer(text: String): Boolean {
        if (text.isBlank()) return false
        report = text
        return true
    }

    /** Take (and clear) the pending report — called once by the chat screen. */
    fun consume(): String? {
        val r = report
        report = null
        return r
    }
}

/**
 * The debug report body — everything a developer needs, in plain text:
 * app version, device, Android release, error specifics and the video context.
 */
fun buildPlayerFeedbackReport(
    stage: String,
    videoId: String,
    title: String,
    fileName: String,
    playUrl: String,
    errorMessage: String,
    httpStatusCode: Int?,
    errorCode: Int?
): String {
    val redactedUrl = playUrl.take(48) // long file paths stay readable but compact
    val report = buildString {
        appendLine("┌─ Hasikit Debug Report ───────────────────")
        appendLine("App version : ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Device      : ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android     : ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Stage       : $stage")
        appendLine("Video id    : $videoId")
        appendLine("Title       : $title")
        appendLine("File        : ${fileName.ifBlank { "—" }}")
        appendLine("Play URL    : $redactedUrl")
        appendLine("Error code  : ${errorCode ?: "—"}")
        appendLine("HTTP status : ${httpStatusCode ?: "—"}")
        appendLine("Error       : $errorMessage")
        appendLine("Reported at : ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
        appendLine("└───────────────────────────────────────────")
        appendLine()
        appendLine("(Describe what happened here before sending)")
    }
    Log.d(TAG, "feedback report built for videoId=$videoId stage=$stage errorCode=$errorCode")
    return report
}
