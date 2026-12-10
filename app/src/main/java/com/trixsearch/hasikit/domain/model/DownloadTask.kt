package com.trixsearch.hasikit.domain.model

enum class DownloadState {
    QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED
}

data class DownloadTask(
    val videoId: String,
    val state: DownloadState,
    val progress: Float,
    val localPath: String? = null,
    val errorCode: Int? = null,
    val downloadId: Long? = null,
    // v1.1.7 (issue #15 pt.2): enqueue timestamp — selection order. The Library
    // "Downloading" list sorts by it so rows KEEP their place while progressing
    // instead of reshuffling on every progress write (Map<String,…> lost order).
    val queuedAt: Long = 0L
)
