package com.trixsearch.hasikit.util

import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * v1.1.16 — संरचित मीडिया-मेटाडेटा पार्सर (structured media metadata parser).
 *
 * One parser drives BOTH समूह (Samuh) folders and the Naveen Preview carousel
 * (DRY: a single source of truth for "what movie/series is this file?").
 *
 * Core principle (user spec): IDENTITY ≠ QUALITY.
 *  - Series identity = normalized title + season + episode
 *  - Movie identity  = normalized title + year
 *  - Quality/source/codec/audio/subtitles/domain/release-group are ATTRIBUTES of
 *    individual Telegram file variants and never part of the identity.
 *
 * Inputs per file: the Telegram document filename (primary), the message caption
 * and the channel info text above it (context). Structured caption/info fields
 * (season/episode/part/quality) override ambiguous filename tokens.
 *
 * Pure Kotlin (no Android imports) so it is unit-testable on the JVM.
 */
object MediaParse {

    enum class Kind { MOVIE, SERIES }

    /**
     * Parsed, structured metadata for one media file.
     * `season` semantics: null = unknown/absent, 0 = Special Season, 1.. = normal.
     */
    data class Meta(
        val kind: Kind,
        /** Human display title, cleaned of all release noise ("Dragon Ball Z"). */
        val displayTitle: String,
        /** Identity key: normalized + transliterated title ("dragon ball z"). */
        val normTitle: String,
        val year: Int?,
        val season: Int?,
        val episode: Int?,
        /** End of a multi-episode range (S01E02-E04); null when single. */
        val episodeEnd: Int?,
        /** Split-part number (Part 1 / Part-1 / (part 1)). */
        val part: Int?,
        val resolution: String?,
        val source: String?,
        val codec: String?,
        /** "Dual Audio" / "Multi Audio" / "Hindi" … quality-variant attributes. */
        val audioTags: List<String>,
        /** Subtitle state tags ("ESub", "With Subs", …). */
        val subTags: List<String>,
        /** Domains + release groups found (downloadhub.net, rowdy.net …). */
        val releaseTags: List<String>,
        /** Alias title after "aka" ("DNK" in "Donga Naa Koduku aka DNK"). */
        val alias: String?,
        val isSpecial: Boolean
    ) {
        /** Best-effort single-line variant label: "1080p · Dual Audio · WEB-DL". */
        val variantLabel: String
            get() = listOfNotNull(resolution, audioTags.firstOrNull(), source)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
    }

    // ── token patterns ─────────────────────────────────────────────────────────

    /** S01E02 / S1E2 / S01-E11 / S01 E11 / S2 01 / S6 22 / S7 E01 / S-3 E-1 */
    private val SEASON_EPISODE = Regex(
        """(?i)\bs[\s._-]?(\d{1,2})[\s._-]*(?:e|ep|episode)[\s._-]?(\d{1,4})\b"""
    )
    /** Standalone episode: E02 / EP02 / Episode 2 / Ep 02 */
    private val EPISODE_ONLY = Regex(
        """(?i)\b(?:e|ep|episode)[\s._-]?(\d{1,4})\b"""
    )
    /** Standalone season token: S01 / S2 (only when not part of S01E02). */
    private val SEASON_ONLY = Regex("""(?i)\bs[\s._-]?(\d{1,2})\b""")
    /** Multi-episode range tail: E02-E04 / E02E04 / E02 - E11 */
    private val EPISODE_RANGE = Regex("""(?i)[\s._-]*-?[\s._-]*e(\d{1,4})\b""")
    /** "S2 13" / "S6 22" — season + episode with NO letter between (user spec). */
    private val SEASON_EPISODE_SPACE = Regex("""(?i)\bs[\s._-]?(\d{1,2})[\s._-]+(\d{1,4})\b""")
    /** Part markers: Part.1 / Part-1 / Part 1 / (part 1) */
    private val PART_TOKEN = Regex("""(?i)\bpart[\s._-]*(\d{1,2})\b""")
    /** Special markers: "Special EP01 [S08]" → Special Season (season-ref badge). */
    private val SPECIAL_TOKEN = Regex("""(?i)\bspecial\b""")
    /** Year: 1920-2049 standalone (resolutions end with 'p', sizes have KB/MB). */
    private val YEAR_TOKEN = Regex("""\b(19[2-9]\d|20[0-4]\d)\b""")
    /**
     * v1.1.18: a year GLUED to the title with no space — "Pushpa2020 hin 1080p.mkv".
     * The word-boundary YEAR_TOKEN cannot see "2020" there, so the two spellings of
     * ONE movie normalized differently ("pushpa2020" vs "pushpa" + year 2020) and a
     * single movie became TWO Samuh folders and TWO Naveen cards. This splits a
     * letter-adjacent year at a word edge so both spellings parse identically.
     */
    private val GLUED_YEAR = Regex("""([^\p{N}\s])(19[2-9]\d|20[0-4]\d)(?=\s|$|[^\p{L}\p{N}])""")
    private val RESOLUTION = Regex("""(?i)\b(2160p|1440p|1080p|720p|576p|480p|360p|240p|4k|uhd)\b""")
    private val SOURCE_TAG = Regex(
        """(?i)\b(web[\s._-]?dl|web[\s._-]?rip|hd[\s._-]?rip|blu[\s._-]?ray|br[\s._-]?rip|hdtv|tvhd|dvdrip|dvd|\bhq\b|\bnf\b|ds4k|amzn|dsnp|hotstar|jeeo)\b"""
    )
    private val CODEC_TAG = Regex("""(?i)\b(x265|x264|h[\s._-]?26[45]|hevc|avc|10bit|8bit|xvid|divx|av1)\b""")
    private val AUDIO_TAG = Regex("""(?i)\b(dual[\s._-]?audio|multi[\s._-]?audio|multi[\s._-]?lang(?:uage)?s?|hindi|english|telugu|tamil|kannada|malayalam|marathi|punjabi|bengali|japanese|korean|chinese|spanish|french|german|original|hin|tel|tam|kan|mal|mar|ben|pun|guj|eng|jap|kor|chi|spa|fre|ger|hi|ta|te)\b""")
    private val SUBS_TAG = Regex("""(?i)\b(e[\s._-]?subs?|with[\s._-]?subs?|without[\s._-]?subs?|no[\s._-]?subs?|unsubbed|subbed|original[\s._-]?language|softcoded|hardcoded)\b""")
    /** Domains: anything.tld — downloadhub.net, rowdy.net … */
    private val DOMAIN = Regex(
        """(?i)\b[a-z0-9][\w-]{1,30}\.(?:net|com|in|org|xyz|site|cool|live|to|me|io|cc|tv|online|club|shop|store|icu|wiki|fun|pw|link|zone|space|cyou|sbs|boo|mom|pro|new|app|dev|movies|movie|film|hd|watch)\b(?:\.\w+)?"""
    )
    /** Container/extension tokens inside release names ("pushpa 720p mkv 2019"). */
    private val CONTAINER_TAG = Regex("""(?i)\b(mkv|mp4|avi|mov|webm|flv|wmv|mpg|mpeg|m4v|3gp|mk3d|ts)\b""")
    private val SEPARATORS = Regex("""[\s._\-–—]+""")
    private val BRACKETS = Regex("""[\[\{\(]([^\]\}\)]*)[\]\}\)]""")
    private val AKA_ALIAS = Regex("""(?i)\baka\b\s+([\w\s]{1,24})""")
    /** "SEASON 01" / "Season 2" / "सीज़न 3" headers in channel info text. */
    private val SEASON_HEADER = Regex("""(?i)(?:season|सीज़न|सीजन)[\s._-]*(\d{1,2})\b""")
    private val SPECIAL_HEADER = Regex("""(?i)(special(?:s)?(?:\s*(?:season|episodes?))?)""")
    private val WORD_SPLIT = Regex("""[^\p{L}\p{N}]+""")

    // ── Devanagari → Latin transliteration (identity key for multi-script titles) ──
    // "द जिन वेडिंग" and "The Jinn Wedding" collapse to compatible keys.
    private val DEVANAGARI_MAP = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ii", 'उ' to "u", 'ऊ' to "uu",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ं' to "n",
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh",
        'ष' to "sh", 'स' to "s", 'ह' to "h",        'ा' to "aa", 'ि' to "i", 'ी' to "ii", 'ु' to "u", 'ू' to "uu",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", '्' to "",
        '़' to "", 'ॅ' to "e", 'ॉ' to "o", 'ॊ' to "o", 'ॎ' to "",
        '१' to "1", '२' to "2", '३' to "3", '४' to "4",
        '५' to "5", '६' to "6", '७' to "7", '८' to "8", '९' to "9"
    )

    /** Transliterate Devanagari to a rough Latin phonetic form; identity keys share it. */
    fun transliterate(raw: String): String = buildString {
        raw.forEach { c ->
            if (c in DEVANAGARI_MAP) append(DEVANAGARI_MAP.getValue(c))
            else if (c.code in 0x0900..0x097F) append(' ') // un-mapped Devanagari → space
            else append(c)
        }
    }

    /**
     * Identity key for a title: lowercase, Devanagari transliterated, punctuation
     * collapsed, filler words dropped. "Dragon Ball", "dragon.ball" and
     * "DRAGON BALL" all produce "dragon ball".
     */
    fun normalizeTitle(raw: String): String {
        val t = transliterate(raw.lowercase())
        return t.split(WORD_SPLIT)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in TITLE_STOPWORDS }  // v1.1.16: the "Z" in Dragon Ball Z is a title word
            .joinToString(" ")
            .trim()
    }

    private val TITLE_STOPWORDS = setOf(
        "the", "a", "an", "and", "of", "full", "movie", "video", "complete", "all"
    )

    // ── per-item parse cache (spec: never re-parse a big library on every render) ──
    // v1.1.17 CRITICAL FIX: ConcurrentHashMap REJECTS null values — `metaCache[key]
    // = meta` threw NPE whenever parseUncached returned null (a filename whose every
    // word is a stopword, e.g. "The Movie.mkv" / "Video.mp4"), which crash-looped
    // Home/Samuh/Naveen rendering. Optional wraps the null so misses are cached too.
    private val metaCache = ConcurrentHashMap<String, Optional<Meta>>()

    /**
     * Parse one media record. Returns null when nothing title-like can be
     * extracted (caller keeps such items un-clustered).
     *
     * v1.1.18: [seasonHint] — the uploader's SEASON/QUALITY marker line above the
     * files (the sticker-or-text format: "<line sticker> / info / SEASON 1 / files").
     * It only applies when the filename itself carries no SxxExx/season token.
     */
    fun parse(
        fileName: String,
        caption: String? = null,
        infoText: String? = null,
        seasonHint: Int? = null
    ): Meta? {
        val rawName = fileName.substringBeforeLast('.').trim()
        if (rawName.isBlank()) return null
        val key = cacheKey(rawName, caption.orEmpty(), infoText.orEmpty(), seasonHint)
        metaCache[key]?.let { return it.orElse(null) }
        val meta = parseUncached(rawName, caption.orEmpty(), infoText.orEmpty(), seasonHint)
        metaCache[key] = Optional.ofNullable(meta)
        return meta
    }

    private fun cacheKey(fileName: String, caption: String, infoText: String, seasonHint: Int?): String =
        "$fileName\u0000$caption\u0000$infoText\u0000${seasonHint ?: '-'}"

    private fun parseUncached(rawName: String, caption: String, infoText: String, seasonHint: Int? = null): Meta? {
        // v1.1.18: split glued years FIRST ("Pushpa2020" → "Pushpa 2020") so the
        // title/year extraction below sees the same tokens as the spaced spelling.
        val name = GLUED_YEAR.replace(rawName, "$1 $2")
        // 1. Combine filename + caption (caption fields override ambiguous tokens).
        val combined = "$name\n$caption"
        val scanText = "$combined\n$infoText"

        // 2. Extract structured tokens from the WHOLE scan text.
        var season: Int? = null
        var episode: Int? = null
        var episodeEnd: Int? = null
        var isSpecial = false

        SEASON_EPISODE.find(scanText)?.let { m ->
            season = m.groupValues[1].toIntOrNull()
            episode = m.groupValues[2].toIntOrNull()
            // multi-episode range right after (S01E02-E04)
            val after = scanText.substring(m.range.last + 1)
            EPISODE_RANGE.find(after)?.let { r ->
                val e2 = r.groupValues[1].toIntOrNull()
                if (e2 != null && e2 > (episode ?: 0)) episodeEnd = e2
            }
        }
        if (season == null && episode == null) {
            // "S2 13" style (no E marker) — only when nothing else matched.
            SEASON_EPISODE_SPACE.find(scanText)?.let { m ->
                season = m.groupValues[1].toIntOrNull()
                episode = m.groupValues[2].toIntOrNull()
            }
        }
        if (episode == null) {
            EPISODE_ONLY.find(scanText)?.let { m ->
                episode = m.groupValues[1].toIntOrNull()
                val after = scanText.substring(m.range.last + 1)
                EPISODE_RANGE.find(after)?.let { r ->
                    val e2 = r.groupValues[1].toIntOrNull()
                    if (e2 != null && e2 > (episode ?: 0)) episodeEnd = e2
                }
            }
        }
        if (season == null && !SPECIAL_TOKEN.containsMatchIn(scanText)) {
            // Standalone S-marker OUTSIDE an SxxExx match (bracket "[09 - Title S08]").
            SEASON_ONLY.findAll(scanText).forEach { m ->
                val s = m.groupValues[1].toIntOrNull() ?: return@forEach
                val inside = SEASON_EPISODE.find(scanText)?.range?.contains(m.range.first) == true
                if (!inside) { season = s; return@forEach }
            }
        }
        if (SPECIAL_TOKEN.containsMatchIn(scanText)) {
            isSpecial = true
            season = 0
        }
        // Context header from the channel info text ABOVE the file: "SEASON 03"
        // overrides only when the filename itself carries no explicit season.
        if (season == null && infoText.isNotBlank()) {
            SEASON_HEADER.find(infoText)?.let { season = it.groupValues[1].toIntOrNull() }
        }
        // v1.1.18: the uploader's season/quality MARKER line (sticker-or-text
        // format) — the last resort when neither the filename nor the info text
        // names a season.
        if (season == null && seasonHint != null) season = seasonHint
        if (infoText.isNotBlank() && SPECIAL_HEADER.containsMatchIn(infoText) &&
            SEASON_HEADER.find(infoText) == null && season == null
        ) {
            isSpecial = true; season = 0
        }

        val part = PART_TOKEN.find(scanText)?.groupValues?.get(1)?.toIntOrNull()
        val resolution = RESOLUTION.find(scanText)?.groupValues?.get(1)?.lowercase()
            ?.replace("uhd", "2160p")
        val source = SOURCE_TAG.find(scanText)?.groupValues?.get(1)?.let { cleanTag(it) }
        val codec = CODEC_TAG.find(scanText)?.groupValues?.get(1)?.let { cleanTag(it) }
        val audioTags = AUDIO_TAG.findAll(scanText).map { cleanTag(it.groupValues[1]) }.distinct().toList()
        val subTags = SUBS_TAG.findAll(scanText).map { cleanTag(it.groupValues[1]) }.distinct().toList()
        val releaseTags = DOMAIN.findAll(scanText).map { it.value.lowercase() }.distinct().toList()
        val alias = AKA_ALIAS.find(scanText)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

        // 3. Title = what remains after every structural token is removed.
        // The FILENAME is the title authority (captions usually repeat the release
        // name plus emoji noise); structured caption fields were consumed above.
        var title = name
        BRACKETS.findAll(title).forEach { bracketText ->
            // Keep bracket content only if it holds no structural token.
            if (SEASON_EPISODE.containsMatchIn(bracketText.value) ||
                SEASON_ONLY.containsMatchIn(bracketText.value) ||
                YEAR_TOKEN.containsMatchIn(bracketText.value)
            ) title = title.replace(bracketText.value, " ")
        }
        listOf(
            SEASON_EPISODE, SEASON_EPISODE_SPACE, EPISODE_ONLY, SEASON_ONLY,
            PART_TOKEN, RESOLUTION, SOURCE_TAG, CODEC_TAG, AUDIO_TAG, SUBS_TAG,
            DOMAIN, AKA_ALIAS, SPECIAL_TOKEN
        ).forEach { rx -> title = rx.replace(title, " ") }
        // Year: strip from the title but remember it (movies).
        val year = YEAR_TOKEN.findAll(title).mapNotNull { it.groupValues[1].toIntOrNull() }
            .toList().lastOrNull()
        title = YEAR_TOKEN.replace(title, " ")
        title = CONTAINER_TAG.replace(title, " ")
        title = SEPARATORS.replace(title, " ")

        val normTitle = normalizeTitle(title)
        if (normTitle.isBlank()) {
            // Completely unparseable → fall back to the raw name's words so the
            // item at least keeps a stable identity (never "unknown folder 7").
            val fallback = normalizeTitle(name)
            if (fallback.isBlank()) return null
            return Meta(
                Kind.MOVIE, titleCase(fallback), fallback, year, null, episode, episodeEnd,
                part, resolution, source, codec, audioTags, subTags, releaseTags, alias, isSpecial
            )
        }
        val kind = if (episode != null || season != null || part != null) Kind.SERIES
        else Kind.MOVIE
        return Meta(
            kind = kind,
            displayTitle = titleCase(normTitle),
            normTitle = normTitle,
            year = year,
            season = season,
            episode = episode,
            episodeEnd = episodeEnd,
            part = part,
            resolution = resolution,
            source = source,
            codec = codec,
            audioTags = audioTags,
            subTags = subTags,
            releaseTags = releaseTags,
            alias = alias,
            isSpecial = isSpecial
        )
    }

    private fun cleanTag(raw: String) =
        raw.lowercase().replace(SEPARATORS, " ").trim()

    /** Title-case a normalized key for display ("dragon ball z" → "Dragon Ball Z"). */
    fun titleCase(norm: String): String =
        norm.split(" ").joinToString(" ") { w ->
            w.replaceFirstChar { it.uppercase() }
        }

    /**
     * Season hint from a channel TEXT message ("SEASON 07", "S2", "सीज़न 3",
     * "Special Season" → 0). Null when the text announces nothing.
     */
    fun seasonHintFromText(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        SEASON_HEADER.find(text)?.let { return it.groupValues[1].toIntOrNull() }
        SEASON_ONLY.find(text)?.let { return it.groupValues[1].toIntOrNull() }
        if (SPECIAL_HEADER.containsMatchIn(text)) return 0
        return null
    }

    /** Language / subtitle badges announced by a context text ("Dual Audio", …). */
    fun languageBadges(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return (AUDIO_TAG.findAll(text).map { cleanTag(it.groupValues[1]) } +
            SUBS_TAG.findAll(text).map { cleanTag(it.groupValues[1]) })
            .distinct().take(4).toList()
    }

    /** Resolution rank for variant sorting: 2160p best … unknown worst. */
    fun resolutionRank(res: String?): Int = when (res?.lowercase()) {
        "2160p", "4k" -> 6
        "1440p" -> 5
        "1080p" -> 4
        "720p" -> 3
        "576p" -> 2
        "480p" -> 1
        "360p", "240p" -> 0
        else -> -1
    }
}
