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

/*
 * v1.1.3 glass morphism theme (MovieDex reference):
 *  - HasikitTheme now takes the selected ACCENT TINT (Settings → Appearance →
 *    Accent Color) and derives the whole scheme from it, exactly like
 *    MovieDex's ThemeProvider (ColorScheme.fromSeed with a custom primary).
 *  - "Pixel Purple" (the v1.1.2 Pixel pack palette) is simply the default
 *    accent — so the default look is unchanged, but the user can now tint the
 *    app any of 9 colors.
 *  - Surfaces stay translucent-glass: the screens draw them with alpha, and
 *    Theme.kt keeps the background/surface bases of the Pixel pack per accent.
 *  - Shape scale (8 / 16 / 24) unchanged from the Pixel pack.
 */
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

/** PixelPlayerOSS shape scale — kept for the glass cards and sheets. */
val PixelShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun HasikitTheme(
    appTheme: AppTheme = AppTheme.DARK,
    accent: AccentTint = AccentTint.PURPLE,
    content: @Composable () -> Unit
) {
    val useDark = when (appTheme) {
        AppTheme.DARK -> true
        AppTheme.LIGHT -> false
        AppTheme.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) darkScheme(accent) else lightScheme(accent),
        typography = Typography,
        shapes = PixelShapes,
        content = content
    )
}

/** ARGB hex of a color — used to persist the accent selection. */
fun Color.hex(): String = Integer.toHexString(toArgb())
