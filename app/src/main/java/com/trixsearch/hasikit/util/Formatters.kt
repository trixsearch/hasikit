package com.trixsearch.hasikit.util

/**
 * Shared formatting helpers — P2 fix: formatTime/formatBytes were duplicated across
 * PlayerScreen/HomeScreen/LibraryScreen. Pure Kotlin, unit-tested (FormattersTest).
 */
object Formatters {

    /** 85_000 ms → "1:25"; 3_600_000 ms → "1:00:00" */
    fun formatTime(ms: Long): String {
        if (ms <= 0) return "00:00"
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%02d:%02d".format(minutes, seconds)
    }

    /** "X min left" style label for Continue Watching cards */
    fun formatTimeRemaining(positionMs: Long, durationMs: Long): String {
        if (durationMs <= 0 || positionMs < 0) return ""
        val remaining = durationMs - positionMs
        if (remaining <= 0) return ""
        val minutes = remaining / 60_000
        return if (minutes >= 1) "$minutes min left" else "${remaining / 1000}s left"
    }

    /** 1_500_000 → "1.4 MB" */
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "0 B"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024) return "%.1f MB".format(mb)
        val gb = mb / 1024.0
        return "%.1f GB".format(gb)
    }
}
