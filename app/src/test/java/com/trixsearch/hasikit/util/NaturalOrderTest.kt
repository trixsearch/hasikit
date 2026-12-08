package com.trixsearch.hasikit.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Arrays

/** v1.1.2: series-aware natural ordering used as the Library Downloads default sort. */
class NaturalOrderTest {

    @Test
    fun `episodes sort by number regardless of download order`() {
        val titles = listOf(
            "Panchayat S01E10.mkv",
            "Panchayat S01E02.mkv",
            "Panchayat S01E01.mkv",
            "Panchayat S02E01.mkv"
        )
        val sorted = titles.sortedWith(NaturalOrder)
        assertEquals(
            listOf(
                "Panchayat S01E01.mkv",
                "Panchayat S01E02.mkv",
                "Panchayat S01E10.mkv",
                "Panchayat S02E01.mkv"
            ),
            sorted
        )
    }

    @Test
    fun `double digit episode does not lexicographically precede episode 2`() {
        // Plain ASCII sort fails this ("E10" < "E2"); natural order must not.
        assertEquals(-1, NaturalOrder.compare("S01E2", "S01E10"))
        assertEquals(1, NaturalOrder.compare("S01E10", "S01E2"))
    }

    @Test
    fun `season boundary orders correctly`() {
        assertEquals(-1, NaturalOrder.compare("Show S01E99", "Show S02E01"))
    }

    @Test
    fun `mixed words and numbers compare chunk-wise`() {
        val titles = listOf("Movie 2022 1080p", "Movie 2019 720p", "Movie 2022 720p")
        val sorted = titles.sortedWith(NaturalOrder)
        assertEquals(
            listOf("Movie 2019 720p", "Movie 2022 720p", "Movie 2022 1080p"),
            sorted
        )
    }

    @Test
    fun `equal strings compare zero`() {
        assertEquals(0, NaturalOrder.compare("Same Title 1080p", "Same Title 1080p"))
    }

    @Test
    fun `empty and prefix cases`() {
        assertEquals(-1, NaturalOrder.compare("Ab", "Abc"))
        assertEquals(1, NaturalOrder.compare("Abc", "Ab"))
        assertEquals(0, NaturalOrder.compare("", ""))
    }
}
