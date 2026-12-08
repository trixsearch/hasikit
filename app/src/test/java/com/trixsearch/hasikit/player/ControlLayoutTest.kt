package com.trixsearch.hasikit.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P2: control layout validation rules (vega pattern). */
class ControlLayoutTest {

    @Test
    fun `default layout has at most MAX_TOP_CONTROLS`() {
        assertTrue(ControlLayout.DEFAULT_TOP_CONTROLS.size <= ControlLayout.MAX_TOP_CONTROLS)
    }

    @Test
    fun `parse round-trips serialize`() {
        val raw = ControlLayout.serialize(ControlLayout.DEFAULT_TOP_CONTROLS)
        assertEquals(ControlLayout.DEFAULT_TOP_CONTROLS, ControlLayout.parse(raw))
    }

    @Test
    fun `parse drops invalid and duplicate ids`() {
        assertEquals(
            listOf(PlayerControl.SPEED, PlayerControl.PIP),
            ControlLayout.parse("speed, bogus, pip, speed")
        )
    }

    @Test
    fun `parse caps to MAX_TOP_CONTROLS`() {
        // v1.1.4: every id below repeats — duplicates are dropped so the parse can
        // never exceed the number of implemented controls (6).
        val many = listOf(
            "aspect", "speed", "audio", "subs", "rotate", "pip", "aspect", "speed", "audio"
        ).joinToString(",")
        assertEquals(ControlLayout.MAX_TOP_CONTROLS, ControlLayout.parse(many).size)
    }

    @Test
    fun `parse null or blank returns default`() {
        assertEquals(ControlLayout.DEFAULT_TOP_CONTROLS, ControlLayout.parse(null))
        assertEquals(ControlLayout.DEFAULT_TOP_CONTROLS, ControlLayout.parse("  "))
    }

    @Test
    fun `toggle adds and removes within cap`() {
        val base = ControlLayout.serialize(listOf(PlayerControl.ASPECT_RATIO, PlayerControl.SPEED))
        val withPip = ControlLayout.toggle(base, PlayerControl.PIP)
        assertEquals(
            listOf(PlayerControl.ASPECT_RATIO, PlayerControl.SPEED, PlayerControl.PIP),
            ControlLayout.parse(withPip)
        )
        val withoutSpeed = ControlLayout.toggle(withPip, PlayerControl.SPEED)
        assertEquals(
            listOf(PlayerControl.ASPECT_RATIO, PlayerControl.PIP),
            ControlLayout.parse(withoutSpeed)
        )
    }
}
