package com.trixsearch.hasikit.util

/**
 * v1.1.15 (info-name gate): decides whether a channel TEXT MESSAGE really
 * describes a given video FILE.
 *
 * User rule: "check the text message before the video or file which contains
 * the same heading or name… if there is no description don't put anything, and
 * also you are putting any text message in the info" — before this gate ANY
 * non-trivial text post above a file was attached as its "info", so a generic
 * post like "season 1" showed up as the description of "files.mkv".
 *
 * The gate: take the video's own name (file name preferred, cleaned title as
 * fallback), strip extension / episode markers / quality tokens / stopwords,
 * and require the remaining SIGNIFICANT tokens to appear in the info text.
 * "Attack on titans info message" therefore matches
 * "Attack.on.Titans.720p.S01E02.mkv" ([attack, titans]) but "season 1" does
 * NOT match "files.mkv" ([files]) — exactly the reported case.
 *
 * Pure Kotlin (no Android imports) so it is unit-testable on the JVM.
 */
object InfoMatcher {

    /** Filler words that never identify a video. */
    private val STOPWORDS = setOf(
        "the", "and", "for", "with", "part", "season", "episode", "full", "movie", "video", "hindi", "english", "dual", "audio", "subbed"
    )

    /** Release tokens that never identify a video (kept in sync with cleanTitle()). */
    private val QUALITY_TOKENS = setOf(
        "1080p", "720p", "480p", "360p", "240p", "x264", "x265", "hevc", "bluray", "webdl",
        "webrip", "hdrip", "dvdrip", "aac", "mp4", "mkv", "webm", "hd", "sd"
    )

    /** S01E02 / S1E2 / E02 / EP02 / Episode 2 — same family Samuh clusters on. */
    private val EPISODE_TOKEN = Regex(
        """(?i)\bS\d{1,2}[\s._-]*EP?(?:ISODE)?\d{1,4}\b|\bEP?(?:ISODE)?\s?\d{1,4}\b"""
    )

    /** Standalone season markers ("S01") — an info post says "season", never "s01". */
    private val SEASON_ONLY_TOKEN = Regex("""(?i)\bS\d{1,2}\b""")

    private val WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")

    /**
     * The significant, identifying tokens of a video's own name.
     * Returns an empty list when the name carries nothing identifying
     * (which makes [infoMatchesVideo] fail — no info rather than wrong info).
     */
    fun nameTokens(fileName: String?, title: String? = null): List<String> {
        val raw = fileName?.takeIf { it.isNotBlank() }
            ?: title?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        val noExt = raw.substringBeforeLast('.')
        // Episode markers first, then any leftover standalone season ("S01") —
        // neither identifies the movie, so neither is required in the info text.
        val noEpisode = SEASON_ONLY_TOKEN.replace(EPISODE_TOKEN.replace(noExt, " "), " ")
        return noEpisode.split(WORD_SPLIT)
            .map { it.trim().lowercase() }
            .filter { it.length >= 3 && it !in STOPWORDS && it !in QUALITY_TOKENS }
            .distinct()
    }

    /**
     * True when [infoText] carries the same heading/name as the video — i.e.
     * every significant name token (70% for very long names) appears as a word
     * in the info text. Case-insensitive, separator-agnostic.
     */
    fun infoMatchesVideo(infoText: String, fileName: String?, title: String? = null): Boolean {
        if (infoText.isBlank()) return false
        val tokens = nameTokens(fileName, title)
        if (tokens.isEmpty()) return false
        val haystack = " " + infoText.lowercase().replace(WORD_SPLIT, " ").trim() + " "
        val hits = tokens.count { " $it " in haystack }
        val required = if (tokens.size <= 4) tokens.size
        else maxOf(3, (tokens.size * 0.7).toInt())
        return hits >= required
    }
}
