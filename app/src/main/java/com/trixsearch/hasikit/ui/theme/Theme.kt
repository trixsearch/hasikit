package com.trixsearch.hasikit.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class AppTheme { SYSTEM, LIGHT, DARK }

/*
 * v1.1.2 Pixel theme — the color schemes mirror PixelPlayerOSS's Theme.kt
 * (dark: purple background/surface + AB47BC primary + F06292 pink + FF8A65 orange;
 * light: lavender surfaces + 6C4FF5 primary) with the same shape scale
 * (8 / 16 / 24 dp). Everything else in the app picks the colors up automatically
 * through MaterialTheme.colorScheme.
 */
private val DarkColorScheme = darkColorScheme(
    primary = PixelPurplePrimary,
    onPrimary = PixelWhite,
    primaryContainer = PixelSurface,
    onPrimaryContainer = PixelLightPurple,
    secondary = PixelPink,
    onSecondary = PixelWhite,
    secondaryContainer = PixelPurplePrimary.copy(alpha = 0.28f),
    onSecondaryContainer = PixelLightPurple,
    tertiary = PixelOrange,
    onTertiary = PixelBlack,
    background = PixelPurpleDark,
    onBackground = PixelWhite,
    surface = PixelSurface,
    onSurface = PixelLightPurple,
    surfaceVariant = PixelSurfaceVariant,
    onSurfaceVariant = PixelLightPurple.copy(alpha = 0.72f),
    outline = PixelDarkOutline,
    error = Color(0xFFFF5252),
    onError = PixelWhite
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = PixelWhite,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = PixelPink,
    onSecondary = PixelWhite,
    secondaryContainer = PixelPink.copy(alpha = 0.15f),
    onSecondaryContainer = PixelPink.copy(alpha = 0.85f),
    tertiary = PixelOrange,
    onTertiary = PixelBlack,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutline.copy(alpha = 0.6f),
    surfaceTint = LightPrimary,
    error = Color(0xFFD32F2F),
    onError = PixelWhite
)

/** PixelPlayerOSS shape scale. */
val PixelShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun HasikitTheme(
    appTheme: AppTheme = AppTheme.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (appTheme) {
        AppTheme.DARK -> true
        AppTheme.LIGHT -> false
        AppTheme.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) DarkColorScheme else LightColorScheme,
        typography = Typography,
        shapes = PixelShapes,
        content = content
    )
}
