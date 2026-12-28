package com.trixsearch.hasikit.telegram.domain.model

data class TelegramMedia(
    val messageId: Long,
    val fileId: Long,
    val channelId: Long,
    val fileName: String,
    val title: String,
    val caption: String,
    val duration: Int,       // seconds
    val size: Long,          // bytes
    val thumbnailFileId: Long?,
    val mimeType: String,
    val uploadDate: Int,     // unix timestamp
    // Streamability logic — MessageVideo = true (can stream), MessageDocument = false (download required)
    val isStreamable: Boolean = true,
    // v1.1.2: the info text message ABOVE the file in the channel (eagerly attached by
    // getChannelMedia when the preceding message is a text post)
    val infoText: String? = null,
    // v1.1.2: first URL entity of that info message (IMDb link etc.)
    val infoUrl: String? = null,
    // v1.1.17 SRT: true for .srt subtitle documents — they are NOT playable videos;
    // the feed uses them as companion subtitles for matching files (SubtitleMatcher).
    val isSubtitle: Boolean = false
)
