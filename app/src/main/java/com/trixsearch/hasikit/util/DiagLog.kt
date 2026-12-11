package com.trixsearch.hasikit.util

import android.util.Log

/**
 * v1.1.8 (issue #17): in-app diagnostic ring buffer for the PLAYBACK pipeline.
 *
 * Request: "Still videos are not working and player error overlay is going on …
 * I want more things like which code affect that functionality or what actually
 * break it, so it will help in the debug". The player pipeline (HasikitPlayer →
 * PlayerViewModel.resolvePlayUrl → TdlibStreamDataSource) feeds its key events
 * here; the debug report written to the maintainer text file embeds the tail of
 * this buffer so the maintainer sees the ACTUAL sequence that led to the error.
 *
 * Plain android.util.Log calls remain for logcat; DiagLog keeps the last
 * [CAPACITY] lines in memory for the report (no logcat permission needed).
 */
object DiagLog {

    private const val CAPACITY = 200
    private val buffer = ArrayDeque<String>(CAPACITY)

    /** Append a diagnostic line with its wall-clock timestamp. */
    @Synchronized
    fun log(tag: String, message: String) {
        Log.d(tag, message)
        if (buffer.size >= CAPACITY) buffer.removeFirst()
        val stamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
            .format(java.util.Date())
        buffer.addLast("$stamp $tag: $message")
        // v1.1.9: every diagnostic ALSO lands in the persistent rotating log file,
        // so a crash report shows the full session context — one pipeline, one call
        // site (DRY: callers keep calling DiagLog.log as before).
        ContinuousLogger.log(tag, message)
    }

    /** The last [maxLines] diagnostic lines (oldest first). Empty when nothing was captured. */
    @Synchronized
    fun tail(maxLines: Int = 80): List<String> =
        if (buffer.isEmpty()) emptyList()
        else buffer.toList().takeLast(maxLines.coerceAtLeast(1))
}

/**
 * v1.1.8 (issue #17): the code map for the debug report — the actual source of the
 * functions that drive playback, embedded in the text file so the maintainer can
 * see "which code affects that functionality" without the repo open. Kept small and
 * focused: exactly the playback chain that can fail.
 */
object PlaybackCodeMap {

    private val HASIKIT_PLAYER = """
        // player/HasikitPlayer.kt — error surface + pipeline entry
        fun playVideo(url, startPosition, videoId, title, thumbnailPath) {
            _error.value = null
            val mediaItem = MediaItem.Builder().setUri(url).setMediaMetadata(metadata).build()
            exoPlayer?.apply { setMediaItem(mediaItem); seekTo(startPosition); prepare(); play() }
        }
        // onPlayerError → PlaybackError(message, httpStatusCode, userMessage)
        override fun onPlayerError(e: PlaybackException) {
            val httpCode = extractHttpCode(e)
            _error.value = PlaybackError(e.message ?: "Playback failed", httpCode, buildUserMessage(e, httpCode))
        }
        // Data sources: DefaultHttpDataSource for http(s)://, file:// handled locally,
        // tdlib-stream:// delegated to TdlibStreamDataSource through
        // DefaultDataSource.Factory(context, tdlibStreamFactory).
    """.trimIndent()

    private val PLAYER_VIEW_MODEL = """
        // ui/screens/player/PlayerViewModel.kt — stream URI resolution
        suspend fun resolvePlayUrl(telegramFileId: String, fileName: String): String? {
            val fileId = telegramFileId.toLongOrNull()?.toInt() ?: return null
            // asks TDLib GetFile; if already complete → file://<path>;
            // otherwise starts a windowed DownloadFile(ACTIVE_DOWNLOAD) and returns
            // "tdlib-stream://<fileId>/<size>/<fileName>" so the DataSource can read
            // the file WHILE TDLib downloads it (seekable streaming).
        }
    """.trimIndent()

    private val TDLIB_STREAM_DATA_SOURCE = """
        // telegram/streaming/TdlibStreamDataSource.kt — Media3 DataSource over TDLib
        // open(dataSpec):   parses "tdlib-stream://<fileId>/<size>/<name>", requests the
        //                    window [position, position+WINDOW), waits for the bytes,
        //                    opens a FileInputStream on the TDLib cache path.
        // read(buffer):     reads from the cached file; when the head of the window is
        //                    reached it re-requests the next window (offset moves);
        //                    "TDLib path changed → reopening" follows cache eviction.
        // close():          CancelDownloadFile(onlyIfActive=true) unless fully complete.
        // Known failure modes: FLOOD_WAIT, window timeout (5s), cache file replaced
        // mid-read, HTTP proxy/auth errors inside DefaultHttpDataSource.
    """.trimIndent()

    private val DOWNLOAD_WORKER = """
        // download/DownloadWorker.kt + HasikitDownloadManager.kt — download side
        // v1.1.8 (issue #17) fix: copyToDestination NEVER records the volatile TDLib
        // cache path as localPath; verifyDownloadedFiles() heals rows whose file went
        // missing (incl. any legacy row that points into filesDir/tdlib).
    """.trimIndent()

    /** The full code map, ready to embed in the report. */
    fun reportSection(): String = buildString {
        appendLine("─── Relevant code (playback pipeline) ───")
        appendLine(HASIKIT_PLAYER)
        appendLine()
        appendLine(PLAYER_VIEW_MODEL)
        appendLine()
        appendLine(TDLIB_STREAM_DATA_SOURCE)
        appendLine()
        appendLine(DOWNLOAD_WORKER)
    }
}
