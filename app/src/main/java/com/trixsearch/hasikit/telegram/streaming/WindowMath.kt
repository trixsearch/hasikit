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
     */
    @JvmStatic
    fun requestFor(position: Long, windowBytes: Long = WINDOW_BYTES): Request =
        Request(offset = position.coerceAtLeast(0L), limit = windowBytes)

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
