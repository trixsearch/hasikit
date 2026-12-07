package com.trixsearch.hasikit.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * P1 Seek UX (vega seekThumbnail pattern): pre-extracts ~10 frames at
 * seek-quantized positions off the main thread while playback runs and caches them in
 * memory. The seek bar shows the frame for the scrub position during a drag.
 *
 * Frames are extracted from the TDLib partial file — the downloaded prefix usually
 * covers the early positions; positions beyond the prefix return null and the UI
 * simply skips showing a preview there.
 */
@Singleton
class SeekThumbnailEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ~10 frames at ~48px height each — a few KB of memory per video
    private val cache = LruCache<String, Bitmap>(16)

    /** Quantized bucket a position belongs to (bucket = floor(pos / bucketMs)). */
    fun bucketFor(positionMs: Long, bucketMs: Long = BUCKET_MS): Long =
        if (positionMs <= 0) 0 else positionMs / bucketMs

    fun keyFor(videoId: String, positionMs: Long): String =
        "${videoId}_${bucketFor(positionMs)}"

    /** Returns the cached frame for a bucket, or null if not (yet) extracted. */
    fun get(videoId: String, positionMs: Long): Bitmap? = cache.get(keyFor(videoId, positionMs))

    /**
     * Starts background extraction of [positionsMs] for [filePath] under [videoId].
     * Idempotent: already-cached buckets are skipped.
     */
    fun preload(videoId: String, filePath: String, positionsMs: List<Long>) {
        val path = filePath.removePrefix("file://")
        if (path.isBlank()) return
        scope.launch {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(path)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                for (pos in positionsMs) {
                    if (durationMs > 0 && pos >= durationMs) continue
                    val key = keyFor(videoId, pos)
                    if (cache.get(key) != null) continue
                    val frame = retriever.getScaledFrameAtTime(
                        pos * 1000,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        PREVIEW_WIDTH,
                        PREVIEW_HEIGHT
                    )
                    if (frame != null) cache.put(key, frame)
                }
            } catch (e: Exception) {
                // Expected for partial files / unsupported containers — previews just skip
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    /** Preloads a uniform set of N preview frames across [durationMs]. */
    fun preloadEvenly(videoId: String, filePath: String, durationMs: Long, count: Int = FRAME_COUNT) {
        if (durationMs <= 0) return
        val positions = (0 until count).map { (durationMs * it / count) + durationMs / (2 * count) }
        preload(videoId, filePath, positions)
    }

    /** Clears cached frames (kept for future use when a video is released). */
    fun clearFor(videoId: String) {
        // LruCache has no per-prefix eviction; rely on capacity eviction.
        // Keeping a single video's frames (≤10) is well under capacity.
    }

    companion object {
        const val BUCKET_MS = 30_000L // one frame per 30 s bucket
        const val FRAME_COUNT = 10
        const val PREVIEW_WIDTH = 160
        const val PREVIEW_HEIGHT = 90
    }
}
