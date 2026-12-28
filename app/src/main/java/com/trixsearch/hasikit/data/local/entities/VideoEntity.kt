package com.trixsearch.hasikit.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.trixsearch.hasikit.domain.model.Video

// Version 3 migration: added sourceLabel, isStreamable, uploadDate columns
// These enable SQL-level sorting/filtering in VideoDao without loading all rows into memory
@Entity(tableName = "videos")
data class VideoEntity(
    @PrimaryKey val id: String,
    val title: String,
    val thumbnail: String?,
    val videoUrl: String,
    val telegramFileId: String,
    val duration: Long,
    val size: Long,
    val localPath: String?,
    val isDownloaded: Boolean,
    val downloadProgress: Float,
    // Added v3: source channel display name — enables SQL ORDER BY sourceLabel
    val sourceLabel: String = "",
    // Added v3: streamability flag — MessageVideo=true, MessageDocument=false
    val isStreamable: Boolean = true,
    // Added v3: Telegram message upload date (Unix seconds) — enables SQL ORDER BY uploadDate
    val uploadDate: Int = 0,
    // Added v4: raw Telegram file name — indexed into FTS4 for local search (W5 fix)
    val fileName: String = "",
    // Added v4: Telegram message caption — indexed into FTS4 for local search (W5 fix)
    val caption: String = "",
    // Added v5: channel info message above the file (director/IMDb link etc) — shown
    // when the user opens "View Info" on a card. Nullable: most rows have none.
    val infoText: String? = null,
    val infoUrl: String? = null,
    // Added v7 (v1.1.17 SRT): the matched companion subtitle document from the channel
    // (TDLib file id + its file name) and, once the companion download finished, the
    // local path of the .srt that landed beside the video file.
    val subtitleFileId: String = "",
    val subtitleFileName: String = "",
    val subtitlePath: String? = null
)

fun VideoEntity.toDomain() = Video(
    id = id,
    title = title,
    thumbnail = thumbnail,
    videoUrl = videoUrl,
    telegramFileId = telegramFileId,
    duration = duration,
    size = size,
    localPath = localPath,
    isDownloaded = isDownloaded,
    downloadProgress = downloadProgress,
    sourceLabel = sourceLabel,
    isStreamable = isStreamable,
    fileName = fileName,
    caption = caption,
    infoText = infoText,
    infoUrl = infoUrl,
    subtitleFileId = subtitleFileId,
    subtitleFileName = subtitleFileName,
    subtitlePath = subtitlePath
)

fun Video.toEntity() = VideoEntity(
    id = id,
    title = title,
    thumbnail = thumbnail,
    videoUrl = videoUrl,
    telegramFileId = telegramFileId,
    duration = duration,
    size = size,
    localPath = localPath,
    isDownloaded = isDownloaded,
    downloadProgress = downloadProgress,
    sourceLabel = sourceLabel,
    isStreamable = isStreamable,
    uploadDate = uploadDate,
    fileName = fileName,
    caption = caption,
    infoText = infoText,
    infoUrl = infoUrl,
    subtitleFileId = subtitleFileId,
    subtitleFileName = subtitleFileName,
    subtitlePath = subtitlePath
)
