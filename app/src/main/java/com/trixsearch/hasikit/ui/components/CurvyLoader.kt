package com.trixsearch.hasikit.ui.components

import androidx.compose.animation.core.animateFloat

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

/**
 * v1.1.20 — the SLOW single-arc loader (X / YouTube style). The wavy Material
 * indicator spins fast and reads as "system busy"; buffering wants a calm,
 * continuous sweep — one 270° round-cap arc, one full turn every ~1.8 s
 * (request: "make the speed of the loader slow, it is moving too fast").
 */
@Composable
fun SlowArcLoader(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    strokeWidth: Dp = 3.dp,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "slowArc")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                durationMillis = 1800,
                easing = androidx.compose.animation.core.LinearEasing
            ),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        ),
        label = "angle"
    )
    androidx.compose.foundation.Canvas(modifier = modifier.size(size)) {
        val stroke = strokeWidth.toPx()
        val inset = stroke / 2 + 1.dp.toPx()
        drawArc(
            color = color,
            startAngle = angle - 45f,
            sweepAngle = 270f,
            useCenter = false,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            ),
            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
            size = androidx.compose.ui.geometry.Size(
                this.size.width - inset * 2,
                this.size.height - inset * 2
            )
        )
    }
}
