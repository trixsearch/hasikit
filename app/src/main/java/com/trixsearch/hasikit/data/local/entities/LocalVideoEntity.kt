package com.trixsearch.hasikit.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * v1.1.7 (issue #15 pt.26): LOCAL device videos imported into Hasikit.
 *
 * The old Home "folder" icon opened a one-off system picker that played a single
 * video and forgot it. Per the request ("give the option in the library to select
 * and import the videos in the app, it will just import there reference location to
 * import it like vlc, it should also have option to select folders to import vidoes
 * or select full phone to import all videos of the phone") the Library now has a
 * LOCAL tab that imports REFERENCES (content:// or file:// URIs) — no copying,
 * exactly the VLC import model — from:
 *   - a multi-file SAF picker,
 *   - a SAF folder tree (walked for video files),
 *   - the whole device (MediaStore query, permission-gated).
 *
 * Playback reuses the v1.1.6 external_ player route, so any resolver-visible
 * video (MKV, AVI, TS…) plays through the same ExoPlayer pipeline.
 */
@Entity(
    tableName = "local_videos",
    // UNIQUE on uri → re-importing the same file/folder is a no-op (IGNORE conflict)
    indices = [Index(value = ["uri"], unique = true)]
)
data class LocalVideoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** content:// or file:// URI of the video on device. */
    val uri: String,
    val title: String,
    val size: Long = 0L,
    val durationMs: Long = 0L,
    /** Human label of the source: picked folder name, "Device" for MediaStore imports. */
    val folderName: String = "",
    val addedAt: Long = System.currentTimeMillis()
)
