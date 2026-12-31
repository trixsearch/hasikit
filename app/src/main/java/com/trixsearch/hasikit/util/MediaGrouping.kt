package com.trixsearch.hasikit.util

/**
 * v1.1.16 — the LOGICAL grouping engine (समूह Samuh v2 + नवीन Naveen Preview).
 *
 * One engine, two consumers (DRY):
 *  - समूह (Samuh) folders in the search results / Home lists / gallery view
 *  - the नवीन प्रीव्यू (Naveen Preview) carousel on Home
 *
 * Model (user spec):
 *  - MOVIE  folder  = normalized title + year  (quality variants inside)
 *  - SERIES folder  = normalized title         (season subfolders → episodes →
 *    quality variants; season 0 = Special Season; no-season files live under a
 *    plain "Episodes" bucket)
 *  - FRANCHISE folder = several series whose titles extend a common base
 *    ("Dragon Ball" ⊃ "Dragon Ball Z", "Dragon Ball Super") — a folder of series
 *    folders, exactly the Dragon Ball example.
 *
 * Identity NEVER includes quality/source/codec/audio/subtitles/domain/release
 * group — those are variant attributes (see MediaParse).
 *
 * Pure Kotlin (no Android imports) so it is unit-testable on the JVM.
 */
object MediaGrouping {

    enum class FolderKind { MOVIE, SERIES, FRANCHISE }

    /** One item paired with its parsed metadata. */
    data class Parsed<T>(val item: T, val meta: MediaParse.Meta)

    /** One episode (or episode-less item) and its quality variants, best first. */
    data class EpisodeGroup<T>(
        val season: Int?,
        val episode: Int?,
        val episodeEnd: Int?,
        val part: Int?,
        val metas: List<MediaParse.Meta>,
        val items: List<T>
    ) {
        val label: String
            get() = when {
                episode != null && episodeEnd != null -> "E%02d–E%02d".format(episode, episodeEnd)
                episode != null && part != null -> "E%02d (Part $part)".format(episode)
                episode != null -> "E%02d".format(episode)
                part != null -> "Part $part"
                else -> ""
            }
    }

    /** A season bucket (0 = Special Season, null = no season marker). */
    data class SeasonGroup<T>(
        val season: Int?,
        val episodes: List<EpisodeGroup<T>>
    ) {
        val episodeCount: Int get() = episodes.size
    }

    /** One series inside a (franchise) folder. */
    data class SeriesInfo<T>(
        val title: String,
        val seasons: List<SeasonGroup<T>>,
        val itemCount: Int
    ) {
        val seasonCount: Int get() = seasons.size
    }

    sealed interface Entry<T> {
        data class Single<T>(val item: T) : Entry<T>
        data class Folder<T>(
            val key: String,
            val kind: FolderKind,
            val displayTitle: String,
            val year: Int?,
            /** Flat list of every member video (for Download-all / total size). */
            val items: List<T>,
            /** SERIES: itself; FRANCHISE: every sub-series (Dragon Ball Z, Super…). */
            val series: List<SeriesInfo<T>>,
            /** Latest Telegram upload timestamp among members (carousel ranking). */
            val latestUpload: Int,
            val totalSize: Long,
            /** Member carrying the best Telegram thumbnail (poster fallback). */
            val posterItem: T?,
            /** IMDb link from a member's info text (movie folder posters). */
            val imdbUrl: String?,
            /**
             * v1.1.20: the uploader's title message carried by the members — the
             * folder hero / long-press card render its structured details.
             */
            val infoText: String?,
            /**
             * v1.1.20: the members' year span ("2023-25", "1999-2005", "2026") —
             * a series' seasons can run across years.
             */
            val yearRange: String?,
            /** Badges: resolutions + Dual Audio / With Subs / Special Season … */
            val badges: List<String>
        ) : Entry<T> {
            val fileCount: Int get() = items.size
        }
    }

    /** Field accessors for one item, implemented by the caller (Video, etc.). */
    interface Inputs<T> {
        /** Raw file name (falls back to title when the file name is blank). */
        fun nameOf(item: T): String
        fun captionOf(item: T): String?
        fun infoTextOf(item: T): String?
        fun infoUrlOf(item: T): String?
        fun uploadDateOf(item: T): Int
        fun sizeOf(item: T): Long
        fun hasThumbnail(item: T): Boolean
        /**
         * v1.1.18 (sticker/mark format): the uploader's SEASON marker line above
         * the file ("<line sticker> / info / SEASON 1 sticker-or-text / files") —
         * parsed by [MediaParse.seasonHintFromText] at the repository layer and
         * used ONLY when the file name itself carries no season token. Default
         * null keeps every existing call site unchanged.
         */
        fun seasonHintOf(item: T): Int? = null
    }

    /**
     * Groups [items] (original order preserved) into logical entries.
     * A movie/series identity with only ONE member stays a plain Single row;
     * identities with ≥2 members become folders.
     */
    fun <T> group(items: List<T>, inputs: Inputs<T>): List<Entry<T>> {
        if (items.size < 2) return items.map { Entry.Single(it) }

        val parsed = items.mapNotNull { item ->
            MediaParse.parse(
                inputs.nameOf(item), inputs.captionOf(item), inputs.infoTextOf(item),
                inputs.seasonHintOf(item)
            )?.let { Parsed(item, it) }
        }

        // ── buckets by identity ────────────────────────────────────────────────
        // v1.1.16 spec: movie identity = title + year, BUT a variant without a
        // year ("pushpa 1080p downloadhub.net") belongs to the SAME movie as
        // "pushpa 2019" — so movies bucket by TITLE first and only split into
        // separate folders when the title really carries ≥2 DISTINCT years.
        // Year-less members join the largest year group (ties → newest year).
        val moviesByTitle = LinkedHashMap<String, MutableList<Parsed<T>>>()
        val series = LinkedHashMap<String, MutableList<Parsed<T>>>()
        parsed.forEach { p ->
            when (p.meta.kind) {
                MediaParse.Kind.MOVIE ->
                    moviesByTitle.getOrPut(p.meta.normTitle) { mutableListOf() }.add(p)
                MediaParse.Kind.SERIES ->
                    series.getOrPut("series|${p.meta.normTitle}") { mutableListOf() }.add(p)
            }
        }

        // ── v1.1.19: the SUPER-FOLDER merge (real-world release names) ─────────
        // Even after the v1.1.19 parser upgrades, some release variants keep a
        // stray tag word in the title — "@RickyChannel A.Cure.For.Wellness…",
        // "…WEB-DL.DDP5.1.AV1-Saon", "…ESubs ~ EFX" — or split one name across
        // dots ("Aakasam.Lo.Oka.Tara" vs "Aakasamlo Oka Tara"). Same movie,
        // different strings.
        // TWO merge rules, BOTH requiring the buckets to carry the SAME explicit
        // year on every member (a year-less or mismatched pair NEVER merges —
        // that is what keeps "Pushpa" (2021) away from "Pushpa 2" (2024) and
        // "Dragon Ball" away from "Dragon Ball Super: Broly"):
        //  1. CONCAT equality — titles identical once spaces are removed
        //     ("aakasamlo oka tara" ≡ "aakasam lo oka tara").
        //  2. Word-set SUBSET — one title's words fully contain the other's
        //     ("cure for wellness" ⊂ "cure for wellness efx"); the smaller side
        //     needs ≥2 words.
        // Union-find clusters them; the CANONICAL name of a cluster is the title
        // carried by the MOST members (tie → shorter), so one weird "@handle"
        // upload never renames the whole movie folder.
        // v1.1.21 PERF + the Vikramadithyan suite: the merge pass runs per
        // YEAR-SIGNATURE bucket (merges are only legal within one explicit
        // year anyway), so a 500-file catalog with 200 titles costs a few
        // dozen pairwise comparisons per year instead of 200^2 across
        // everything — the main reason grouping felt slow on low-end phones.
        // Accuracy comes from the MERGE KEY: release-noise words (no-vowel
        // junk like "MBRHDRG"/"CPTN5DW", "YTS", leading handle letters,
        // trailing "_0" digits) are dropped BEFORE comparing, so
        // "@MM_New Vikramadithyan[2014][Mlym][DVDRip]MBRHDRG]" meets its
        // siblings at the same key instead of needing fuzzy rescue.
        run {
            val keys = moviesByTitle.keys.toList()
            if (keys.size >= 2) {
                val parent = IntArray(keys.size) { it }
                fun find(x: Int): Int {
                    var r = x
                    while (parent[r] != r) r = parent[r]
                    return r
                }
                fun union(i: Int, j: Int) { parent[find(i)] = find(j) }
                val mergeKeys = keys.map { mergeKeyOf(it) }
                // v1.1.21: the word sets used by the subset rule come from the
                // MERGE KEYS — "do us part yts yts" folds to {do, us, part} and
                // is then a clean subset of {do, us, part, bone}.
                val wordSets = mergeKeys.map { mk -> mk.split(" ").filter { w -> w.isNotBlank() }.toSet() }
                // "Every member states the same year" — the strict year signature.
                val yearSigs = keys.map { k ->
                    val ys = moviesByTitle[k]!!.mapNotNull { it.meta.year }.distinct()
                    if (ys.size == 1) ys.first() else null
                }
                // v1.1.21: bucket by year signature — the pairwise pass only
                // ever runs inside one bucket.
                val byYearSig = LinkedHashMap<Int?, MutableList<Int>>()
                keys.indices.forEach { i -> byYearSig.getOrPut(yearSigs[i]) { mutableListOf() }.add(i) }
                byYearSig.forEach { (sig, bucket) ->
                    // A missing/mixed year signature NEVER merges (the standing
                    // sequel guard: "Pushpa" 2021 vs "Pushpa 2" 2024 and every
                    // year-less upload stay apart).
                    if (sig == null || bucket.size < 2) return@forEach
                    for (bi in bucket.indices) {
                        for (bj in bi + 1 until bucket.size) {
                            val i = bucket[bi]; val j = bucket[bj]
                            val a = wordSets[i]; val b = wordSets[j]
                            val smaller = if (a.size <= b.size) a else b
                            val bigger = if (a.size <= b.size) b else a
                            // v1.1.21: ONE-word subsets merge too when the word
                            // is a long anchor (≥8 chars) and the other side is a
                            // short name ("DVDWORLD Vikramadithyan" — the
                            // channel-name prefix case).
                            val oneWordAnchor = smaller.size == 1 && smaller.first().length >= 8 && bigger.size <= 4
                            val subset = (smaller.size >= 2 || oneWordAnchor) && bigger.containsAll(smaller)
                            val sameKey = mergeKeys[i] == mergeKeys[j]
                            // v1.1.20: spelling-variant titles ("punchayat" vs
                            // "panchayat") merge too; sequels ("pushpa" vs
                            // "pushpa 2") are guarded inside titlesAreClose.
                            val close = TitleMessage.titlesAreClose(keys[i], keys[j])
                            if (subset || sameKey || close) union(i, j)
                        }
                    }
                }
                // cluster root -> member indexes (original order preserved)
                val clusters = LinkedHashMap<Int, MutableList<Int>>()
                keys.indices.forEach { clusters.getOrPut(find(it)) { mutableListOf() }.add(it) }
                val merged = LinkedHashMap<String, MutableList<Parsed<T>>>()
                clusters.values.forEach { members ->
                    if (members.size == 1) {
                        val k = keys[members.first()]
                        merged[k] = moviesByTitle[k]!!
                        return@forEach
                    }
                    // Canonical: most members carry it; tie → fewer words; then first.
                    val canonical = members.maxWithOrNull { x, y ->
                        val cx = moviesByTitle[keys[x]]!!.size
                        val cy = moviesByTitle[keys[y]]!!.size
                        when {
                            cx != cy -> cx - cy
                            wordSets[x].size != wordSets[y].size -> wordSets[y].size - wordSets[x].size
                            else -> y - x // earlier index wins
                        }
                    } ?: members.first()
                    val bucket = mutableListOf<Parsed<T>>()
                    members.forEach { bucket.addAll(moviesByTitle[keys[it]]!!) }
                    merged[keys[canonical]] = bucket
                }
                moviesByTitle.clear()
                moviesByTitle.putAll(merged)
            }
        }

        val movies = LinkedHashMap<String, MutableList<Parsed<T>>>()
        moviesByTitle.forEach { (title, members) ->
            val years = members.mapNotNull { it.meta.year }.distinct()
            if (years.size <= 1) {
                movies["movie|$title|${years.firstOrNull() ?: 0}"] = members
            } else {
                val byYear = members.filter { it.meta.year != null }
                    .groupBy { it.meta.year!! }
                // the largest year group wins; ties break to the NEWEST year
                val biggestYear = byYear.maxWithOrNull { a, b ->
                    when {
                        a.value.size != b.value.size -> a.value.size - b.value.size
                        else -> a.key - b.key
                    }
                }?.key ?: years.max()
                members.forEach { m ->
                    val y = m.meta.year ?: biggestYear
                    movies.getOrPut("movie|$title|$y") { mutableListOf() }.add(m)
                }
            }
        }

        // ── franchise nesting (Dragon Ball ⊃ Dragon Ball Z / Super) ───────────
        // v1.1.16: cluster series by their COMMON WORD-PREFIX — "dragon ball z"
        // and "dragon ball super" both live under the franchise "dragon ball"
        // even though no series is literally named "dragon ball" (the user's
        // exact example). Union-find over pairwise common prefixes; a cluster
        // of ≥2 titles becomes a FRANCHISE folder named by the cluster's LCP.
        val titles = series.keys.map { it.removePrefix("series|") }.distinct()
        val baseOf = mutableMapOf<String, String>() // title -> franchise base
        run {
            val parent = titles.associateWith { it }.toMutableMap()
            fun find(x: String): String {
                var root = x
                while (parent[root] != root) root = parent[root]!!
                return root
            }
            for (i in titles.indices) for (j in i + 1 until titles.size) {
                val a = titles[i]; val b = titles[j]
                if (commonWordPrefix(a, b) != null) {
                    parent[find(a)] = find(b)
                }
            }
            titles.groupBy { find(it) }.forEach { (_, cluster) ->
                if (cluster.size >= 2) {
                    val lcp = cluster.reduce { acc, t -> commonWordPrefix(acc, t) ?: acc }
                    cluster.forEach { baseOf[it] = lcp }
                }
            }
        }
        val franchiseGroups = titles.groupBy { baseOf[it] ?: it }

        // ── build folders ──────────────────────────────────────────────────────
        val folders = mutableListOf<Entry.Folder<T>>()
        movies.forEach { (key, members) ->
            if (members.size < 2) return@forEach
            folders += movieFolder(key, members, inputs)
        }
        franchiseGroups.forEach { (base, memberTitles) ->
            val memberKeys = memberTitles.map { "series|$it" }
            val alone = memberKeys.mapNotNull { series[it] }.filter { it.isNotEmpty() }
            if (alone.size == 1 && alone.first().size < 2) return@forEach
            if (memberTitles.size >= 2) {
                // Real franchise: ≥2 distinct series under one base.
                val members = memberKeys.flatMap { series[it].orEmpty() }
                if (members.size < 2) return@forEach
                val subSeries = memberTitles.sorted().mapNotNull { t ->
                    val m = series["series|$t"].orEmpty()
                    if (m.isEmpty()) null
                    else SeriesInfo(
                        title = m.first().meta.displayTitle,
                        seasons = buildSeasons(m),
                        itemCount = m.size
                    )
                }
                folders += Entry.Folder(
                    key = "franchise|$base",
                    kind = FolderKind.FRANCHISE,
                    displayTitle = MediaParse.titleCase(base),
                    year = null,
                    items = members.map { it.item },
                    series = subSeries,
                    latestUpload = members.maxOf { inputs.uploadDateOf(it.item) },
                    totalSize = members.sumOf { inputs.sizeOf(it.item) },
                    posterItem = members.firstOrNull { inputs.hasThumbnail(it.item) }?.item
                        ?: members.first().item,
                    imdbUrl = members.firstNotNullOfOrNull { inputs.infoUrlOf(it.item) },
                    infoText = members.firstNotNullOfOrNull { inputs.infoTextOf(it.item)?.takeIf { txt -> txt.isNotBlank() } },
                    yearRange = yearRangeOf(members.mapNotNull { it.meta.year }),
                    badges = buildBadges(members.map { it.meta })
                )
            } else {
                // Lone series (no franchise siblings) → plain SERIES folder.
                val members = series[memberKeys.first()].orEmpty()
                if (members.size < 2) return@forEach
                folders += seriesFolder("series|$base", members, inputs)
            }
        }

        // ── emit, preserving original order (folder appears at first member) ──
        val folderByItem = HashMap<T, Entry.Folder<T>>()
        folders.forEach { f -> f.items.forEach { folderByItem[it] = f } }
        val emitted = mutableSetOf<String>()
        val out = mutableListOf<Entry<T>>()
        items.forEach { item ->
            val folder = folderByItem[item]
            when {
                folder == null -> out += Entry.Single(item)
                folder.key !in emitted -> {
                    emitted += folder.key
                    out += folder
                }
                else -> Unit // already emitted at its first member
            }
        }
        return out
    }

    // ── folder builders ───────────────────────────────────────────────────────

    /** v1.1.20: the members' year span — "2023-25", "1999-2005", "2026". */
    private fun yearRangeOf(years: List<Int>): String? {
        if (years.isEmpty()) return null
        val min = years.min(); val max = years.max()
        return when {
            min == max -> min.toString()
            min / 100 == max / 100 -> "$min-${max % 100}".let {
                if (max % 100 < 10) "$min-0${max % 100}" else it
            }
            else -> "$min-$max"
        }
    }

    private fun <T> movieFolder(
        key: String,
        members: List<Parsed<T>>,
        inputs: Inputs<T>
    ): Entry.Folder<T> {
        val first = members.first().meta
        return Entry.Folder(
            key = key,
            kind = FolderKind.MOVIE,
            displayTitle = first.displayTitle + (first.year?.let { " ($it)" } ?: ""),
            year = first.year,
            items = members.map { it.item },
            series = emptyList(),
            latestUpload = members.maxOf { inputs.uploadDateOf(it.item) },
            totalSize = members.sumOf { inputs.sizeOf(it.item) },
            posterItem = members.firstOrNull { inputs.hasThumbnail(it.item) }?.item
                ?: members.first().item,
            imdbUrl = members.firstNotNullOfOrNull { inputs.infoUrlOf(it.item) },
            infoText = members.firstNotNullOfOrNull { inputs.infoTextOf(it.item)?.takeIf { txt -> txt.isNotBlank() } },
            yearRange = yearRangeOf(members.mapNotNull { it.meta.year }),
            badges = buildBadges(members.map { it.meta })
        )
    }

    private fun <T> seriesFolder(
        key: String,
        members: List<Parsed<T>>,
        inputs: Inputs<T>
    ): Entry.Folder<T> {
        val first = members.first().meta
        return Entry.Folder(
            key = key,
            kind = FolderKind.SERIES,
            displayTitle = first.displayTitle,
            year = first.year,
            items = members.map { it.item },
            series = listOf(
                SeriesInfo(
                    title = first.displayTitle,
                    seasons = buildSeasons(members),
                    itemCount = members.size
                )
            ),
            latestUpload = members.maxOf { inputs.uploadDateOf(it.item) },
            totalSize = members.sumOf { inputs.sizeOf(it.item) },
            posterItem = members.firstOrNull { inputs.hasThumbnail(it.item) }?.item
                ?: members.first().item,
            imdbUrl = members.firstNotNullOfOrNull { inputs.infoUrlOf(it.item) },
            infoText = members.firstNotNullOfOrNull { inputs.infoTextOf(it.item)?.takeIf { txt -> txt.isNotBlank() } },
            yearRange = yearRangeOf(members.mapNotNull { it.meta.year }),
            badges = buildBadges(members.map { it.meta })
        )
    }

    // ── hierarchy helpers ─────────────────────────────────────────────────────

    /**
     * Seasons → episodes → variants for one series' members. Season order:
     * numbered ascending, then Special Season (0), then no-marker episodes last.
     */
    fun <T> buildSeasons(members: List<Parsed<T>>): List<SeasonGroup<T>> {
        // Episode identity: season + episode (+ part as fallback bucket).
        val byEpisode = LinkedHashMap<String, MutableList<Parsed<T>>>()
        members.forEach { p ->
            val s = p.meta.season
            val e = p.meta.episode
            val key = when {
                e != null && p.meta.episodeEnd != null -> "s${s ?: 0}|e$e-${p.meta.episodeEnd}"
                e != null -> "s${s ?: 0}|e$e"
                p.meta.part != null -> "s${s ?: 0}|part${p.meta.part}"
                else -> "s${s ?: 0}|raw|${p.meta.normTitle}" // episode-less item
            }
            byEpisode.getOrPut(key) { mutableListOf() }.add(p)
        }
        val episodes = byEpisode.map { (_, list) ->
            val best = list.sortedByDescending { MediaParse.resolutionRank(it.meta.resolution) }
            val head = best.first().meta
            EpisodeGroup(
                season = head.season,
                episode = head.episode,
                episodeEnd = head.episodeEnd,
                part = head.part,
                metas = best.map { it.meta },
                items = best.map { it.item }
            )
        }
        return episodes
            .groupBy { it.season }
            .toSortedMap { a, b ->
                // numbered ascending; Special (0) after; null (no marker) last
                val ra = when (a) { null -> 2; 0 -> 1; else -> 0 }
                val rb = when (b) { null -> 2; 0 -> 1; else -> 0 }
                ra.compareTo(rb).let { if (it != 0) it else (a ?: 0).compareTo(b ?: 0) }
            }
            .map { (season, eps) ->
                SeasonGroup(season, eps.sortedWith(compareBy({ it.part ?: 0 }, { it.episode ?: 0 })))
            }
    }

    // ── v1.1.21: the release-noise merge key ──────────────────────────────────

    /** Release-group / scene words that never identify a movie. */
    private val RELEASE_NOISE_WORDS = setOf(
        "yts", "rarbg", "psa", "ettv", "eztv", "mkvcage", "tgx", "krls", "arrow"
    )

    /**
     * v1.1.21 — the identity used ONLY for merging same-year buckets: release
     * residue is dropped so differently-tagged uploads of one movie compare
     * equal. Guards:
     *  - a leading single letter only drops when a ≥6-char anchor word exists
     *    (keeps "e t" — E.T. — intact, drops "@C V Vikramadithyan"'s stray V);
     *  - a trailing single digit only drops with the same anchor ("…_0.mp4");
     *  - no-vowel junk ≥5 letters ("MBRHDRG", "CPTN5DW") always drops;
     *  - the DISPLAY title never changes — canonical naming still wins by votes.
     */
    internal fun mergeKeyOf(normTitle: String): String {
        val words = normTitle.split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return normTitle
        val hasAnchor = words.any { it.length >= 6 }
        val kept = words.filterIndexed { i, w ->
            when {
                hasAnchor && i == 0 && w.length == 1 -> false
                hasAnchor && i == words.lastIndex && w.length == 1 && w[0].isDigit() -> false
                w.length >= 5 && w.any { it.isLetter() } && !w.any { it in "aeiouy" } -> false
                w.lowercase() in RELEASE_NOISE_WORDS -> false
                else -> true
            }
        }
        return (kept.ifEmpty { words }).joinToString(" ")
    }

    private fun buildBadges(metas: List<MediaParse.Meta>): List<String> {
        val resolutions = metas.mapNotNull { it.resolution }
            .distinctBy { it.lowercase() }
            .sortedByDescending { MediaParse.resolutionRank(it) }
        val badges = resolutions.toMutableList()
        if (metas.any { m -> m.audioTags.any { it.contains("dual") || it.contains("multi") } }) {
            badges += "Dual Audio"
        }
        metas.firstNotNullOfOrNull { m -> m.subTags.firstOrNull() }?.let { badges += it }
        if (metas.any { it.isSpecial }) badges += "Special"
        return badges.take(6)
    }

    /**
     * The shared whole-word prefix of two series titles, when they are siblings
     * under one franchise: "dragon ball z" + "dragon ball super" → "dragon
     * ball"; "dragon ball" + "dragon ball z" → "dragon ball" (one title IS the
     * base). Null when the titles share nothing structural.
     */
    private fun commonWordPrefix(a: String, b: String): String? {
        if (a == b) return null
        val wa = a.split(" "); val wb = b.split(" ")
        var n = 0
        while (n < wa.size && n < wb.size && wa[n] == wb[n]) n++
        if (n < 1) return null
        return wa.take(n).joinToString(" ")
    }
}
