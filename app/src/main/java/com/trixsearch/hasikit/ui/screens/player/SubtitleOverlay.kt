package com.trixsearch.hasikit.ui.screens.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trixsearch.hasikit.ui.screens.settings.SubtitleAppearance
import com.trixsearch.hasikit.ui.screens.settings.SubtitleSurface
import androidx.media3.common.text.Cue

/*
 * v1.1.6 (issue #12): the player renders subtitles through THIS Compose overlay
 * instead of Media3's built-in SubtitleView, because the built-in view cannot do
 * corner radius / custom border / per-setting opacity — the user asked for all of
 * it ("with radius or without radius, border or without radius border, or use shadow
 * instead of background which will not cover the content"). HasikitPlayer exposes
 * the live cue stream (onCues → CueGroup) and PlayerScreen hides the PlayerView's
 * own subtitle view; this overlay styles every cue with the shared SubtitleSurface —
 * the exact same widget the settings screen's live preview uses, so WYSIWYG.
 */
@Composable
fun SubtitleOverlay(
    cues: List<Cue>,
    appearance: SubtitleAppearance,
    lifted: Boolean,
    modifier: Modifier = Modifier
) {
    // v1.1.6 fix: Cue.text is a nullable Java CharSequence — null/blank cues are skipped
    val visibleCues = cues.filter { !it.text.isNullOrBlank() }
    if (visibleCues.isEmpty()) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                bottom = if (lifted) 96.dp else 36.dp,
                start = 24.dp,
                end = 24.dp
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            visibleCues.forEach { cue ->
                SubtitleSurface(
                    text = cue.text?.toString().orEmpty(),
                    appearance = appearance,
                    fontSize = 16.sp
                )
            }
        }
    }
}
