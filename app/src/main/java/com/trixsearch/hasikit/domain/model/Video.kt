package com.trixsearch.hasikit.domain.model

data class Video(
    val id: String,
    val title: String,
    val thumbnail: String?,
    val videoUrl: String,
    val telegramFileId: String = "",
    val duration: Long,
    val size: Long,
    val localPath: String? = null,
    val isDownloaded: Boolean = false,
    val downloadProgress: Float = 0f,
    val sourceLabel: String = "",
    // true if Telegram file can be streamed directly (MessageVideo); false = download required (MessageDocument)
    val isStreamable: Boolean = true,
    // Raw Telegram file name (e.g. "Pushpa.2021.1080p.mkv") — indexed into FTS for local search
    val fileName: String = "",
    // Telegram message caption — indexed into FTS for local search
    val caption: String = "",
    // Telegram message link for sharing — format: https://t.me/c/{channelId}/{messageId}
    val telegramLink: String? = null,
    // Telegram message upload date (Unix seconds) — powers true "Recently Added" (P1)
    val uploadDate: Int = 0,
    // v1.1.2: text of the channel info message ABOVE the file (movie description,
    // director, IMDb link …). Shown via "View Info" on the video card.
    val infoText: String? = null,
    // v1.1.2: first URL found in that info message (usually the IMDb link)
    val infoUrl: String? = null,
    // v1.1.17 SRT: the companion subtitle document found next to this video in the
    // channel — either an EXACT base-name match ("Pushpa2020 hin 1080p.srt" for
    // "Pushpa2020 hin 1080p.mkv") or a duration twin (another variant of the same
    // movie with the same length, e.g. the 720p tamil-tel file). Empty = none.
    val subtitleFileId: String = "",
    val subtitleFileName: String = "",
    // v1.1.17 SRT: where the downloaded .srt landed beside the video file (set by
    // DownloadWorker once the companion download finishes). The player attaches
    // it automatically so it shows in the subtitle picker.
    val subtitlePath: String? = null,
    // v1.1.18 (uploader's sticker/mark format): the SEASON announced by the marker
    // line above this file in the channel ("SEASON 1" text/sticker). Used by
    // MediaGrouping only when the file name itself carries no season token.
    val seasonHint: Int? = null
)
