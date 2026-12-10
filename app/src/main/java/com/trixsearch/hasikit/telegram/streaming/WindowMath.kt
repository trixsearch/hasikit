package com.trixsearch.hasikit.telegram.streaming

import org.drinkless.tdlib.TdApi

/**
 * Pure window arithmetic for TDLib offset-download streaming — no Android imports,
 * fully unit-testable (see WindowMathTest).
 *
 * TDLib semantics (verified against the vendored TdApi):
 *  - LocalFile.downloadOffset     — the offset the *current* download started at.
 *  - LocalFile.downloadedPrefixSize — size of the ready-to-read prefix starting at downloadOffset.
 *  - LocalFile.isDownloadingCompleted — whole file readable.
 *  - DownloadFile(offset, limit) — a new request with different offset/limit cancels the
 *    previous partial download, so re-requesting at a seek position is the O(1) seek path.
 */
object WindowMath {

    /** Playback window requested from TDLib per DownloadFile call. */
    const val WINDOW_BYTES: Long = 8L * 1024 * 1024 // 8 MB

    /**
     * Re-request the next window when the read head gets this close to the end of the
     * currently downloaded prefix, so playback never stalls against the window edge.
     */
    const val READ_AHEAD_BYTES: Long = 1L * 1024 * 1024 // 1 MB

    /** A download request: [offset, offset + limit) of the file. */
    data class Request(val offset: Long, val limit: Long)

    /**
     * The window to request so that reading at [position] is covered with read-ahead.
     * Always requests [position, position + windowBytes).
     *
     * v1.1.7 (issue #15 pt.28): tail clamping — Matroska/MKV keeps its Cues seek
     * index near the END of the file, and the extractor jumps there on the first
     * seek (which includes restoring watch position). A window anchored at a
     * near-end position must still cover the LAST bytes of the file, so when
     * [position] sits inside the final window the request is re-anchored to
     * [fileSize - window] and the tail (Cues + EOF) becomes readable. Without
     * this, tail reads starved and ExoPlayer failed with error code 2000
     * (IO_UNSPECIFIED from the byte-wait timeouts) on every MKV seek.
     */
    @JvmStatic
    fun requestFor(
        position: Long,
        windowBytes: Long = WINDOW_BYTES,
        fileSize: Long = -1L
    ): Request {
        val offset = position.coerceAtLeast(0L)
        val clamped = if (fileSize > 0 && offset + windowBytes > fileSize) {
            (fileSize - windowBytes).coerceAtLeast(0L)
        } else offset
        return Request(offset = clamped, limit = windowBytes)
    }

    /**
     * Bytes servable right now for a read starting at [position] wanting [wanted] bytes.
     * Completed files serve everything; partial files serve only the intersection of
     * [downloadOffset, downloadOffset + downloadedPrefixSize) with the read range.
     */
    @JvmStatic
    fun servableBytes(
        position: Long,
        wanted: Long,
        local: LocalFileState
    ): Long {
        if (wanted <= 0) return 0
        if (local.completed) return wanted
        val availableFrom = local.downloadOffset
        val availableTo = local.downloadOffset + local.downloadedPrefixSize
        if (position < availableFrom || position >= availableTo) return 0
        return minOf(wanted, availableTo - position)
    }

    /**
     * True when the read head is outside the downloaded prefix or close enough to its
     * end that a fresh window should be requested now (rather than on the next read).
     */
    @JvmStatic
    fun needsNewWindow(
        position: Long,
        local: LocalFileState,
        windowBytes: Long = WINDOW_BYTES
    ): Boolean {
        if (local.completed) return false
        val availableFrom = local.downloadOffset
        val availableTo = local.downloadOffset + local.downloadedPrefixSize
        if (position < availableFrom || position >= availableTo) return true
        return (availableTo - position) <= READ_AHEAD_BYTES
    }

    /**
     * Bytes remaining in the file from [position]; null when the total size is unknown
     * (Media3 C.LENGTH_UNSET semantics).
     */
    @JvmStatic
    fun bytesRemaining(position: Long, fileSize: Long): Long? =
        if (fileSize <= 0) null else (fileSize - position).coerceAtLeast(0L)

    /** Value extracted from a TdApi.File's LocalFile without Android deps leaking into tests. */
    data class LocalFileState(
        val downloadOffset: Long,
        val downloadedPrefixSize: Long,
        val completed: Boolean,
        val path: String
    ) {
        companion object {
            fun fromTdApi(local: TdApi.LocalFile) = LocalFileState(
                downloadOffset = local.downloadOffset,
                downloadedPrefixSize = local.downloadedPrefixSize,
                completed = local.isDownloadingCompleted,
                path = local.path
            )
        }
    }
}
