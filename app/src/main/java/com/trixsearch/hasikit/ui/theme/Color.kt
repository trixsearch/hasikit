package com.trixsearch.hasikit.ui.theme

import androidx.compose.ui.graphics.Color

/*
 * v1.1.2 Pixel theme — palette imported from PixelPlayerOSS.
 * v1.1.3 glass morphism (MovieDex reference): the same Pixel palette remains the
 * default "Pixel Purple" accent, but the user can now pick ANY tint — each
 * accent re-derives the whole Material color scheme (see Theme.kt), exactly like
 * MovieDex's ThemeProvider.setAccentColor().
 */
// Dark scheme tokens (Pixel purple — the default accent)
val PixelPurpleDark = Color(0xFF1E1234)     // background
val PixelPurplePrimary = Color(0xFFAB47BC) // primary
val PixelPink = Color(0xFFF06292)           // secondary
val PixelOrange = Color(0xFFFF8A65)         // tertiary
val PixelLightPurple = Color(0xFFE1BEE7)    // onSurface
val PixelWhite = Color(0xFFFFFFFF)
val PixelBlack = Color(0xFF000000)
val PixelSurface = Color(0xFF2A1F40)        // surface
val PixelSurfaceVariant = Color(0xFF35284F) // surfaceVariant (slightly lighter surface)
val PixelDarkOutline = Color(0xFF5B4A78)

// Light scheme tokens
val LightBackground = Color(0xFFF7F2FF)
val LightSurface = Color(0xFFFBF8FF)
val LightSurfaceVariant = Color(0xFFE8DEF9)
val LightOnSurface = Color(0xFF1E1237)
val LightOnSurfaceVariant = Color(0xFF4D4165)
val LightPrimary = Color(0xFF6C4FF5)
val LightPrimaryContainer = Color(0xFFE3DBFF)
val LightOnPrimaryContainer = Color(0xFF23005C)
val LightOutline = Color(0xFF78659A)

// Signature gradient used by buttons, loaders and focus accents (pink → purple)
val PixelGradient = listOf(PixelPurplePrimary, PixelPink)

/*
 * v1.1.3 accent tints — selectable in Settings → Appearance → Accent Color.
 * Every accent defines: primary (tint), a softer secondary, a warm tertiary,
 * and the dark background base tint the surfaces are blended from. "Purple"
 * reproduces the v1.1.2 Pixel pack exactly.
 */
enum class AccentTint(val key: String, val label: String) {
    PURPLE("purple", "Pixel Purple"),
    PINK("pink", "Rose Pink"),
    ORANGE("orange", "Sunset Orange"),
    BLUE("blue", "Telegram Blue"),
    TEAL("teal", "Aqua Teal"),
    GREEN("green", "Emerald Green"),
    RED("red", "Crimson Red"),
    INDIGO("indigo", "Midnight Indigo"),
    AMBER("amber", "Golden Amber"),
    // v1.1.7 (issue #15 pt.18): Metrolist-style dynamic theming — when selected,
    // MainActivity subscribes to RandomThemeBus and EVERY VIDEO that opens rolls a
    // stable random accent (same video → same theme, new video → new palette).
    RANDOM("random", "यादृच्छिक (Random)");

    companion object {
        fun fromKey(key: String?): AccentTint =
            entries.firstOrNull { it.key == key } ?: PURPLE
    }
}

object AccentPalette {
    fun primary(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> PixelPurplePrimary
        AccentTint.PINK -> Color(0xFFEC407A)
        AccentTint.ORANGE -> Color(0xFFFF7043)
        AccentTint.BLUE -> Color(0xFF29B6F6)
        AccentTint.TEAL -> Color(0xFF26A69A)
        AccentTint.GREEN -> Color(0xFF66BB6A)
        AccentTint.RED -> Color(0xFFEF5350)
        AccentTint.INDIGO -> Color(0xFF5C6BC0)
        AccentTint.AMBER -> Color(0xFFFFCA28)
    }

    fun secondary(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> PixelPink
        AccentTint.PINK -> Color(0xFFF48FB1)
        AccentTint.ORANGE -> PixelOrange
        AccentTint.BLUE -> Color(0xFF81D4FA)
        AccentTint.TEAL -> Color(0xFF80CBC4)
        AccentTint.GREEN -> Color(0xFFA5D6A7)
        AccentTint.RED -> Color(0xFFEF9A9A)
        AccentTint.INDIGO -> Color(0xFF9FA8DA)
        AccentTint.AMBER -> Color(0xFFFFE082)
    }

    fun tertiary(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> PixelOrange
        AccentTint.PINK -> Color(0xFFFFAB91)
        AccentTint.ORANGE -> Color(0xFFFFD54F)
        AccentTint.BLUE -> Color(0xFFFF8A65)
        AccentTint.TEAL -> Color(0xFFFFCC80)
        AccentTint.GREEN -> Color(0xFFFFB74D)
        AccentTint.RED -> Color(0xFFFFCC80)
        AccentTint.INDIGO -> Color(0xFFF48FB1)
        AccentTint.AMBER -> Color(0xFFFF8A65)
    }

    /** Dark glass background base — a deep tint of the accent. */
    fun darkBackground(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> PixelPurpleDark
        AccentTint.PINK -> Color(0xFF2B1522)
        AccentTint.ORANGE -> Color(0xFF27180F)
        AccentTint.BLUE -> Color(0xFF0F1A26)
        AccentTint.TEAL -> Color(0xFF0E2321)
        AccentTint.GREEN -> Color(0xFF10231A)
        AccentTint.RED -> Color(0xFF271416)
        AccentTint.INDIGO -> Color(0xFF171A2E)
        AccentTint.AMBER -> Color(0xFF241D10)
    }

    /** Dark glass surface — slightly lighter than the background. */
    fun darkSurface(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> PixelSurface
        AccentTint.PINK -> Color(0xFF3A1E2E)
        AccentTint.ORANGE -> Color(0xFF362418)
        AccentTint.BLUE -> Color(0xFF1B2A3C)
        AccentTint.TEAL -> Color(0xFF19302E)
        AccentTint.GREEN -> Color(0xFF1C3126)
        AccentTint.RED -> Color(0xFF362022)
        AccentTint.INDIGO -> Color(0xFF252846)
        AccentTint.AMBER -> Color(0xFF332A1A)
    }

    /** Dark glass surface-variant — one step lighter than surface. */
    fun darkSurfaceVariant(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> PixelSurfaceVariant
        AccentTint.PINK -> Color(0xFF472A3B)
        AccentTint.ORANGE -> Color(0xFF42301F)
        AccentTint.BLUE -> Color(0xFF233448)
        AccentTint.TEAL -> Color(0xFF21403C)
        AccentTint.GREEN -> Color(0xFF24402F)
        AccentTint.RED -> Color(0xFF432A2C)
        AccentTint.INDIGO -> Color(0xFF303554)
        AccentTint.AMBER -> Color(0xFF403524)
    }

    /** On-surface text tone blended with the accent. */
    fun darkOnSurface(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> PixelLightPurple
        AccentTint.PINK -> Color(0xFFF8BBD0)
        AccentTint.ORANGE -> Color(0xFFFFCCBC)
        AccentTint.BLUE -> Color(0xFFB3E5FC)
        AccentTint.TEAL -> Color(0xFFB2DFDB)
        AccentTint.GREEN -> Color(0xFFC8E6C9)
        AccentTint.RED -> Color(0xFFFFCDD2)
        AccentTint.INDIGO -> Color(0xFFC5CAE9)
        AccentTint.AMBER -> Color(0xFFFFECB3)
    }

    fun darkOutline(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> PixelDarkOutline
        AccentTint.PINK -> Color(0xFF7A5265)
        AccentTint.ORANGE -> Color(0xFF77543A)
        AccentTint.BLUE -> Color(0xFF44617D)
        AccentTint.TEAL -> Color(0xFF416860)
        AccentTint.GREEN -> Color(0xFF4A6B54)
        AccentTint.RED -> Color(0xFF7A5255)
        AccentTint.INDIGO -> Color(0xFF5A5E80)
        AccentTint.AMBER -> Color(0xFF74653F)
    }

    fun lightPrimary(accent: AccentTint): Color = when (accent) {
        // v1.1.7: RANDOM resolves to the rolled accent BEFORE the palette is
        // consulted (RandomThemeBus + MainActivity), so this branch is a safe
        // fallback — the app never renders the purple default while random is on.
        AccentTint.RANDOM -> PixelPurplePrimary
        AccentTint.PURPLE -> LightPrimary
        AccentTint.PINK -> Color(0xFFD81B60)
        AccentTint.ORANGE -> Color(0xFFF4511E)
        AccentTint.BLUE -> Color(0xFF0288D1)
        AccentTint.TEAL -> Color(0xFF00897B)
        AccentTint.GREEN -> Color(0xFF43A047)
        AccentTint.RED -> Color(0xE51C23)
        AccentTint.INDIGO -> Color(0xFF3949AB)
        AccentTint.AMBER -> Color(0xFFFFB300)
    }

    /** Signature gradient for the selected accent (primary → secondary). */
    fun gradient(accent: AccentTint): List<Color> =
        listOf(primary(accent), secondary(accent))
}
