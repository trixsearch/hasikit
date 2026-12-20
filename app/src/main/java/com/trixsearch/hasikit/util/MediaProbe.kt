package com.trixsearch.hasikit.util

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * v1.1.15: the ONE media probe (DRY) — extracts a file's REAL duration in
 * milliseconds via MediaMetadataRetriever.
 *
 * Why: Telegram DOCUMENT messages (mkv & friends) carry no duration in TDLib,
 * so every document indexed with duration = 0 — which silently broke the
 * Library "Duration" sort (all rows tied at 0) and hid the duration in the
 * long-press info sheet. The real duration is probed from disk ONCE (at
 * download completion, plus a one-shot backfill for files downloaded by older
 * versions) and written back into the Room row.
 *
 * Handles plain paths, file:// paths and content:// (SAF) URIs; 0 on failure.
 */
object MediaProbe {

    fun durationMs(context: Context, pathOrUri: String): Long = runCatching {
        durationOf(context, pathOrUri)
    }.getOrDefault(0L)

    private fun durationOf(context: Context, pathOrUri: String): Long {
        val retriever = MediaMetadataRetriever()
        try {
            when {
                pathOrUri.startsWith("content://") ->
                    retriever.setDataSource(context, Uri.parse(pathOrUri))
                pathOrUri.startsWith("file://") ->
                    retriever.setDataSource(context, Uri.parse(pathOrUri))
                else -> retriever.setDataSource(pathOrUri)
            }
            return retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
