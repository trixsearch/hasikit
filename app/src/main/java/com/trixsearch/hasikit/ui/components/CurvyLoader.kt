package com.trixsearch.hasikit.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * v1.1.3 shipped the ZigZag loader (pixel pack). v1.1.4 replaces it with the
 * Material 3 Expressive WAVY indicators the maintainer asked for:
 * "the zigzag loader I told you is the actually LinearWavyProgressIndicator …
 * if there is no space use CircularWavyProgressIndicator with pixel theme with
 * Wavy one" (m3.material.io/components/progress-indicators).
 *
 * CurvyLoader/ZigZagLoader were the "no space" spinners (inline rows, buttons,
 * connecting states) — so they now delegate to CircularWavyProgressIndicator.
 * Every existing call site therefore renders the wavy pixel look unchanged in
 * API. Wide places use LinearWavyProgressIndicator directly (download rows,
 * cards, dialogs).
 */
@Composable
fun CurvyLoader(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    strokeWidth: Dp = 3.dp,
    color: Color? = null,
    trackColor: Color? = null
) {
    CircularWavyProgressIndicator(
        progress = null,
        modifier = modifier,
        diameter = size,
        strokeWidth = strokeWidth,
        color = color ?: MaterialTheme.colorScheme.primary,
        trackColor = trackColor ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    )
}

/** Kept for source compatibility — same delegation. */
@Composable
fun ZigZagLoader(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    strokeWidth: Dp = 3.dp,
    color: Color? = null,
    trackColor: Color? = null
) = CurvyLoader(modifier = modifier, size = size, strokeWidth = strokeWidth, color = color, trackColor = trackColor)
