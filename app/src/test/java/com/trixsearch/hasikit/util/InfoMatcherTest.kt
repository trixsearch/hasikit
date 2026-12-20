package com.trixsearch.hasikit.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.15: the info-name gate — the channel text post above a file only counts
 * as its "info" when it NAMES the file (the user's exact example: a
 * "season 1" note must NOT become the info of "files.mkv").
 */
class InfoMatcherTest {

    @Test
    fun `info that names the file matches`() {
        val info = "Attack on titans info message\nGreat anime — IMDb 9.0"
        assertTrue(
            InfoMatcher.infoMatchesVideo(
                info,
                fileName = "Attack.on.Titans.720p.S01E01.mkv",
                title = "Attack on titans"
            )
        )
    }

    @Test
    fun `season 1 note does NOT become info of files mkv`() {
        // The user's literal report: text "season 1" directly above "files.mkv"
        // showed as that file's info — it must show NOTHING now.
        assertFalse(InfoMatcher.infoMatchesVideo("season 1", fileName = "files.mkv", title = "files"))
    }

    @Test
    fun `unrelated info block does not attach`() {
        assertFalse(
            InfoMatcher.infoMatchesVideo(
                "Some Other Movie info message",
                fileName = "Attack.on.Titans.720p.S01E01.mkv",
                title = "Attack on titans"
            )
        )
    }

    @Test
    fun `info naming only the title (no fileName) still matches`() {
        assertTrue(
            InfoMatcher.infoMatchesVideo(
                "Attack on titans — best anime",
                fileName = null,
                title = "Attack on titans 720p"
            )
        )
    }

    @Test
    fun `blank info never matches`() {
        assertFalse(InfoMatcher.infoMatchesVideo("   ", fileName = "anything.mkv", title = "Anything"))
    }

    @Test
    fun `name with no significant tokens matches nothing`() {
        // "720p.mkv" carries only a quality token → no info rather than wrong info.
        assertFalse(InfoMatcher.infoMatchesVideo("anything at all", fileName = "720p.mkv", title = "720p"))
    }

    @Test
    fun `long names need most tokens present`() {
        val info = "attack titans season one"
        // tokens: attack, titans (season is a stopword) → both present → match
        assertTrue(
            InfoMatcher.infoMatchesVideo(info, fileName = "Attack.On.Titans.S01.720p.mkv", title = null)
        )
    }
}
