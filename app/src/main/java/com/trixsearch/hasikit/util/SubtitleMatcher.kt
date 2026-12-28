package com.trixsearch.hasikit.util

import com.trixsearch.hasikit.domain.model.Video

/**
 * v1.1.17 — SRT companion matching (user spec, verbatim):
 *
 *  A channel folder "Pushpa2020" contains
 *      Pushpa2020 hin 1080p.srt          ← subtitle
 *      Pushpa2020 hin 1080p.mkv          ← EXACT base-name twin of the srt
 *      Pushpa2020 tam 1080p.mkv
 *      Pushpa2020 tel 1080p.mkv
 *      2020 Pushpa tamil-tel 720p.mkv    ← different NAME, same LENGTH
 *
 *  Rules:
 *   1. EXACT match — the .srt base name equals the video base name
 *      (separators/case insensitive) → that video gets the subtitle.
 *   2. DURATION twin — any OTHER video with (almost) the same runtime as an
 *      exactly-matched video also gets that subtitle, because it is the same
 *      movie in another quality/language cut (the "tamil-tel 720p" case). A
 *      video that already has its own exact subtitle is never overwritten.
 *
 * Pure Kotlin (no Android imports) so it is unit-testable on the JVM — the same
 * "one logical engine" discipline as MediaGrouping.
 */
object SubtitleMatcher {

    /** How close two runtimes must be (ms) to count as the same movie length. */
    const val DURATION_TOLERANCE_MS = 5_000L

    data class Subtitle(
        val fileName: String,
        val fileId: String
    )

    /** Normalized base name: "Pushpa2020 hin 1080p.mkv" → "pushpa2020 hin 1080p". */
    fun baseName(fileName: String): String =
        fileName.substringBeforeLast('.')
            .lowercase()
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

    /**
     * Attach matched subtitles to a list of videos. Returns copies with
     * [Video.subtitleFileId] / [Video.subtitleFileName] set; videos without a
     * match (and those that already carry one) pass through unchanged.
     */
    fun attach(videos: List<Video>, subtitles: List<Subtitle>): List<Video> {
        if (subtitles.isEmpty() || videos.isEmpty()) return videos
        val byBase = subtitles.associateBy { baseName(it.fileName) }

        // Pass 1 — exact base-name matches.
        val exactMatches = HashMap<String, Subtitle>(videos.size)
        videos.forEach { video ->
            val base = baseName(video.fileName.ifBlank { video.title })
            byBase[base]?.let { exactMatches[video.id] = it }
        }

        // Pass 2 — duration twins: a video with (almost) the same runtime as an
        // exactly-matched video is the same movie in another cut → same subtitle.
        val matchedDurations = videos
            .filter { it.id in exactMatches && it.duration > 0 }
            .map { it.duration }
        if (matchedDurations.isEmpty()) return videos.map { v ->
            exactMatches[v.id]?.let { v.copy(subtitleFileId = it.fileId, subtitleFileName = it.fileName) } ?: v
        }

        return videos.map { video ->
            val exact = exactMatches[video.id]
            if (exact != null) {
                video.copy(subtitleFileId = exact.fileId, subtitleFileName = exact.fileName)
            } else if (video.duration > 0 && video.subtitleFileId.isBlank() &&
                matchedDurations.any { d -> kotlin.math.abs(d - video.duration) <= DURATION_TOLERANCE_MS }
            ) {
                // All exact-matched twins share (roughly) one runtime — any of them
                // names the same subtitle; pick deterministically by first match.
                val donor = videos.first { it.id in exactMatches && it.duration > 0 &&
                    kotlin.math.abs(it.duration - video.duration) <= DURATION_TOLERANCE_MS }
                val sub = exactMatches.getValue(donor.id)
                video.copy(subtitleFileId = sub.fileId, subtitleFileName = sub.fileName)
            } else {
                video
            }
        }
    }
}
