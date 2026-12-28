package com.trixsearch.hasikit.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * v1.1.18 — the glued-year fix ("Pushpa2020 hin 1080p.mkv"): a year fused to
 * the title with no space used to survive normalization as part of the title
 * ("pushpa2020" ≠ "pushpa" + 2020), splitting ONE movie into TWO Samuh folders
 * and TWO Naveen cards. Both spellings must now parse identically.
 */
class GluedYearTest {

    @Test
    fun `glued and spaced spellings of one movie parse identically`() {
        val glued = MediaParse.parse("Pushpa2020 hin 1080p.mkv")
        val spaced = MediaParse.parse("2020 Pushpa tamil-tel 720p.mkv")
        assertNotNull(glued)
        assertNotNull(spaced)
        assertEquals(glued!!.normTitle, spaced!!.normTitle)
        assertEquals("pushpa", glued.normTitle)
        assertEquals(2020, glued.year)
        assertEquals(2020, spaced.year)
    }

    @Test
    fun `season marker hint applies when the filename has none`() {
        val noSeason = MediaParse.parse("Episode.One.1080p.mkv", seasonHint = 2)
        assertEquals(2, noSeason?.season)
        // A filename carrying its own season wins over the hint.
        val ownSeason = MediaParse.parse("Show.S01E05.1080p.mkv", seasonHint = 2)
        assertEquals(1, ownSeason?.season)
        assertEquals(5, ownSeason?.episode)
    }

    @Test
    fun `stopword-only filenames still return null without crashing`() {
        // v1.1.17 crash-loop regression guard (the Optional cache fix).
        assertEquals(null, MediaParse.parse("The Movie.mkv"))
    }
}
