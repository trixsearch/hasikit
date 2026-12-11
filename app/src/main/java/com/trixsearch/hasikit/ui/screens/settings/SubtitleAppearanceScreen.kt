package com.trixsearch.hasikit.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.navigation.NavController
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/*
 * v1.1.6 (issue #12): SUBTITLE APPEARANCE — "i want subtitles opacity to be managed
 * from advance settings with how I want to customise Subs, like right now they are
 * white Text over Black background, i want it without background or with background,
 * with radius or without radius, border or without radius border, or use shadow instead
 * of background which will not cover the content, also which color text would be and
 * how much bigger the font should be. Also to measure all of this give a sample pop up
 * example in real time so a person can see what actually is he selecting."
 *
 * One DataStore-backed config drives BOTH the live preview in these settings and the
 * actual player overlay (SubtitleOverlay in the player package renders cues with the
 * same styling, so what you preview is EXACTLY what plays).
 */

object SubtitleAppearanceStore {
    val KEY_SHOW_BG = booleanPreferencesKey("subtitle_show_background")
    val KEY_BG_COLOR = longPreferencesKey("subtitle_background_color")
    val KEY_BG_OPACITY = floatPreferencesKey("subtitle_background_opacity")
    val KEY_RADIUS = intPreferencesKey("subtitle_corner_radius")
    val KEY_SHOW_BORDER = booleanPreferencesKey("subtitle_show_border")
    val KEY_BORDER_WIDTH = intPreferencesKey("subtitle_border_width")
    val KEY_USE_SHADOW = booleanPreferencesKey("subtitle_use_shadow")
    val KEY_TEXT_COLOR = longPreferencesKey("subtitle_text_color")
    val KEY_FONT_SCALE = floatPreferencesKey("subtitle_font_scale")

    /** The defaults reproduce the classic look: white text over black background. */
    val DEFAULTS = SubtitleAppearance(
        showBackground = true,
        backgroundColor = 0xFF000000,
        backgroundOpacity = 0.75f,
        cornerRadiusDp = 2,
        showBorder = false,
        borderWidthDp = 1,
        useShadow = false,
        textColor = 0xFFFFFFFF,
        fontScale = 1f
    )

    fun read(prefs: androidx.datastore.preferences.core.Preferences): SubtitleAppearance = SubtitleAppearance(
        showBackground = prefs[KEY_SHOW_BG] ?: DEFAULTS.showBackground,
        backgroundColor = prefs[KEY_BG_COLOR] ?: DEFAULTS.backgroundColor,
        backgroundOpacity = prefs[KEY_BG_OPACITY] ?: DEFAULTS.backgroundOpacity,
        cornerRadiusDp = prefs[KEY_RADIUS] ?: DEFAULTS.cornerRadiusDp,
        showBorder = prefs[KEY_SHOW_BORDER] ?: DEFAULTS.showBorder,
        borderWidthDp = prefs[KEY_BORDER_WIDTH] ?: DEFAULTS.borderWidthDp,
        useShadow = prefs[KEY_USE_SHADOW] ?: DEFAULTS.useShadow,
        textColor = prefs[KEY_TEXT_COLOR] ?: DEFAULTS.textColor,
        fontScale = prefs[KEY_FONT_SCALE] ?: DEFAULTS.fontScale
    )
}

data class SubtitleAppearance(
    val showBackground: Boolean,
    val backgroundColor: Long,
    val backgroundOpacity: Float,
    val cornerRadiusDp: Int,
    val showBorder: Boolean,
    val borderWidthDp: Int,
    val useShadow: Boolean,
    val textColor: Long,
    val fontScale: Float
)

/** Text color palette offered in the settings screen. */
val SUBTITLE_TEXT_COLORS = listOf(
    0xFFFFFFFF to "White",
    0xFFFFFF00 to "Yellow",
    0xFF00E5FF to "Cyan",
    0xFF4FC3F7 to "Light Blue",
    0xFFFFEB3B to "Amber",
    0xFFB39DDB to "Lavender",
    0xFF69F0AE to "Mint",
    0xFF000000 to "Black"
)

/** Background palette (the opacity slider transparencies them live). */
val SUBTITLE_BG_COLORS = listOf(
    0xFF000000 to "Black",
    0xFF263238 to "Dark Grey",
    0xFF37474F to "Slate",
    0xFF4E342E to "Brown",
    0xFF1B5E20 to "Dark Green",
    0xFFFFFFFF to "White"
)

/**
 * The single styling surface used by BOTH the live preview here and the player
 * overlay: background on/off (+ color + opacity), corner radius, TEXT BORDER
 * (an outline STROKE drawn around the letters — v1.1.12 clarification: "Border
 * radius of subtitles doesn't mean background box border, that means border
 * around the text so the text is covering itself with a little bit thick border
 * with changing strength"), soft shadow instead of a background, text color and
 * font scale.
 *
 * The stroke is drawn as a separate Text layer UNDER the filled text (Compose has
 * no fill+stroke text in one pass) — same layout, so the two layers align exactly.
 * The stroke color auto-contrasts with the text color (dark text → white outline,
 * light text → black outline) so the outline is always visible.
 */
@Composable
fun SubtitleSurface(
    text: String,
    appearance: SubtitleAppearance,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = 16.sp
) {
    val shape = if (appearance.cornerRadiusDp > 0) RoundedCornerShape(appearance.cornerRadiusDp.dp) else RoundedCornerShape(0.dp)
    val textColor = Color(appearance.textColor)
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Auto-contrast outline color — the "thick border" that covers the text itself.
    // Relative luminance (WCAG) — manual so no ui-graphics API version dependency.
    val lum = 0.2126f * textColor.red + 0.7152f * textColor.green + 0.0722f * textColor.blue
    val outlineColor = if (lum > 0.5f) Color.Black else Color.White
    val styled: Modifier = Modifier
        .then(
            if (appearance.showBackground && !appearance.useShadow) {
                Modifier.background(
                    Color(appearance.backgroundColor).copy(alpha = appearance.backgroundOpacity),
                    shape
                )
            } else Modifier
        )
        .then(if (appearance.useShadow) Modifier.shadow(6.dp, shape, clip = false) else Modifier)
        .padding(horizontal = 8.dp, vertical = 3.dp)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (appearance.showBorder) {
            // STROKE layer — drawn first (underneath): the outline around each glyph,
            // width adjustable 1..6 dp ("its changing strength").
            Text(
                text = text,
                color = outlineColor,
                fontSize = fontSize * appearance.fontScale,
                fontWeight = FontWeight.SemiBold,
                style = androidx.compose.ui.text.TextStyle(
                    drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = with(density) { appearance.borderWidthDp.dp.toPx() }
                    )
                ),
                modifier = styled
            )
        }
        // FILL layer — the actual letters, rendered on top of the outline.
        Text(
            text = text,
            color = textColor,
            fontSize = fontSize * appearance.fontScale,
            fontWeight = FontWeight.SemiBold,
            modifier = styled
        )
    }
}

@Composable
fun SubtitleAppearanceScreen(navController: NavController) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val appearance by context.settingsDataStore.data
        .map { SubtitleAppearanceStore.read(it) }
        .collectAsState(initial = SubtitleAppearanceStore.DEFAULTS)

    fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        scope.launch { context.settingsDataStore.edit(block) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Subtitle Appearance", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        update { it.clear() }
                    }) { Icon(Icons.Default.Restore, "Reset to defaults") }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ── LIVE PREVIEW — "give a sample pop up example in real time so a person
            // can see what actually is he selecting": a mini video frame with the
            // current styling applied to a sample line, updating on EVERY change.
            item {
                Column {
                    Text("Live Preview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color(0xFF37474F),
                                        Color(0xFF102027),
                                        Color(0xFF263238)
                                    )
                                ),
                                RoundedCornerShape(12.dp)
                            ),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        SubtitleSurface(
                            text = "\"This is how your subtitles will look.\"",
                            appearance = appearance,
                            modifier = Modifier.padding(bottom = 14.dp)
                        )
                    }
                }
            }

            // Background on/off + opacity + color
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Background", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Switch(checked = appearance.showBackground && !appearance.useShadow, onCheckedChange = {
                            update { p ->
                                p[SubtitleAppearanceStore.KEY_SHOW_BG] = it
                                if (it) p[SubtitleAppearanceStore.KEY_USE_SHADOW] = false
                            }
                        })
                    }
                    if (appearance.showBackground && !appearance.useShadow) {
                        Text("Opacity — ${"%.0f".format(appearance.backgroundOpacity * 100)}%", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = appearance.backgroundOpacity,
                            onValueChange = { v -> update { p -> p[SubtitleAppearanceStore.KEY_BG_OPACITY] = v } },
                            valueRange = 0.05f..1f
                        )
                        Text("Background Color", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            SUBTITLE_BG_COLORS.forEach { (color, _) ->
                                Box(
                                    modifier = Modifier
                                        .width(36.dp)
                                        .height(36.dp)
                                        .background(
                                            Color(color).copy(alpha = appearance.backgroundOpacity),
                                            RoundedCornerShape(8.dp)
                                        )
                                        .border(
                                            2.dp,
                                            if (appearance.backgroundColor == color) MaterialTheme.colorScheme.primary else Color.Transparent,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickableNoIndication {
                                            update { p -> p[SubtitleAppearanceStore.KEY_BG_COLOR] = color }
                                        }
                                )
                            }
                        }
                    }
                }
            }

            // Shadow instead of background — "use shadow instead of background which
            // will not cover the content"
            item {
                ListItem(
                    headlineContent = { Text("Shadow Instead of Background", fontWeight = FontWeight.Medium) },
                    supportingContent = { Text("Soft drop shadow — nothing covers the video content") },
                    trailingContent = {
                        Switch(checked = appearance.useShadow, onCheckedChange = {
                            update { p ->
                                p[SubtitleAppearanceStore.KEY_USE_SHADOW] = it
                                if (it) p[SubtitleAppearanceStore.KEY_SHOW_BG] = false
                            }
                        })
                    }
                )
            }

            // Corner radius
            item {
                Column {
                    Text("Corner Radius — ${appearance.cornerRadiusDp}dp", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Slider(
                        value = appearance.cornerRadiusDp.toFloat(),
                        onValueChange = { v -> update { p -> p[SubtitleAppearanceStore.KEY_RADIUS] = v.toInt() } },
                        valueRange = 0f..16f
                    )
                }
            }

            // Text border — an outline STROKE around the letters themselves
            // (v1.1.12: NOT the background box border the user originally meant).
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Text Border (Outline)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Switch(checked = appearance.showBorder, onCheckedChange = { update { p -> p[SubtitleAppearanceStore.KEY_SHOW_BORDER] = it } })
                    }
                    if (appearance.showBorder) {
                        Text("The letters cover themselves with a thick outline — strength adjustable", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Outline Strength — ${appearance.borderWidthDp}dp", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = appearance.borderWidthDp.toFloat(),
                            onValueChange = { v -> update { p -> p[SubtitleAppearanceStore.KEY_BORDER_WIDTH] = v.toInt() } },
                            valueRange = 1f..6f
                        )
                    }
                }
            }

            // Text color
            item {
                Column {
                    Text("Text Color", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SUBTITLE_TEXT_COLORS.forEach { (color, _) ->
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(36.dp)
                                    .background(Color(color), RoundedCornerShape(8.dp))
                                    .border(
                                        2.dp,
                                        if (appearance.textColor == color) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickableNoIndication {
                                        update { p -> p[SubtitleAppearanceStore.KEY_TEXT_COLOR] = color }
                                    }
                            )
                        }
                    }
                }
            }

            // Font scale
            item {
                Column {
                    Text("Font Size — ${"%.0f".format(appearance.fontScale * 100)}%", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Slider(
                        value = appearance.fontScale,
                        onValueChange = { v -> update { p -> p[SubtitleAppearanceStore.KEY_FONT_SCALE] = v } },
                        valueRange = 0.75f..2f
                    )
                }
            }

            item {
                TextButton(onClick = { update { it.clear() } }) { Text("Reset to Defaults") }
            }
        }
    }
}

/** Clickable without ripple for the color swatches. */
private fun Modifier.clickableNoIndication(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
        indication = null,
        onClick = onClick
    )
