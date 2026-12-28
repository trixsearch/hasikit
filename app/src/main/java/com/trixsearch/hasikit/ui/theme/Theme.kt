package com.trixsearch.hasikit.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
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

private fun darkScheme(accent: AccentTint, paletteStyle: ThemePaletteStyle = ThemePaletteStyle.EXPRESSIVE): ColorScheme {
    val primary = tuneSeed(AccentPalette.primary(accent), paletteStyle)
    val secondary = tuneSeed(AccentPalette.secondary(accent), paletteStyle)
    val tertiary = tuneSeed(AccentPalette.tertiary(accent), paletteStyle)
    val base = AccentPalette.darkBackground(accent)
    return darkColorScheme(
        primary = primary,
        onPrimary = if (accent == AccentTint.AMBER || accent == AccentTint.ORANGE) Color(0xFF1A1200) else PixelWhite,
        primaryContainer = AccentPalette.darkSurfaceVariant(accent),
        onPrimaryContainer = AccentPalette.darkOnSurface(accent),
        secondary = secondary,
        onSecondary = PixelWhite,
        secondaryContainer = primary.copy(alpha = 0.28f),
        onSecondaryContainer = AccentPalette.darkOnSurface(accent),
        tertiary = tertiary,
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

private fun lightScheme(accent: AccentTint, paletteStyle: ThemePaletteStyle = ThemePaletteStyle.EXPRESSIVE): ColorScheme {
    val primary = tuneSeed(AccentPalette.lightPrimary(accent), paletteStyle)
    val secondary = tuneSeed(AccentPalette.secondary(accent), paletteStyle)
    val tertiary = tuneSeed(AccentPalette.tertiary(accent), paletteStyle)
    return lightColorScheme(
        primary = primary,
        onPrimary = PixelWhite,
        primaryContainer = primary.copy(alpha = 0.16f),
        onPrimaryContainer = LightOnPrimaryContainer,
        secondary = secondary,
        onSecondary = PixelBlack,
        secondaryContainer = secondary.copy(alpha = 0.15f),
        onSecondaryContainer = secondary.copy(alpha = 0.85f),
        tertiary = tertiary,
        onTertiary = PixelBlack,
        background = LightBackground,
        onBackground = LightOnSurface,
        surface = LightSurface,
        onSurface = LightOnSurface,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightOnSurfaceVariant,
        outline = LightOutline,
        outlineVariant = LightOutline.copy(alpha = 0.6f),
        surfaceTint = primary,
        error = Color(0xFFD32F2F),
        onError = PixelWhite
    )
}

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

/**
 * v1.1.13 (Metrolist parity): the app-wide font options ("they have changing of
 * font options, so I want that too").
 *
 * v1.1.14 ("changing of fonts is not working"): the v1.1.13 picker offered only
 * Android's generic families (SansSerif IS Roboto — the system default — so
 * picking "Sans" changed nothing at all, and "Cursive" falls back to the default
 * on most devices). The picker now offers REAL bundled faces — Inter, Poppins,
 * Manrope, Nunito (all SIL OFL, files in res/font, licenses in
 * app/FONT-LICENSES.md) — every one visibly different from the system font, in
 * every weight (variable fonts; Poppins ships Regular + SemiBold files). Plus
 * LOCAL: a .ttf/.otf imported from device storage (see Settings → Appearance).
 */
enum class AppFont(val key: String, val label: String, val family: androidx.compose.ui.text.font.FontFamily?) {
    SYSTEM("system", "System", null),
    INTER("inter", "Inter", androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.inter, androidx.compose.ui.text.font.FontWeight.Normal),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.inter, androidx.compose.ui.text.font.FontWeight.Medium),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.inter, androidx.compose.ui.text.font.FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.inter, androidx.compose.ui.text.font.FontWeight.Bold)
    )),
    POPPINS("poppins", "Poppins", androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.poppins, androidx.compose.ui.text.font.FontWeight.Normal),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.poppins_semibold, androidx.compose.ui.text.font.FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.poppins_semibold, androidx.compose.ui.text.font.FontWeight.Bold)
    )),
    MANROPE("manrope", "Manrope", androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.manrope, androidx.compose.ui.text.font.FontWeight.Normal),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.manrope, androidx.compose.ui.text.font.FontWeight.Medium),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.manrope, androidx.compose.ui.text.font.FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.manrope, androidx.compose.ui.text.font.FontWeight.Bold)
    )),
    NUNITO("nunito", "Nunito", androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.nunito, androidx.compose.ui.text.font.FontWeight.Normal),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.nunito, androidx.compose.ui.text.font.FontWeight.Medium),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.nunito, androidx.compose.ui.text.font.FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(com.trixsearch.hasikit.R.font.nunito, androidx.compose.ui.text.font.FontWeight.Bold)
    )),
    // v1.1.14: a font imported from device storage — the family resolves at
    // runtime from the copied file (HasikitTheme localFontFile parameter);
    // null here means "fall back to system" when no valid file is present.
    LOCAL("local", "Imported font", null);

    companion object {
        fun fromKey(key: String?): AppFont = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/**
 * v1.1.13: applies the selected app font across a typography (SYSTEM keeps as-is).
 * v1.1.14: LOCAL fonts resolve at runtime — [localFontFamily] (built from the
 * imported file) takes precedence for the LOCAL selection; a missing/invalid
 * file falls back to the untouched system typography.
 */
private fun androidx.compose.material3.Typography.withAppFont(
    font: AppFont,
    localFontFamily: androidx.compose.ui.text.font.FontFamily? = null
): androidx.compose.material3.Typography {
    val family = when (font) {
        AppFont.LOCAL -> localFontFamily ?: return this
        else -> font.family ?: return this
    }
    return androidx.compose.material3.Typography(
        displayLarge = displayLarge.copy(fontFamily = family),
        displayMedium = displayMedium.copy(fontFamily = family),
        displaySmall = displaySmall.copy(fontFamily = family),
        headlineLarge = headlineLarge.copy(fontFamily = family),
        headlineMedium = headlineMedium.copy(fontFamily = family),
        headlineSmall = headlineSmall.copy(fontFamily = family),
        titleLarge = titleLarge.copy(fontFamily = family),
        titleMedium = titleMedium.copy(fontFamily = family),
        titleSmall = titleSmall.copy(fontFamily = family),
        bodyLarge = bodyLarge.copy(fontFamily = family),
        bodyMedium = bodyMedium.copy(fontFamily = family),
        bodySmall = bodySmall.copy(fontFamily = family),
        labelLarge = labelLarge.copy(fontFamily = family),
        labelMedium = labelMedium.copy(fontFamily = family),
        labelSmall = labelSmall.copy(fontFamily = family)
    )
}

/**
 * v1.1.14: the FontFamily for a user-imported font file (Settings → Appearance
 * → Font → Import from device). Compose's Font(File) loads any .ttf/.otf from
 * app storage; an unreadable/missing file yields null (system fallback).
 */
fun importedFontFamily(file: java.io.File?): androidx.compose.ui.text.font.FontFamily? {
    if (file == null || !file.exists() || file.length() == 0L) return null
    return runCatching {
        androidx.compose.ui.text.font.FontFamily(
            androidx.compose.ui.text.font.Font(file)
        )
    }.getOrNull()
}

/**
 * v1.1.18 (Metrolist parity — "copy ALL the appearance options: palette style…"):
 * how the accent seed is tuned before the scheme is generated, mirroring
 * Metrolist's ThemePaletteStyle choices:
 *  - TONAL_SPOT — the calm M3 default (accent chroma slightly tamed)
 *  - VIBRANT   — fully saturated, punchy primary
 *  - EXPRESSIVE — a hue-rotated secondary accent (the shipped default look)
 *  - MONOCHROME — near-gray, colorless surfaces
 *  - NEUTRAL   — low-chroma, muted
 */
enum class ThemePaletteStyle(val key: String) {
    TONAL_SPOT("tonal_spot"),
    VIBRANT("vibrant"),
    EXPRESSIVE("expressive"),
    MONOCHROME("monochrome"),
    NEUTRAL("neutral");

    companion object {
        fun fromKey(key: String?): ThemePaletteStyle =
            entries.firstOrNull { it.key == key } ?: EXPRESSIVE
    }
}

/** v1.1.18: tune an accent seed per palette style (HSV domain — simple, safe). */
internal fun tuneSeed(color: Color, style: ThemePaletteStyle): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    when (style) {
        ThemePaletteStyle.TONAL_SPOT -> hsv[1] = hsv[1] * 0.72f + 0.10f
        ThemePaletteStyle.VIBRANT -> hsv[1] = hsv[1].coerceAtLeast(0.85f)
        ThemePaletteStyle.EXPRESSIVE -> { /* the default look, untouched */ }
        ThemePaletteStyle.MONOCHROME -> hsv[1] = hsv[1] * 0.10f
        ThemePaletteStyle.NEUTRAL -> hsv[1] = hsv[1] * 0.35f
    }
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
fun HasikitTheme(
    appTheme: AppTheme = AppTheme.DARK,
    accent: AccentTint = AccentTint.PURPLE,
    style: ThemeStyle = ThemeStyle.EXPRESSIVE,
    // v1.1.13 (Metrolist parity): Material You wallpaper colors (Android 12+) and
    // the app-wide font — both off by default, editable in Settings → Appearance.
    dynamicColor: Boolean = false,
    appFont: AppFont = AppFont.SYSTEM,
    // v1.1.14: the imported-font file backing the LOCAL selection (Settings →
    // Appearance → Font → Import from device). Null = system fallback.
    localFontFile: java.io.File? = null,
    // v1.1.18 (Metrolist parity): the palette style tuning the accent seeds.
    paletteStyle: ThemePaletteStyle = ThemePaletteStyle.EXPRESSIVE,
    content: @Composable () -> Unit
) {
    val useDark = when (appTheme) {
        AppTheme.DARK -> true
        AppTheme.LIGHT -> false
        AppTheme.SYSTEM -> isSystemInDarkTheme()
    }
    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // v1.1.18: the palette style tunes the accent SEEDS inside the generators
    // (skipped while Material You owns the colors — the wallpaper wins, exactly
    // like Metrolist).
    val colorScheme = when {
        useDynamic -> if (useDark) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        style == ThemeStyle.EXPRESSIVE ->
            if (useDark) expressiveDarkScheme(accent, paletteStyle) else expressiveLightScheme(accent, paletteStyle)
        else -> if (useDark) darkScheme(accent, paletteStyle) else lightScheme(accent, paletteStyle)
    }
    val baseTypography = if (style == ThemeStyle.EXPRESSIVE) ExpressiveTypography else Typography
    // v1.1.14: remember the imported family so a LOCAL selection re-resolves only
    // when the file actually changes (new import), not on every recomposition.
    val localFamily = remember(localFontFile?.absolutePath) { importedFontFamily(localFontFile) }
    val typography = baseTypography.withAppFont(appFont, localFamily)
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
