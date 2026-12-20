package com.trixsearch.hasikit.util

import java.util.Locale

/**
 * v1.1.15 (VLC parity — "Audio and subtitles only show the file name, I want
 * them to show the language name"): VLC resolves a track's language TAG to a
 * human display name ("English", "हिन्दी", …) and only falls back to the raw
 * track label/file name. Hasikit did the opposite — `format?.label ?:
 * format?.language` printed codes like "eng" or file names like
 * "surround_511". This util derives the VLC-style display name for a track:
 *
 *   1. language code (ISO 639-1 "en" / 639-2 "eng" / BCP-47 "pt-BR")
 *      → localized display name via [Locale]
 *   2. a label that is JUST a language code → treated as (1)
 *   3. both a real label and a language → "Language · label" (VLC shows both)
 *   4. label only → the label (external .srt files — VLC shows the file name)
 *
 * Pure Kotlin so it is unit-testable on the JVM.
 */
object LanguageNames {

    /** Common ISO 639-2/B + 639-2/T codes media containers actually carry. */
    private val ISO_639_2 = mapOf(
        "eng" to "en", "fre" to "fr", "fra" to "fr", "ger" to "de", "deu" to "de",
        "spa" to "es", "ita" to "it", "por" to "pt", "rus" to "ru", "jpn" to "ja",
        "kor" to "ko", "chi" to "zh", "zho" to "zh", "ara" to "ar", "hin" to "hi",
        "ben" to "bn", "tam" to "ta", "tel" to "te", "kan" to "kn", "mal" to "ml",
        "mar" to "mr", "guj" to "gu", "pan" to "pa", "urd" to "ur", "ori" to "or",
        "tha" to "th", "vie" to "vi", "ind" to "id", "nld" to "nl", "dut" to "nl",
        "swe" to "sv", "nor" to "no", "dan" to "da", "fin" to "fi", "pol" to "pl",
        "tur" to "tr", "ukr" to "uk", "heb" to "he", "fas" to "fa", "per" to "fa",
        "epo" to "eo", "mlt" to "mt", "srp" to "sr", "hrv" to "hr", "bul" to "bg",
        "ron" to "ro", "hun" to "hu", "ces" to "cs", "cze" to "cs", "slk" to "sk",
        "ell" to "el", "gre" to "el", "kat" to "ka", "geo" to "ka", "fil" to "tl"
    )

    private val CODE_LIKE = Regex("""^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$""")

    /** Raw language code → display name in [displayLocale], or null when unresolvable. */
    fun displayNameOfCode(code: String?, displayLocale: Locale = Locale.getDefault()): String? {
        val raw = code?.trim()?.takeIf { it.length in 2..8 && CODE_LIKE.matches(it) } ?: return null
        val normalized = ISO_639_2[raw.lowercase()] ?: raw
        return runCatching {
            val locale = if (normalized.contains('-')) Locale.forLanguageTag(normalized)
            else Locale(normalized)
            val name = locale.getDisplayLanguage(displayLocale)
            // Unknown locales echo the code back — not a display name.
            if (name.isNullOrBlank() || name.equals(normalized, ignoreCase = true) ||
                name.equals(raw, ignoreCase = true)
            ) null
            else name.replaceFirstChar { it.uppercase() }
        }.getOrNull()
    }

    /**
     * The VLC-style row name for one track.
     * @param language the container's language tag ("eng", "pt-BR", …) — may be null
     * @param label the track's own label (often the stream/file name) — may be null
     * @param fallback shown when neither resolves (e.g. "Track 1.2")
     * @param displayLocale the locale names render in (the user's by default)
     */
    fun trackName(
        language: String?,
        label: String?,
        fallback: String,
        displayLocale: Locale = Locale.getDefault()
    ): String {
        val langName = displayNameOfCode(language, displayLocale)
        val rawLabel = label?.trim()?.takeIf { it.isNotBlank() }
        // A label that is only a language code is not information — show the name.
        val labelIsCode = rawLabel != null &&
            (rawLabel.equals(language, ignoreCase = true) || displayNameOfCode(rawLabel, displayLocale) != null)
        // No container language, but the label itself is a code → resolve it too.
        val labelResolved = if (labelIsCode && langName == null && rawLabel != null)
            displayNameOfCode(rawLabel, displayLocale) else null
        return when {
            langName != null && (rawLabel == null || labelIsCode) -> langName
            langName != null && rawLabel.equals(langName, ignoreCase = true) -> langName
            langName != null && rawLabel != null -> "$langName · $rawLabel"
            labelResolved != null -> labelResolved
            rawLabel != null -> rawLabel
            else -> fallback
        }
    }
}
