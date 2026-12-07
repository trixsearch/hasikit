package com.trixsearch.hasikit.data.local.entities

import androidx.room.Entity
import androidx.room.Fts4

/**
 * W5 fix: FTS4 full-text index over the videos table (Room external-content FTS —
 * Room generates sync triggers so the index tracks videos automatically).
 *
 * Indexed text: title, raw fileName, caption, sourceLabel. LIKE scans every row at
 * query time; FTS answers in microseconds even on 100k+ rows, which turns search
 * Stage-1 from "almost always empty" into instant local results.
 */
@Fts4(contentEntity = VideoEntity::class)
@Entity(tableName = "videos_fts")
data class VideoFtsEntity(
    val title: String,
    val fileName: String,
    val caption: String,
    val sourceLabel: String
)
