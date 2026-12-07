package com.trixsearch.hasikit.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2: SearchEngine intent parsing + scoring tier tests (previously untested pure logic).
 */
class SearchEngineTest {

    // ── parseIntent ─────────────────────────────────────────────────────────────

    @Test
    fun `parseIntent extracts movie name year language quality`() {
        val intent = SearchEngine.parseIntent("Pushpa 2021 Hindi 1080p")
        assertEquals("pushpa", intent.movieName)
        assertEquals(2021, intent.year)
        assertEquals("Hindi", intent.audioLanguage)
        assertEquals("1080P", intent.quality)
    }

    @Test
    fun `parseIntent separates subtitle language from audio language`() {
        val intent = SearchEngine.parseIntent("sita ramam telugu sub english")
        assertEquals("Telugu", intent.audioLanguage)
        assertEquals("English", intent.subtitleLanguage)
        assertEquals("sita ramam", intent.movieName)
    }

    @Test
    fun `parseIntent maps audio type tokens`() {
        val intent = SearchEngine.parseIntent("kgf dual audio")
        assertEquals("Dual Audio", intent.audioType)
    }

    @Test
    fun `parseIntent quality tokens are uppercase and 4k stays 4K`() {
        assertEquals("4K", SearchEngine.parseIntent("movie uhd").quality)
        assertEquals("720P", SearchEngine.parseIntent("movie 720p").quality)
    }

    @Test
    fun `plain name has no structured fields`() {
        val intent = SearchEngine.parseIntent("pushpa")
        assertEquals("pushpa", intent.movieName)
        assertNull(intent.year)
        assertNull(intent.audioLanguage)
        assertNull(intent.quality)
    }

    // ── toTelegramQueryVariants ──────────────────────────────────────────────────

    @Test
    fun `variants combine name with language and quality`() {
        val intent = SearchEngine.parseIntent("pushpa hindi 1080p")
        val variants = intent.toTelegramQueryVariants()
        assertTrue(variants.contains("pushpa"))
        assertTrue(variants.contains("pushpa Hindi"))
        assertTrue(variants.contains("pushpa 1080P"))
        assertTrue(variants.contains("pushpa Hindi 1080P"))
    }

    @Test
    fun `plain name produces a single variant`() {
        val intent = SearchEngine.parseIntent("pushpa")
        assertEquals(listOf("pushpa"), intent.toTelegramQueryVariants())
    }

    // ── normalize ────────────────────────────────────────────────────────────────

    @Test
    fun `normalize strips release tokens and separators`() {
        // 2021 is not a release token and is kept; quality/codec/language tokens are stripped
        assertEquals("pushpa 2021", SearchEngine.normalize("Pushpa.2021.1080p.BluRay.x264-Hindi"))
        assertEquals("pushpa", SearchEngine.normalize("Pushpa.1080p.BluRay.x264-Hindi"))
    }

    @Test
    fun `normalize collapses doubled letters`() {
        assertEquals("bahubali", SearchEngine.normalize("Baahubali"))
        assertEquals("pushpa", SearchEngine.normalize("pushpaa"))
    }

    @Test
    fun `normalize strips file extensions`() {
        assertEquals("some movie", SearchEngine.normalize("Some.Movie.mkv"))
    }

    // ── score ───────────────────────────────────────────────────────────────────

    @Test
    fun `score tiers exact startsWith contains`() {
        assertEquals(SearchEngine.SCORE_EXACT, SearchEngine.score("pushpa", "pushpa"))
        assertEquals(SearchEngine.SCORE_STARTS_WITH, SearchEngine.score("pushpa", "pushpa the rise"))
        assertEquals(SearchEngine.SCORE_CONTAINS, SearchEngine.score("the", "pushpa the rise"))
    }

    @Test
    fun `score word-all-match handles multi-word titles`() {
        // no full-string relation, but every query word matches SOME candidate word:
        // "snakes" contains "sna"; "laders" matches "laders" -> CONTAINS - 2
        assertEquals(SearchEngine.SCORE_CONTAINS - 2, SearchEngine.score("snakes laders", "sna kes laders"))
    }

    @Test
    fun `score near-miss lands in the fuzzy band`() {
        val score = SearchEngine.score("snakes laders", "snakes and laders")
        assertTrue(
            "expected fuzzy band, got $score",
            score in SearchEngine.SCORE_FUZZY_MIN..SearchEngine.SCORE_FUZZY_MAX
        )
    }

    @Test
    fun `score fuzzy reaches below threshold is filtered by rank`() {
        val scored = listOf(SearchEngine.SearchResult("a", 42), SearchEngine.SearchResult("b", 82))
        val ranked = SearchEngine.rank(scored)
        assertEquals(1, ranked.size)
        assertEquals("b", ranked.first().item)
    }

    @Test
    fun `levenshtein basics`() {
        assertEquals(0, SearchEngine.levenshtein("abc", "abc"))
        assertEquals(3, SearchEngine.levenshtein("", "abc"))
        assertEquals(1, SearchEngine.levenshtein("kitten", "sitten"))
        assertEquals(3, SearchEngine.levenshtein("kitten", "sitting"))
    }

    // ── scoreVideo ──────────────────────────────────────────────────────────────

    @Test
    fun `scoreVideo matches on title and boosts year`() {
        val intent = SearchEngine.parseIntent("pushpa 2021")
        val fields = SearchEngine.VideoFields(
            title = "Pushpa 2021 1080p BluRay",
            fileName = "",
            caption = "",
            sourceLabel = "Hasikit"
        )
        val score = SearchEngine.scoreVideo(intent, fields)
        assertTrue("expected >= SCORE_IGNORE_BELOW, got $score", score >= SearchEngine.SCORE_IGNORE_BELOW)
    }

    @Test
    fun `scoreVideo matches on file name not title`() {
        val intent = SearchEngine.parseIntent("kgf")
        val fileFields = SearchEngine.VideoFields(
            title = "Random Caption Video",
            fileName = "KGF.Chapter2.2021.1080p.mkv",
            caption = "",
            sourceLabel = ""
        )
        val titleFields = fileFields.copy(fileName = "totally.unrelated.mkv")
        assertTrue(
            SearchEngine.scoreVideo(intent, fileFields) > SearchEngine.scoreVideo(intent, titleFields)
        )
    }

    @Test
    fun `scoreVideo invalid intent scores zero`() {
        val intent = SearchEngine.parseIntent("")
        assertEquals(0, SearchEngine.scoreVideo(intent, SearchEngine.VideoFields("a", "b", "c")))
    }
}
