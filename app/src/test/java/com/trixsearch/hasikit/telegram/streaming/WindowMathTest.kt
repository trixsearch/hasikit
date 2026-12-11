package com.trixsearch.hasikit.telegram.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sprint item 1 acceptance tests — WindowMath pins down the awkward cases:
 * open at offset, partial window, seek backward into already-downloaded range,
 * and EOF edges.
 */
class WindowMathTest {

    private fun local(
        offset: Long = 0,
        prefix: Long = 0,
        completed: Boolean = false,
        path: String = "/tdlib/files/1"
    ) = WindowMath.LocalFileState(
        downloadOffset = offset,
        downloadedPrefixSize = prefix,
        completed = completed,
        path = path
    )

    // ── requestFor ──────────────────────────────────────────────────────────────

    @Test
    fun `request at position covers position with window`() {
        val req = WindowMath.requestFor(1_000_000)
        assertEquals(1_000_000, req.offset)
        assertEquals(WindowMath.WINDOW_BYTES, req.limit)
    }

    @Test
    fun `request clamps negative positions to zero`() {
        assertEquals(0, WindowMath.requestFor(-5).offset)
    }

    @Test
    fun `custom window size is honoured`() {
        assertEquals(1024, WindowMath.requestFor(0, windowBytes = 1024).limit)
    }

    // v1.1.9 regression ("player worked till 1.1.3"): a near-end read (MKV Cues
    // tail seek / watch-position restore) must keep its window ANCHORED AT the
    // read position — the v1.1.7 tail-clamp re-anchored it up to a full window
    // earlier, so the bytes at the actual read head arrived last and the open
    // timed out (ExoPlayer error 2000 on MKVs).
    @Test
    fun `near-end request stays anchored at the read position`() {
        val req = WindowMath.requestFor(9_000_000, windowBytes = WindowMath.WINDOW_BYTES, fileSize = 9_100_000)
        assertEquals(9_000_000, req.offset)
        assertEquals(WindowMath.WINDOW_BYTES, req.limit)
    }

    // ── servableBytes ───────────────────────────────────────────────────────────

    @Test
    fun `completed file serves the whole requested range`() {
        assertEquals(64, WindowMath.servableBytes(position = 1_000, wanted = 64, local = local(completed = true)))
    }

    @Test
    fun `partial prefix serves intersection of read range and prefix`() {
        // prefix [1000, 2000); read wants 500 bytes at 1500 -> 500 available
        assertEquals(500, WindowMath.servableBytes(1_500, 500, local(offset = 1_000, prefix = 1_000)))
    }

    @Test
    fun `read past prefix end serves only the remaining tail`() {
        // prefix [1000, 2000); read 500 bytes at 1800 -> only 200 available
        assertEquals(200, WindowMath.servableBytes(1_800, 500, local(offset = 1_000, prefix = 1_000)))
    }

    @Test
    fun `read before download offset serves nothing`() {
        assertEquals(0, WindowMath.servableBytes(500, 100, local(offset = 1_000, prefix = 1_000)))
    }

    @Test
    fun `read exactly at prefix end serves nothing`() {
        assertEquals(0, WindowMath.servableBytes(2_000, 100, local(offset = 1_000, prefix = 1_000)))
    }

    @Test
    fun `read at exact prefix start serves fully`() {
        assertEquals(100, WindowMath.servableBytes(1_000, 100, local(offset = 1_000, prefix = 1_000)))
    }

    @Test
    fun `zero prefix serves nothing even at offset`() {
        assertEquals(0, WindowMath.servableBytes(0, 10, local(offset = 0, prefix = 0)))
    }

    @Test
    fun `nonpositive want serves nothing`() {
        assertEquals(0, WindowMath.servableBytes(0, 0, local(completed = true)))
        assertEquals(0, WindowMath.servableBytes(0, -1, local(completed = true)))
    }

    // ── needsNewWindow ──────────────────────────────────────────────────────────

    @Test
    fun `completed file never needs a new window`() {
        assertFalse(WindowMath.needsNewWindow(999_999, local(completed = true)))
    }

    @Test
    fun `position outside prefix triggers new window`() {
        assertTrue(WindowMath.needsNewWindow(5_000, local(offset = 1_000, prefix = 1_000)))
        assertTrue(WindowMath.needsNewWindow(500, local(offset = 1_000, prefix = 1_000)))
    }

    @Test
    fun `position with more than READ_AHEAD runway does not re-request`() {
        // prefix [0, 2MB); read at 0 -> runway 2 MB > READ_AHEAD (1 MB)
        assertFalse(
            WindowMath.needsNewWindow(0, local(offset = 0, prefix = 2 * WindowMath.READ_AHEAD_BYTES))
        )
    }

    @Test
    fun `position within READ_AHEAD of prefix end triggers pre-request`() {
        // read at 2_000_000 - READ_AHEAD: prefix end - position = READ_AHEAD (1 MB)
        assertTrue(
            WindowMath.needsNewWindow(
                2_000_000 - WindowMath.READ_AHEAD_BYTES,
                local(offset = 1_000_000, prefix = 1_000_000)
            )
        )
    }

    // ── bytesRemaining ──────────────────────────────────────────────────────────

    @Test
    fun `bytesRemaining for known size`() {
        assertEquals(500L, WindowMath.bytesRemaining(500, 1_000))
    }

    @Test
    fun `bytesRemaining is null for unknown size`() {
        assertNull(WindowMath.bytesRemaining(0, 0))
        assertNull(WindowMath.bytesRemaining(0, -1))
    }

    @Test
    fun `bytesRemaining never negative`() {
        assertEquals(0L, WindowMath.bytesRemaining(2_000, 1_000))
    }
}
