package com.trixsearch.hasikit.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P2: shared formatters (deduplicated from Player/Home/Library). */
class FormattersTest {

    @Test
    fun `formatTime minutes and seconds`() {
        assertEquals("00:00", Formatters.formatTime(0))
        assertEquals("00:00", Formatters.formatTime(-1))
        assertEquals("01:05", Formatters.formatTime(65_000))
        assertEquals("02:00", Formatters.formatTime(120_000))
    }

    @Test
    fun `formatTime hours`() {
        assertEquals("1:00:00", Formatters.formatTime(3_600_000))
        assertEquals("1:01:01", Formatters.formatTime(3_661_000))
    }

    @Test
    fun `formatBytes units`() {
        assertEquals("0 B", Formatters.formatBytes(0))
        assertEquals("100 B", Formatters.formatBytes(100))
        assertTrue(Formatters.formatBytes(1536).endsWith("KB"))
        assertTrue(Formatters.formatBytes(1_500_000).endsWith("MB"))
        assertTrue(Formatters.formatBytes(1_500_000_000).endsWith("GB"))
    }

    @Test
    fun `formatBytes negative treated as zero`() {
        assertEquals("0 B", Formatters.formatBytes(-5))
    }

    @Test
    fun `formatTimeRemaining minutes label`() {
        assertEquals("5 min left", Formatters.formatTimeRemaining(0, 5 * 60_000))
        assertEquals("30s left", Formatters.formatTimeRemaining(0, 30_000))
        assertEquals("", Formatters.formatTimeRemaining(0, 0))
        assertEquals("", Formatters.formatTimeRemaining(10 * 60_000, 5 * 60_000))
    }
}
