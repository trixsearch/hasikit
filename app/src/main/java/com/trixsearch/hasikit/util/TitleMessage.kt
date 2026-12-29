package com.trixsearch.hasikit.util

/**
 * v1.1.20 — the uploader's TITLE MESSAGE parser (टाइटल मैसेज).
 *
 * The channel format (straight from the user's own uploads):
 *
 *     Panchayat(2026)                                  ← real title (+year)
 *     punchayat                                        ← alternate spellings…
 *     punchaayat
 *     panchayut
 *
 *     प्रशांती प्यार के लिए अपने सपनों को छोड़ देती है…      ← synopsis
 *
 *     निर्देशक / Director: Balaji K                     ← details (label or "Label:")
 *     लेखक / Writer: Balaji K
 *     स्टार्स / Stars: Shamna Kasim, Teja Tripurana
 *
 * or the IMDb form:
 *
 *     Back Door (https://www.imdb.com/hi/title/tt15135162/)
 *     2021
 *     U
 *     1 घं 40 मि
 *     एक युवा प्रेमी के साथ उलझी एक विवाहित भारतीय गृहिणी की दुविधा…
 *
 * This parser turns that message into:
 *  - the CANONICAL title (+ year) every file in the block belongs to,
 *  - the ALTERNATE spellings ("punchayat"…) so mis-named files still match,
 *  - structured details (director / writers / stars / language / release
 *    date / certification / runtime / genres / synopsis) for the folder
 *    hero, the folder long-press card and the View-Info dialog.
 *
 * Guardrails (the parse must NEVER rename an unrelated file):
 *  - a line qualifies as a TITLE line only when it is short (1–6 words),
 *    has no colon/ellipsis/duration, is not a pure separator, and does not
 *    look like an announcement ("season 3 अब उपलब्ध", "new upload");
 *  - the first qualifying line becomes canonical ONLY when it carries the
 *    IMDb link or a year, OR when ≥2 qualifying lines stack up (the
 *    alternate-spelling block); anything else parses to null.
 *
 * Pure Kotlin (no Android imports) so it is unit-testable on the JVM.
 */
object TitleMessage {

    data class Details(
        val synopsis: String?,
        val director: String?,
        val writers: String?,
        val stars: String?,
        val language: String?,
        val releaseDate: String?,
        val producer: String?,
        val certification: String?,
        val runtime: String?,
        val genres: String?
    )

    data class Parsed(
        /** Display form of the real title, cleaned ("Panchayat"). */
        val canonicalTitle: String,
        /** Identity key of the real title ("panchayat" — MediaParse-normalized). */
        val canonicalNorm: String,
        val year: Int?,
        /** Normalized alternate spellings ("punchayat", "panchayut"…). */
        val aliases: List<String>,
        val details: Details
    ) {
        /** Every identity key this block answers to (canonical + aliases). */
        val allKeys: Set<String> get() = buildSet { add(canonicalNorm); addAll(aliases) }
    }

    // ── line classification ───────────────────────────────────────────────────

    private val URL = Regex("""(?i)https?://\S+""")
    private val YEAR = Regex("""\b(19[2-9]\d|20[0-4]\d)\b""")
    private val SEPARATOR_LINE = Regex("""^\s*[-_=–—~*·•]{6,}\s*$""")
    private val RUNTIME = Regex("""(?i)\b\d+\s?(?:h|घं(?:टा)?|hr|hours?)\s?\d*\s?(?:m|मि(?:नट)?|min(?:ute)?s?)?\b|\b\d+\s?(?:m|मि|min)\b""")
    private val CERT = Regex("""(?i)\b(U\s?[/\\]?\s?A(?:\s?\d{1,2}\+?)?|UA\d{1,2}\+?|(?:^|\s)[UA](?:\s?\d{1,2}\+?)?(?:\s|$))""")
    private val ELLIPSIS = Regex("""\.\.\.+|…""")

    /** Words that mark a line as an announcement, not a title. */
    private val ANNOUNCEMENT = listOf(
        "season", "सीज़न", "सीजन", "episode", "new", "नया", "नई", "available", "उपलब्ध",
        "upload", "अपलोड", "coming", "जल्द", "link", "लिंक", "join", "जुड़", "download",
        "डाउनलोड", "update", "अपडेट", "trailer", "ट्रेलर", "promo", "प्रोमो"
    )

    /** Label words that introduce a detail line (never part of the title). */
    private val DETAIL_LABELS = mapOf(
        "director" to "director", "निर्देशक" to "director",
        "writers" to "writers", "writer" to "writers", "लेखक" to "writers", "पटकथा" to "writers",
        "stars" to "stars", "star" to "stars", "cast" to "stars", "स्टार्स" to "stars", "कलाकार" to "stars",
        "language" to "language", "भाषा" to "language",
        "release date" to "releaseDate", "released on" to "releaseDate", "रिलीज़" to "releaseDate", "रिलीज" to "releaseDate",
        "executive producer" to "producer", "producer" to "producer", "निर्माता" to "producer",
        "certification" to "certification", "certificate" to "certification", "cbfc" to "certification"
    )

    /**
     * Parse a channel title message. Returns null when the text carries no
     * title block (a plain "SEASON 2" marker, an announcement, a bare
     * synopsis…) — callers then keep whatever identity the file name gave.
     */
    fun parse(infoText: String?): Parsed? {
        if (infoText.isNullOrBlank()) return null
        val lines = infoText.lines()
            .map { it.trim() }
            .filterNot { it.isEmpty() || SEPARATOR_LINE.matches(it) }
        if (lines.isEmpty()) return null

        // 1. The leading run of TITLE-like lines (canonical first, then aliases).
        val titleLines = mutableListOf<String>()
        for (line in lines) {
            if (isTitleLine(line)) titleLines += line else break
        }
        if (titleLines.isEmpty()) return null
        val head = titleLines.first()
        val headNoUrl = URL.replace(head, " ").trim()
        val headYear = YEAR.find(head)?.groupValues?.get(1)?.toIntOrNull()
        // Canonical needs confidence: an IMDb link / a year on the head line,
        // or ≥2 stacked title lines (the alternate-spelling block).
        val confident = URL.containsMatchIn(head) || headYear != null || titleLines.size >= 2
        if (!confident) return null

        val canonicalTitle = cleanTitle(headNoUrl).takeIf { it.isNotBlank() } ?: return null
        val canonicalNorm = MediaParse.normalizeTitle(canonicalTitle)
        if (canonicalNorm.isBlank() || canonicalNorm in NOISE_TITLES) return null
        // v1.1.20: the IMDb form puts the year on a context line right below the
        // title ("Back Door (https://imdb…)\n2021") — adopt it when the title
        // line itself carries none.
        val blockYear = headYear
            ?: lines.drop(titleLines.size).take(2)
                .mapNotNull { YEAR.find(it)?.groupValues?.get(1)?.toIntOrNull() }
                .firstOrNull()
        val aliases = titleLines.drop(1)
            .map { cleanTitle(URL.replace(it, " ")) }
            .filter { it.isNotBlank() }
            .map { MediaParse.normalizeTitle(it) }
            .filter { it.isNotBlank() && it != canonicalNorm }
            .distinct()

        // 2. Structured details from the remaining lines (titleLines are the
        // LEADING run of the filtered list, so the body simply follows it).
        val rest = lines.drop(titleLines.size)
        val details = parseDetails(rest)
        return Parsed(
            canonicalTitle = canonicalTitle,
            canonicalNorm = canonicalNorm,
            year = blockYear,
            aliases = aliases,
            details = details
        )
    }

    /** A short, clean, title-looking line. */
    private fun isTitleLine(line: String): Boolean {
        if (line.isEmpty()) return false
        val noUrl = URL.replace(line, " ").trim()
        val words = noUrl.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (words.size !in 1..6) return false
        if (noUrl.length < 3 || noUrl.length > 60) return false
        if (ELLIPSIS.containsMatchIn(line) || line.endsWith("।")) return false
        if (line.contains(":") && !URL.containsMatchIn(line)) return false
        if (line.startsWith("#") || line.startsWith("@")) return false
        if (RUNTIME.containsMatchIn(line)) return false
        // A pure year / rating / number line is context, not a title.
        if (words.all { it.matches(Regex("""\d{1,4}""")) }) return false
        val lower = noUrl.lowercase()
        if (ANNOUNCEMENT.any { lower == it || lower.startsWith("$it ") || lower.startsWith("$it:") }) return false
        if (DETAIL_LABELS.any { (label, _) -> lower == label }) return false
        return true
    }

    /** Strip the year / leftovers from a canonical line: "Panchayat(2026)" → "Panchayat". */
    private fun cleanTitle(raw: String): String = raw
        .replace(YEAR, " ")
        .replace(Regex("""[\[\](){}:|,]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .trim('-', '_', '.')
        .trim()

    /** Words that can never be a canonical identity (would swallow everything). */
    private val NOISE_TITLES = setOf(
        "the", "movie", "video", "film", "new", "info", "hd", "full movie", "complete"
    )

    /**
     * Details from the body lines — both shapes the uploader uses:
     *   "Director: A.R. Sajeev"   (label + value on one line)
     *   "निर्देशक" / "Balaji K"    (label line, value on the NEXT line)
     */
    private fun parseDetails(lines: List<String>): Details {
        var synopsis: String? = null
        val values = mutableMapOf<String, String>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val mapped = detailKeyOf(line)
            if (mapped != null) {
                val inline = line.substringAfter(':', "").trim()
                val value = when {
                    line.contains(":") && inline.isNotBlank() && !DETAIL_LABELS.containsKey(inline.lowercase()) -> inline
                    // value rides on the next line
                    i + 1 < lines.size -> {
                        val next = lines[i + 1]
                        if (isValueLine(next)) { i++; next } else ""
                    }
                    else -> ""
                }
                if (value.isNotBlank() && values[mapped].isNullOrBlank()) values[mapped] = value
            } else if (synopsis == null && looksLikeSynopsis(line)) {
                synopsis = line
            }
            i++
        }
        // The IMDb form puts year/runtime/cert on one context line:
        // "CBFC: U/A 13+ (India) 2026 ‧ Drama/Comedy ‧ 2h 10m"
        val context = lines.joinToString("\n")
        return Details(
            synopsis = synopsis,
            director = values["director"],
            writers = values["writers"],
            stars = values["stars"],
            language = values["language"],
            releaseDate = values["releaseDate"],
            producer = values["producer"],
            certification = values["certification"]
                ?: CERT.find(context)?.groupValues?.get(1)?.trim(),
            runtime = values["runtime"] ?: RUNTIME.find(context)?.value?.trim(),
            genres = values["genres"] ?: genresFrom(context)
        )
    }

    /** "director" / "निर्देशक" / "Release date" → canonical detail key (null = not a label line). */
    private fun detailKeyOf(line: String): String? {
        val lower = line.lowercase().substringBefore(':').trim()
        DETAIL_LABELS[lower]?.let { return it }
        // "Director: X" — the label with a colon
        DETAIL_LABELS.entries.firstOrNull { (label, _) ->
            lower.startsWith("$label ") || lower == label
        }?.let { return it.value }
        return null
    }

    private fun isValueLine(line: String): Boolean =
        line.isNotBlank() && !line.startsWith("#") && line.length <= 120 &&
            detailKeyOf(line) == null

    private fun looksLikeSynopsis(line: String): Boolean {
        val words = line.split(Regex("""\s+""")).filter { it.isNotBlank() }
        return words.size >= 7 || (line.length >= 45 && words.size >= 5)
    }

    /** "Drama/Comedy" genre run on a context line. */
    private fun genresFrom(context: String): String? {
        val m = Regex("""(?i)([A-Za-z]{3,12}(?:\s?/\s?[A-Za-z]{3,12}){1,4})""").findAll(context)
            .firstOrNull { it.range.first > 0 } ?: return null
        val g = m.groupValues[1].trim()
        return g.takeIf { it.length in 5..40 }
    }

    // ── title closeness (spelling variants of ONE name) ──────────────────────

    /**
     * True when two NORMALIZED titles are spelling variants of the same name —
     * "punchayat" ≈ "panchayat", "punchaayat" ≈ "panchayat" — while genuine
     * sequels stay apart ("pushpa" vs "pushpa 2": one is the other plus a
     * trailing number → NOT close).
     */
    fun titlesAreClose(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.isBlank() || b.isBlank()) return false
        // Sequel guard: "movie" vs "movie 2" (or "movie part 2") differ only by a
        // trailing number token — different films, never merged by closeness.
        val sa = stripTrailingNumber(a); val sb = stripTrailingNumber(b)
        val aNum = trailingNumber(a); val bNum = trailingNumber(b)
        if (sa == sb && (aNum != null || bNum != null) && aNum != bNum) return false
        if (sa == sb && aNum == bNum) return true // differ only in punctuation
        val d = levenshtein(sa, sb)
        val longest = maxOf(sa.length, sb.length)
        val budget = maxOf(1, longest / 4)          // 25% tolerance, ≥1
        return d in 1..budget
    }

    private fun stripTrailingNumber(t: String): String =
        t.replace(Regex("""\s+\d{1,2}$"""), "").trim()

    private fun trailingNumber(t: String): Int? =
        Regex("""\s+(\d{1,2})$""").find(t)?.groupValues?.get(1)?.toIntOrNull()

    /** Classic DP edit distance on short title strings. */
    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        val m = a.length; val n = b.length
        if (m == 0) return n; if (n == 0) return m
        var prev = IntArray(n + 1) { it }
        var cur = IntArray(n + 1)
        for (i in 1..m) {
            cur[0] = i
            for (j in 1..n) {
                cur[j] = minOf(
                    prev[j] + 1,
                    cur[j - 1] + 1,
                    prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                )
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        return prev[n]
    }
}
