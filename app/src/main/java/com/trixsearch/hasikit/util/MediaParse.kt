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
        val isSpecial: Boolean,
        /**
         * v1.1.21: the file is an ARCHIVE (.zip / .rar / .7z / .z01…) — not a
         * playable video. Archives still GROUP with their movie (the maintainer
         * wants them listed in the folder so people can download them) but the
         * UI renders them as exception rows, and their ".part1/.part2" splits
         * never turn the movie into a series.
         */
        val isArchive: Boolean = false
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
    /** v1.1.20: the SPOKEN form — "Season 2" / "सीज़न 3" / "season-02". */
    private val SEASON_WORD = Regex("""(?i)\b(?:season|सीज़न|सीजन)[\s._-]*(\d{1,2})\b""")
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
    private val RESOLUTION = Regex("""(?i)\b(2160p|1440p|1080p|720p|576p|540p|480p|432p|360p|240p|4k|uhd)\b""")
    private val SOURCE_TAG = Regex(
        """(?i)\b(web[\s._-]?dl|web[\s._-]?rip|hd[\s._-]?rip|blu[\s._-]?ray|br[\s._-]?rip|bd[\s._-]?rip|\bbd\b|\bhq\b|\bnf\b|ds4k|amzn|dsnp|hotstar|jeeo|mmax|\bhd\b|web[\s._-]?h?d?)\b"""
    )
    private val CODEC_TAG = Regex("""(?i)\b(x265|x264|h[\s._-]?26[45]|hevc|avc|10bit|8bit|xvid|divx|av1)\b""")
    private val AUDIO_TAG = Regex("""(?i)\b(dual[\s._-]?audio|multi[\s._-]?audio|multi[\s._-]?lang(?:uage)?s?|hindi|english|telugu|tamil|kannada|malayalam|marathi|punjabi|bengali|japanese|korean|chinese|spanish|french|german|original|hin|tel|tam|kan|mal|mar|ben|pun|guj|eng|jap|kor|chi|spa|fre|ger|mlym|hi|ta|te)\b""")
    private val SUBS_TAG = Regex("""(?i)\b(e[\s._-]?subs?|with[\s._-]?subs?|without[\s._-]?subs?|no[\s._-]?subs?|unsubbed|subbed|original[\s._-]?language|softcoded|hardcoded)\b""")
    /**
     * v1.1.19 (real-world release names): audio codec + channel tags that survive
     * the old strip — "DDP5.1", "AAC 5.1", "2.0", "DD" — and bitrate/size hints
     * ("640Kbps", "450MB"). Without these, "A.Cure.For.Wellness.2016.1080p.NF.
     * WEB-DL.DDP5.1.AV1-Saon" kept "ddp5 1" inside the title and became its own
     * folder away from the other "A Cure for Wellness" uploads.
     */
    private val AUDIO_CODEC_TAG = Regex(
        """(?i)\b(ddp?|eac3|ac3|aac|opus|flac|dts|truehd|dd)([\s._-]?\d([._]\d)?)?\b"""
    )
    /** Channel configurations ("5 1", "2 0" after separator normalization). */
    private val CHANNEL_TAG = Regex("""\b\d[\s._-]\d\b""")
    /** Bitrates / sizes: 192Kbps, 640Kbps, 450MB, 1.4GB. */
    private val SIZE_TAG = Regex("""(?i)\b\d+([.,\s._-]\d+)?\s?(kbps|mbps|mb|gb|kb)\b""")
    /** Release-group handles: "@RickyChannel …", "@I_M_D_B_…". */
    private val HANDLE_TAG = Regex("""(?i)(?:^|\s)@[\w.-]+""")
    /** Domains: anything.tld — downloadhub.net, rowdy.net … */
    private val DOMAIN = Regex(
        """(?i)\b[a-z0-9][\w-]{1,30}\.(?:net|com|in|org|xyz|site|cool|live|to|me|io|cc|tv|online|club|shop|store|icu|wiki|fun|pw|link|zone|space|cyou|sbs|boo|mom|pro|new|app|dev|movies|movie|film|hd|watch)\b(?:\.\w+)?"""
    )
    /** Container/extension tokens inside release names ("pushpa 720p mkv 2019"). */
    private val CONTAINER_TAG = Regex("""(?i)\b(mkv|mp4|avi|mov|webm|flv|wmv|mpg|mpeg|m4v|3gp|mk3d|ts)\b""")
    private val SEPARATORS = Regex("""[\s._\-–—+|]+""")
    /**
     * v1.1.19: ALL bracket groups are release tags, and a word GLUED to the
     * closing bracket is part of the tag too — "[ARRoW]PSA" must leave nothing
     * behind (the old pattern left "PSA" in the title, splitting that upload
     * from its "A Cure for Wellness" siblings).
     */
    private val BRACKETS = Regex("""[\[\{\(][^\]\}\)]*[\]\}\)][\w™©®.-]*""")
    /** A TRAILING unclosed group — "[MS] Show (2026) Hindi HDRip 720p (DD.mkv". */
    private val UNCLOSED_TRAILING_GROUP = Regex("""[\[\{\(][^\]\}\)]*$""")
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

    /**
     * v1.1.21: Unicode SMALL CAPITALS (the "[ᴍᴀ™]" release tags) fold to plain
     * lowercase letters so they normalize away with the rest of the tag noise.
     */
    private val SMALL_CAPS = mapOf(
        'ᴀ' to 'a', 'ʙ' to 'b', 'ᴄ' to 'c', 'ᴅ' to 'd', 'ᴇ' to 'e', 'ꜰ' to 'f',
        'ɢ' to 'g', 'ʜ' to 'h', 'ɪ' to 'i', 'ᴊ' to 'j', 'ᴋ' to 'k', 'ʟ' to 'l',
        'ᴍ' to 'm', 'ɴ' to 'n', 'ᴏ' to 'o', 'ᴘ' to 'p', 'ʀ' to 'r', 'ꜱ' to 's',
        'ᴛ' to 't', 'ᴜ' to 'u', 'ᴠ' to 'v', 'ᴡ' to 'w', 'ʏ' to 'y', 'ᴢ' to 'z'
    )

    /** Transliterate Devanagari to a rough Latin phonetic form; identity keys share it. */
    fun transliterate(raw: String): String = buildString {
        raw.forEach { c ->
            when {
                c in DEVANAGARI_MAP -> append(DEVANAGARI_MAP.getValue(c))
                c.code in 0x0900..0x097F -> append(' ') // un-mapped Devanagari → space
                c in SMALL_CAPS -> append(SMALL_CAPS.getValue(c))
                // v1.1.21: Cherokee letters (upper U+13A0-13FD and the lowercase
                // forms Kotlin's lowercase() emits, U+AB70-ABBF) are decorative
                // channel tags ("ᏔᏔᎷ_"), never title words — drop them.
                c.code in 0x13A0..0x13FD || c.code in 0xAB70..0xABBF -> append(' ')
                else -> append(c)
            }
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
        "the", "a", "an", "and", "of", "full", "movie", "video", "complete", "all",
        // v1.1.21 (Vikramadithyan suite): "Sample_of_@MM_Linkz_…" preview files.
        "sample"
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
        // v1.1.21: archives are detected from the EXTENSION — before
        // substringBeforeLast('.') eats it ("…ESubs.part2.rar" → "rar").
        val isArchive = ARCHIVE_EXTENSION.containsMatchIn(fileName.substringAfterLast('.', "").lowercase())
        val rawName = fileName.substringBeforeLast('.').trim()
        if (rawName.isBlank()) return null
        val key = cacheKey(rawName, caption.orEmpty(), infoText.orEmpty(), seasonHint, isArchive)
        metaCache[key]?.let { return it.orElse(null) }
        val meta = parseUncached(rawName, caption.orEmpty(), infoText.orEmpty(), seasonHint, isArchive)
        metaCache[key] = Optional.ofNullable(meta)
        return meta
    }

    private fun cacheKey(fileName: String, caption: String, infoText: String, seasonHint: Int?, isArchive: Boolean): String =
        "$fileName\u0000$caption\u0000$infoText\u0000${seasonHint ?: '-'}\u0000$isArchive"

    private fun parseUncached(rawName: String, caption: String, infoText: String, seasonHint: Int? = null, isArchive: Boolean = false): Meta? {
        // v1.1.18: split glued years FIRST ("Pushpa2020" → "Pushpa 2020") so the
        // title/year extraction below sees the same tokens as the spaced spelling.
        // v1.1.19 (real-world names): separators normalize to spaces BEFORE any
        // token matching — the token regexes use \b boundaries and "_" is a word
        // character, so "Parivarik_ManuRanjan_2026_720p_HEVC" used to keep
        // "2026", "720p" and "hevc" INSIDE the title and never matched its
        // spaced twin "[MS] Parivarik ManuRanjan (2026) Hindi HDRip 720p".
        // DOMAIN runs BEFORE separator normalization — it needs the dots
        // ("downloadhub.net" would otherwise survive as the words "downloadhub net").
        var name = GLUED_YEAR.replace(rawName, "$1 $2")
        name = DOMAIN.replace(name, " ")
        name = SEPARATORS.replace(name, " ")
        // 1. Combine filename + caption (caption fields override ambiguous tokens).
        val combined = "$name\n$caption"
        val scanText = "$combined\n$infoText"

        // 2. Extract structured tokens from the WHOLE scan text.
        var season: Int? = null
        var episode: Int? = null
        var episodeEnd: Int? = null
        var isSpecial = false
        // v1.1.21: archives take a dedicated path — the same token stripping as
        // normal files (so the title comes out clean) but with ALL episode /
        // season / part semantics skipped: a ".part2.rar" is NOT episode 2.
        // The extension itself was consumed by parse(), so the archive flag
        // arrives as a parameter.
        if (isArchive) {
            val norm = normalizeTitle(cleanTitleForArchive(rawName))
            if (norm.isBlank()) return null
            return Meta(
                kind = Kind.MOVIE,
                displayTitle = titleCase(norm),
                normTitle = norm,
                year = YEAR_TOKEN.findAll(rawName).mapNotNull { it.groupValues[1].toIntOrNull() }.toList().lastOrNull(),
                season = null, episode = null, episodeEnd = null, part = null,
                resolution = RESOLUTION.find(rawName)?.groupValues?.get(1)?.lowercase()?.replace("uhd", "2160p"),
                source = SOURCE_TAG.find(rawName)?.groupValues?.get(1)?.let { cleanTag(it) },
                codec = CODEC_TAG.find(rawName)?.groupValues?.get(1)?.let { cleanTag(it) },
                audioTags = AUDIO_TAG.findAll(rawName).map { cleanTag(it.groupValues[1]) }.distinct().toList(),
                subTags = SUBS_TAG.findAll(rawName).map { cleanTag(it.groupValues[1]) }.distinct().toList(),
                releaseTags = DOMAIN.findAll(rawName).map { it.value.lowercase() }.distinct().toList(),
                alias = null,
                isSpecial = false,
                isArchive = true
            )
        }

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
        // v1.1.20: "season 2 episode 1" — the spoken season word sets the season
        // when no S-marker did.
        if (season == null) {
            SEASON_WORD.find(scanText)?.let { season = it.groupValues[1].toIntOrNull() }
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
        //
        // v1.1.19 (real-world release names — the user's actual channel files):
        //  - ALL bracket groups go — "[MS]", "[@RowdyStudios]", "[4K]", "(DD",
        //    "[ARRoW]PSA", "[YTS.AG]" are release tags, never title words. The old
        //    rule kept any bracket without a season/year inside, so "[MS] Parivarik
        //    ManuRanjan" normalized to "ms parivarik manuranjan" and split from its
        //    spaced twin. A trailing UNCLOSED group (truncated "(DD.mkv") goes too.
        //  - @handles ("@RickyChannel", "@I_M_D_B_") and audio-codec/channel/size
        //    tags ("DDP5.1", "AAC 5.1", "450MB") are stripped as well.
        var title = name
        // v1.1.19: the year is captured from the PRE-BRACKET name — release names
        // put it in brackets ("Movie Name (2026)"), and the bracket strip below
        // used to delete it before the extraction ever saw it.
        val year = YEAR_TOKEN.findAll(name).mapNotNull { it.groupValues[1].toIntOrNull() }
            .toList().lastOrNull()
        title = BRACKETS.replace(title, " ")
        title = UNCLOSED_TRAILING_GROUP.replace(title, " ")
        listOf(
            SEASON_EPISODE, SEASON_EPISODE_SPACE, EPISODE_ONLY, SEASON_ONLY, SEASON_WORD,
            PART_TOKEN, RESOLUTION, SOURCE_TAG, CODEC_TAG, AUDIO_TAG, SUBS_TAG,
            AUDIO_CODEC_TAG, CHANNEL_TAG, SIZE_TAG, HANDLE_TAG,
            DOMAIN, AKA_ALIAS, SPECIAL_TOKEN
        ).forEach { rx -> title = rx.replace(title, " ") }
        title = YEAR_TOKEN.replace(title, " ")
        title = CONTAINER_TAG.replace(title, " ")
        title = SEPARATORS.replace(title, " ")

        // v1.1.19: abbreviation prefix — "AOT Aakasamlo Oka Tara": "AOT" is the
        // initials of the following words. Dropping it merges the file with its
        // full-name siblings (the exact real-world report).
        title = dropAbbreviationPrefix(title.trim())

        // v1.1.19: stray single letters — "@I_M_D_B_A_Cure_for_Wellness" leaves
        // "i m d b" behind; with ≥2 real words present they are junk, not title.
        title = dropSingleLetterNoise(title)

        // v1.1.19 (the "Uncle From Another World" case): when the FILE NAME is a
        // generic placeholder ("vid S1E1.mkv") but the CAPTION names the real
        // title, the caption becomes the identity — the uploader's own format
        // from the user's report. Season/episode stay from the scan text.
        val titleFromName = normalizeTitle(title)
        var normTitle = when {
            titleFromName.isNotBlank() && titleFromName !in GENERIC_FILE_TITLES -> titleFromName
            else -> captionTitleFrom(caption) ?: titleFromName
        }
        var displayTitle: String? = null
        var effectiveYear = year

        // v1.1.20 (the uploader's TITLE MESSAGE, "टाइटल मैसेज"): the info text
        // above the file names the REAL title of the whole upload block and
        // often lists the ALTERNATE spellings the files actually use —
        //   "Panchayat(2026) / punchayat / punchaayat / panchayut / info…"
        // A file whose own name is one of those spellings (or a generic
        // "vid.mkv") becomes the canonical title, so every spelling of ONE
        // upload lands in the SAME folder. A file whose name is clearly a
        // DIFFERENT title keeps its own identity (nothing is force-renamed).
        val block = TitleMessage.parse(infoText)
        if (block != null && normTitle != block.canonicalNorm) {
            val fileIsGeneric = normTitle.isBlank() || normTitle in GENERIC_FILE_TITLES
            val fileMatchesBlock = normTitle in block.allKeys ||
                block.allKeys.any { TitleMessage.titlesAreClose(normTitle, it) }
            if (fileIsGeneric || fileMatchesBlock) {
                normTitle = block.canonicalNorm
                displayTitle = block.canonicalTitle
                if (effectiveYear == null) effectiveYear = block.year
            }
        }

        if (normTitle.isBlank()) {
            // Completely unparseable → fall back to the raw name's words so the
            // item at least keeps a stable identity (never "unknown folder 7").
            val fallback = normalizeTitle(name)
            if (fallback.isBlank()) return null
            return Meta(
                Kind.MOVIE, titleCase(fallback), fallback, effectiveYear, null, episode, episodeEnd,
                part, resolution, source, codec, audioTags, subTags, releaseTags, alias, isSpecial, false
            )
        }
        val kind = if (episode != null || season != null || part != null) Kind.SERIES
        else Kind.MOVIE
        return Meta(
            kind = kind,
            displayTitle = displayTitle ?: titleCase(normTitle),
            normTitle = normTitle,
            year = effectiveYear,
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
            isSpecial = isSpecial,
            isArchive = false
        )
    }

    /** v1.1.21: archive containers — exception rows, downloadable, not playable. */
    private val ARCHIVE_EXTENSION = Regex("""^(zip|rar|7z|z\d{2}|tar|gz|tgz|iso)$""")

    /**
     * v1.1.21: the title extraction for ARCHIVE files — the same strip pipeline
     * the normal path runs (brackets, release tokens, handles, noise), minus
     * episode/season semantics. "Vikramadithyan 2014 720p BDRip DTS
     * ESubs.part2.rar" becomes "vikramadithyan 2014".
     */
    private fun cleanTitleForArchive(rawName: String): String {
        var name = GLUED_YEAR.replace(rawName, "$1 $2")
        name = DOMAIN.replace(name, " ")
        name = SEPARATORS.replace(name, " ")
        var title = name
        title = BRACKETS.replace(title, " ")
        title = UNCLOSED_TRAILING_GROUP.replace(title, " ")
        listOf(
            PART_TOKEN, RESOLUTION, SOURCE_TAG, CODEC_TAG, AUDIO_TAG, SUBS_TAG,
            AUDIO_CODEC_TAG, CHANNEL_TAG, SIZE_TAG, HANDLE_TAG, DOMAIN, AKA_ALIAS,
            SPECIAL_TOKEN, SEASON_WORD
        ).forEach { rx -> title = rx.replace(title, " ") }
        title = YEAR_TOKEN.replace(title, " ")
        title = CONTAINER_TAG.replace(title, " ")
        title = SEPARATORS.replace(title, " ")
        return title.trim()
    }

    /** v1.1.19: placeholder file names whose real title lives in the caption. */
    private val GENERIC_FILE_TITLES = setOf(
        "vid", "video", "file", "movie", "film", "unnamed", "untitled",
        "new", "video 1", "document", "doc"
    )

    /**
     * v1.1.19: extract a series/movie title from a CAPTION ("Uncle From Another
     * World Episode 1" → "uncle from another world"). Strips episode/season/tags
     * the same way the filename path does; needs ≥2 words to count.
     */
    private fun captionTitleFrom(caption: String): String? {
        if (caption.isBlank()) return null
        var t = BRACKETS.replace(caption, " ")
        listOf(
            SEASON_EPISODE, SEASON_EPISODE_SPACE, EPISODE_ONLY, SEASON_ONLY, SEASON_WORD,
            PART_TOKEN, RESOLUTION, SOURCE_TAG, CODEC_TAG, AUDIO_TAG, SUBS_TAG,
            AUDIO_CODEC_TAG, CHANNEL_TAG, SIZE_TAG, HANDLE_TAG, DOMAIN,
            SPECIAL_TOKEN
        ).forEach { rx -> t = rx.replace(t, " ") }
        t = YEAR_TOKEN.replace(t, " ")
        t = CONTAINER_TAG.replace(t, " ")
        t = SEPARATORS.replace(t, " ")
        val norm = dropSingleLetterNoise(dropAbbreviationPrefix(t.trim()))
            .let { normalizeTitle(it) }
        return norm.takeIf { it.split(" ").size >= 2 }
    }

    private fun cleanTag(raw: String) =
        raw.lowercase().replace(SEPARATORS, " ").trim()

    /**
     * v1.1.19: "AOT Aakasamlo Oka Tara" — when the first word (2–5 letters) is the
     * INITIALS of the next 2–4 words, it is an abbreviation of the title, not part
     * of it. Drop it so the file joins its full-name siblings in ONE folder.
     */
    private fun dropAbbreviationPrefix(title: String): String {
        val words = title.split(" ").filter { it.isNotBlank() }
        if (words.size < 3) return title
        val first = words.first()
        if (first.length !in 2..5) return title
        val initials = words.drop(1).take(4)
            .mapNotNull { it.firstOrNull()?.lowercaseChar() }
            .joinToString("")
        return if (initials.length >= 2 && first.equals(initials, ignoreCase = true)) {
            words.drop(1).joinToString(" ")
        } else title
    }

    /**
     * v1.1.19: "@I_M_D_B_…" leaves stray single letters ("i m d b") in the title.
     * Only a RUN of ≥2 CONSECUTIVE single letters is treated as noise — an
     * isolated "Z" is a real title word ("Dragon Ball Z", kept since v1.1.16),
     * and "I Robot" is all short words with no run.
     */
    private fun dropSingleLetterNoise(title: String): String {
        val words = title.split(" ").filter { it.isNotBlank() }
        if (words.size < 3) return title
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            if (words[i].length == 1) {
                // Measure the run of consecutive single letters.
                var j = i
                while (j < words.size && words[j].length == 1) j++
                if (j - i >= 2) {
                    i = j // junk run ("i m d b") — skip it
                    continue
                }
            }
            out.add(words[i])
            i++
        }
        return if (out.isEmpty()) title else out.joinToString(" ")
    }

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

    /**
     * v1.1.20 — ONE audio-language name per language. Release names mix full and
     * abbreviated spellings ("hindi"/"hin", "telugu"/"tel", "tamil"/"tam") — the
     * folder language filter showed them as DIFFERENT languages. Every known
     * abbreviation folds onto its full name (lowercase); unknown tags pass
     * through lowercased as-is.
     */
    private val LANGUAGE_ALIASES = mapOf(
        "hin" to "hindi", "hi" to "hindi",
        "eng" to "english", "en" to "english",
        "tel" to "telugu", "te" to "telugu",
        "tam" to "tamil", "ta" to "tamil",
        "kan" to "kannada", "kn" to "kannada",
        "mal" to "malayalam", "ml" to "malayalam",
        "mar" to "marathi", "mr" to "marathi",
        "ben" to "bengali", "bn" to "bengali",
        "pun" to "punjabi", "pa" to "punjabi",
        "guj" to "gujarati", "gu" to "gujarati",
        "jap" to "japanese", "jp" to "japanese",
        "kor" to "korean", "ko" to "korean",
        "chi" to "chinese", "zh" to "chinese",
        "spa" to "spanish", "fre" to "french", "ger" to "german",
        "urdu" to "urdu", "ori" to "odia"
    )

    /** "hin"/"Hindi" → "hindi" — one canonical key per audio language. */
    fun canonicalLanguage(tag: String): String {
        val lower = tag.trim().lowercase()
        return LANGUAGE_ALIASES[lower] ?: lower
    }
}
