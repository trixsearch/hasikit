package com.trixsearch.hasikit.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.15: समूह (Samuh) — cluster files whose whole name is the same except
 * the episode digits. "Attack on titans 720p S01E01/02/03…" collapse into ONE
 * folder; "1080p" variants and other seasons stay OUT.
 */
class SamuhTest {

    @Test
    fun `same name and quality clusters, different quality does not`() {
        assertEquals(
            Samuh.clusterKey("Attack on titans 720p S01E02.mkv"),
            Samuh.clusterKey("Attack on titans 720p S01E03.mkv")
        )
        assertTrue(
            Samuh.clusterKey("Attack on titans 720p S01E02.mkv") !=
                Samuh.clusterKey("Attack on titans 1080p S01E03.mkv")
        )
    }

    @Test
    fun `different seasons are different folders`() {
        assertTrue(
            Samuh.clusterKey("Attack on titans 720p S01E02.mkv") !=
                Samuh.clusterKey("Attack on titans 720p S02E01.mkv")
        )
    }

    @Test
    fun `separators do not matter`() {
        assertEquals(
            Samuh.clusterKey("Attack.on.titans.720p.S01E02.mkv"),
            Samuh.clusterKey("attack on titans 720p s01e03")
        )
    }

    @Test
    fun `files without an episode marker never cluster`() {
        assertNull(Samuh.clusterKey("random movie.mkv"))
        assertNull(Samuh.clusterKey("files.mkv"))
    }

    @Test
    fun `bare episode numbers cluster too`() {
        assertEquals(
            Samuh.clusterKey("Attack on titans E02.mkv"),
            Samuh.clusterKey("Attack on titans E03.mkv")
        )
    }

    @Test
    fun `group collapses two same-name files and keeps singles`() {
        val videos = listOf(
            "Attack on titans 720p S01E01.mkv",
            "Attack on titans 720p S01E02.mkv",
            "Standalone Movie.mkv"
        )
        val entries = Samuh.group(videos) { it }
        assertEquals(2, entries.size)
        val folder = entries.filterIsInstance<Samuh.Entry.Folder<String>>().single()
        assertEquals(2, folder.items.size)
        assertTrue(folder.displayName.startsWith("Attack on titans 720p S01E"))
        val single = entries.filterIsInstance<Samuh.Entry.Single<String>>().single()
        assertEquals("Standalone Movie.mkv", single.item)
    }

    @Test
    fun `lone episode file does not become a folder`() {
        val entries = Samuh.group(listOf("Show S01E01.mkv")) { it }
        assertTrue(entries.single() is Samuh.Entry.Single)
    }

    @Test
    fun `folder members sort naturally (E2 before E10)`() {
        val videos = listOf(
            "Show S01E10.mkv", "Show S01E2.mkv", "Show S01E1.mkv"
        )
        val entries = Samuh.group(videos) { it }
        val folder = entries.filterIsInstance<Samuh.Entry.Folder<String>>().single()
        assertEquals(listOf("Show S01E1.mkv", "Show S01E2.mkv", "Show S01E10.mkv"), folder.items)
    }
}
