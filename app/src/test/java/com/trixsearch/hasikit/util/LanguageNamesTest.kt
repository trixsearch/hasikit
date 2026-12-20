package com.trixsearch.hasikit.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/**
 * v1.1.15 (VLC parity): track names show the LANGUAGE, not raw codes/file names.
 * All assertions pin [Locale.ENGLISH] so they are deterministic on any machine.
 */
class LanguageNamesTest {

    @Test
    fun `iso 639-1 code resolves to a display name`() {
        assertEquals("English", LanguageNames.trackName("en", null, "Track 1.1", Locale.ENGLISH))
    }

    @Test
    fun `iso 639-2 code resolves too`() {
        assertEquals("English", LanguageNames.trackName("eng", null, "Track 1.1", Locale.ENGLISH))
        assertEquals("Hindi", LanguageNames.trackName("hin", null, "Track 1.1", Locale.ENGLISH))
    }

    @Test
    fun `label that is just a code is replaced by the language name`() {
        assertEquals("English", LanguageNames.trackName("en", "en", "Track 1.1", Locale.ENGLISH))
    }

    @Test
    fun `meaningful label is kept alongside the language`() {
        assertEquals("English · surround_511", LanguageNames.trackName("en", "surround_511", "Track 1.1", Locale.ENGLISH))
    }

    @Test
    fun `no language keeps the label (external subtitle files)`() {
        assertEquals("English.srt", LanguageNames.trackName(null, "English.srt", "Track 1.1", Locale.ENGLISH))
    }

    @Test
    fun `nothing resolves falls back`() {
        assertEquals("Track 1.2", LanguageNames.trackName(null, null, "Track 1.2", Locale.ENGLISH))
    }

    @Test
    fun `unknown code is not echoed as a fake name`() {
        assertNull(LanguageNames.displayNameOfCode("zz", Locale.ENGLISH))
    }
}
