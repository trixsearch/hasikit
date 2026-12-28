package com.trixsearch.hasikit.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * v1.1.4 — Material 3 Expressive scheme generator (request: "app theme for default
 * is looking bad too, so make it [m3.material.io specs] like this website theme …
 * with the same tint this project have").
 *
 * Produces the full M3 token set (primary/secondary/tertiary + the complete
 * surfaceContainer ramp, outline, inverse roles, error) in DARK and LIGHT from a
 * single seed — the selected accent tint (Pixel Purple by default, exactly the
 * tint the project already has). Tonal values follow the HCT-style lightness
 * targets of the M3 spec, approximated in HSL so the whole scheme is generated
 * in-app with no extra dependency:
 *
 *   dark:  primary tone80 / container tone30 / onContainer tone90 …
 *   light: primary tone40 / container tone90 / onContainer tone10 …
 *
 * Neutral (surfaces) are the seed with chroma clamped to ~4%, which is exactly
 * what the Material Theme Builder emits for a given source color.
 */

// ── Color helpers ───────────────────────────────────────────────────────────

private fun Color.toHsl(): FloatArray {
    val argb = toArgb()
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val l = (maxC + minC) / 2f
    val h: Float
    val s: Float
    if (maxC == minC) {
        h = 0f; s = 0f
    } else {
        val d = maxC - minC
        s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
        h = when (maxC) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f))
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
    }
    return floatArrayOf(h, s, l)
}

private fun hsl(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r + m).coerceIn(0f, 1f),
        green = (g + m).coerceIn(0f, 1f),
        blue = (b + m).coerceIn(0f, 1f),
        alpha = 1f
    )
}

/** HSL lightness ≈ M3 "tone"; L target 0..1 maps tone 0..100. */
private fun tone(seed: Color, t: Int, chromaBoost: Float = 1f): Color {
    val hsl = seed.toHsl()
    val s = (hsl[1] * chromaBoost).coerceAtMost(1f)
    return hsl(hsl[0], s, t / 100f)
}

/** Neutral-ish chroma for surface ramps (Material neutral palette). */
private fun neutralTone(seed: Color, t: Int): Color {
    val hsl = seed.toHsl()
    // clamp chroma low (≈4%) like the Material neutral palette
    val s = (hsl[1] * 0.18f).coerceAtMost(0.04f)
    return hsl(hsl[0], s, t / 100f)
}

private fun neutralVariantTone(seed: Color, t: Int): Color {
    val hsl = seed.toHsl()
    val s = (hsl[1] * 0.30f).coerceAtMost(0.10f)
    return hsl(hsl[0], s, t / 100f)
}

// ── Dark expressive scheme ───────────────────────────────────────────────────

fun expressiveDarkScheme(accent: AccentTint, paletteStyle: com.trixsearch.hasikit.ui.theme.ThemePaletteStyle = com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.EXPRESSIVE): ColorScheme {
    // v1.1.18 (Metrolist parity): the palette style tunes the seed chroma.
    val seed = tuneSeed(AccentPalette.primary(accent), paletteStyle)
    val secondarySeed = tuneSeed(AccentPalette.secondary(accent), paletteStyle)
    val tertiarySeed = tuneSeed(AccentPalette.tertiary(accent), paletteStyle)
    val primary = tone(seed, 80)
    return darkColorScheme(
        primary = primary,
        onPrimary = neutralTone(seed, 20),
        primaryContainer = tone(seed, 30, 1.15f),
        onPrimaryContainer = tone(seed, 90),
        secondary = tone(secondarySeed, 80, 0.7f),
        onSecondary = neutralTone(secondarySeed, 20),
        secondaryContainer = tone(secondarySeed, 30, 0.7f),
        onSecondaryContainer = tone(secondarySeed, 90),
        tertiary = tone(tertiarySeed, 80, 0.8f),
        onTertiary = neutralTone(tertiarySeed, 20),
        tertiaryContainer = tone(tertiarySeed, 30, 0.8f),
        onTertiaryContainer = tone(tertiarySeed, 90),
        background = neutralTone(seed, 6),
        onBackground = neutralTone(seed, 90),
        surface = neutralTone(seed, 6),
        onSurface = neutralTone(seed, 90),
        surfaceVariant = neutralVariantTone(seed, 30),
        onSurfaceVariant = neutralVariantTone(seed, 80),
        surfaceDim = neutralTone(seed, 6),
        surfaceBright = neutralTone(seed, 24),
        surfaceContainerLowest = neutralTone(seed, 4),
        surfaceContainerLow = neutralTone(seed, 10),
        surfaceContainer = neutralTone(seed, 12),
        surfaceContainerHigh = neutralTone(seed, 17),
        surfaceContainerHighest = neutralTone(seed, 22),
        inverseSurface = neutralTone(seed, 90),
        inverseOnSurface = neutralTone(seed, 10),
        inversePrimary = tone(seed, 40),
        outline = neutralVariantTone(seed, 60),
        outlineVariant = neutralVariantTone(seed, 30),
        scrim = Color.Black,
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6)
    )
}

// ── Light expressive scheme ─────────────────────────────────────────────────

fun expressiveLightScheme(accent: AccentTint, paletteStyle: com.trixsearch.hasikit.ui.theme.ThemePaletteStyle = com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.EXPRESSIVE): ColorScheme {
    // v1.1.18 (Metrolist parity): the palette style tunes the seed chroma.
    val seed = tuneSeed(AccentPalette.primary(accent), paletteStyle)
    val secondarySeed = tuneSeed(AccentPalette.secondary(accent), paletteStyle)
    val tertiarySeed = tuneSeed(AccentPalette.tertiary(accent), paletteStyle)
    return lightColorScheme(
        primary = tone(seed, 40),
        onPrimary = Color.White,
        primaryContainer = tone(seed, 90, 1.1f),
        onPrimaryContainer = tone(seed, 10),
        secondary = tone(secondarySeed, 40, 0.7f),
        onSecondary = Color.White,
        secondaryContainer = tone(secondarySeed, 90, 0.6f),
        onSecondaryContainer = tone(secondarySeed, 10),
        tertiary = tone(tertiarySeed, 40, 0.8f),
        onTertiary = Color.White,
        tertiaryContainer = tone(tertiarySeed, 90, 0.8f),
        onTertiaryContainer = tone(tertiarySeed, 10),
        background = neutralTone(seed, 98),
        onBackground = neutralTone(seed, 10),
        surface = neutralTone(seed, 98),
        onSurface = neutralTone(seed, 10),
        surfaceVariant = neutralVariantTone(seed, 90),
        onSurfaceVariant = neutralVariantTone(seed, 30),
        surfaceDim = neutralTone(seed, 87),
        surfaceBright = Color.White,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = neutralTone(seed, 96),
        surfaceContainer = neutralTone(seed, 94),
        surfaceContainerHigh = neutralTone(seed, 92),
        surfaceContainerHighest = neutralTone(seed, 90),
        inverseSurface = neutralTone(seed, 20),
        inverseOnSurface = neutralTone(seed, 95),
        inversePrimary = tone(seed, 80),
        outline = neutralVariantTone(seed, 50),
        outlineVariant = neutralVariantTone(seed, 80),
        scrim = Color.Black,
        error = Color(0xFFBA1A1A),
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )
}
