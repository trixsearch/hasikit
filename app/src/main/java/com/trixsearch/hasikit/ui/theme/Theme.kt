package com.trixsearch.hasikit.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

enum class AppTheme { SYSTEM, LIGHT, DARK }

/**
 * v1.1.7 (issue #15 pt.18): Metrolist-style dynamic theme bus.
 *
 * Request: "see in the Metrolist, it gives a color theme to each of its song, in
 * the theme give an option to get random, which will do the same and randomly
 * change the theme same as metrolist".
 *
 * When the user picks the RANDOM accent (Settings → Appearance), MainActivity
 * stops using the persisted accent and subscribes to this bus instead; every
 * video that opens rolls a NEW accent. The roll is HASH-stable — the same video
 * always lands on the same palette (like Metrolist's per-song colors), while
 * opening a different video re-themes the whole app live.
 */
object RandomThemeBus {
    private val palette = listOf(
        AccentTint.PURPLE, AccentTint.PINK, AccentTint.ORANGE, AccentTint.BLUE,
        AccentTint.TEAL, AccentTint.GREEN, AccentTint.RED, AccentTint.INDIGO, AccentTint.AMBER
    )
    private val _accent = kotlinx.coroutines.flow.MutableStateFlow(AccentTint.PURPLE)
    /** The accent currently in effect while RANDOM mode is on. */
    val accent: kotlinx.coroutines.flow.StateFlow<AccentTint> = _accent

    /** Roll the accent for a video — deterministic per videoId. */
    fun roll(videoId: String) {
        val index = kotlin.math.abs(videoId.hashCode()) % palette.size
        _accent.value = palette[index]
    }

    /** Seed from the persisted key at startup so RANDOM survives restarts. */
    fun seed(videoId: String) = roll(videoId)
}

/*
 * v1.1.4 theme styles (request: make the m3.material.io / PixelPlayerOSS spec
 * theme the DEFAULT "with the same tint this project have, however anybody can
 * change the theme accordingly"):
 *
 *  - EXPRESSIVE (default): the full Material 3 token set generated from the
 *    selected accent seed (M3Schemes.kt) + M3 expressive typography and shapes —
 *    the m3.spec.io baseline look, tinted with the app's Pixel Purple by default.
 *  - GLASS: the v1.1.2/v1.1.3 glass morphism look (MovieDex reference) — kept as
 *    a selectable option so the previous look remains available.
 *
 * Both styles follow the SAME accent tint and light/dark mode, so the accent
 * picker and the mode selector keep working in either style.
 */
enum class ThemeStyle(val key: String) {
    EXPRESSIVE("expressive"),
    GLASS("glass");

    companion object {
        fun fromKey(key: String?): ThemeStyle =
            entries.firstOrNull { it.key == key } ?: EXPRESSIVE
    }
}

private fun darkScheme(accent: AccentTint): ColorScheme {
    val base = AccentPalette.darkBackground(accent)
    return darkColorScheme(
        primary = AccentPalette.primary(accent),
        onPrimary = if (accent == AccentTint.AMBER || accent == AccentTint.ORANGE) Color(0xFF1A1200) else PixelWhite,
        primaryContainer = AccentPalette.darkSurfaceVariant(accent),
        onPrimaryContainer = AccentPalette.darkOnSurface(accent),
        secondary = AccentPalette.secondary(accent),
        onSecondary = PixelWhite,
        secondaryContainer = AccentPalette.primary(accent).copy(alpha = 0.28f),
        onSecondaryContainer = AccentPalette.darkOnSurface(accent),
        tertiary = AccentPalette.tertiary(accent),
        onTertiary = PixelBlack,
        background = base,
        onBackground = PixelWhite,
        surface = AccentPalette.darkSurface(accent),
        onSurface = AccentPalette.darkOnSurface(accent),
        surfaceVariant = AccentPalette.darkSurfaceVariant(accent),
        onSurfaceVariant = AccentPalette.darkOnSurface(accent).copy(alpha = 0.72f),
        outline = AccentPalette.darkOutline(accent),
        error = Color(0xFFFF5252),
        onError = PixelWhite
    )
}

private fun lightScheme(accent: AccentTint): ColorScheme = lightColorScheme(
    primary = AccentPalette.lightPrimary(accent),
    onPrimary = PixelWhite,
    primaryContainer = AccentPalette.lightPrimary(accent).copy(alpha = 0.16f),
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = AccentPalette.secondary(accent),
    onSecondary = PixelBlack,
    secondaryContainer = AccentPalette.secondary(accent).copy(alpha = 0.15f),
    onSecondaryContainer = AccentPalette.secondary(accent).copy(alpha = 0.85f),
    tertiary = AccentPalette.tertiary(accent),
    onTertiary = PixelBlack,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutline.copy(alpha = 0.6f),
    surfaceTint = AccentPalette.lightPrimary(accent),
    error = Color(0xFFD32F2F),
    onError = PixelWhite
)

/** Glass morphism shape scale (MovieDex / PixelPlayerOSS reference). */
val PixelShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

/** M3 Expressive shape scale — larger, softer radii per the expressive spec. */
val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

@Composable
fun HasikitTheme(
    appTheme: AppTheme = AppTheme.DARK,
    accent: AccentTint = AccentTint.PURPLE,
    style: ThemeStyle = ThemeStyle.EXPRESSIVE,
    content: @Composable () -> Unit
) {
    val useDark = when (appTheme) {
        AppTheme.DARK -> true
        AppTheme.LIGHT -> false
        AppTheme.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = when (style) {
        ThemeStyle.EXPRESSIVE ->
            if (useDark) expressiveDarkScheme(accent) else expressiveLightScheme(accent)
        ThemeStyle.GLASS ->
            if (useDark) darkScheme(accent) else lightScheme(accent)
    }
    val typography = if (style == ThemeStyle.EXPRESSIVE) ExpressiveTypography else Typography
    val shapes = if (style == ThemeStyle.EXPRESSIVE) ExpressiveShapes else PixelShapes
    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        shapes = shapes,
        content = content
    )
}

/** ARGB hex of a color — used to persist the accent selection. */
fun Color.hex(): String = Integer.toHexString(toArgb())
