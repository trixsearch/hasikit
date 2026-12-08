package com.trixsearch.hasikit.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/*
 * v1.1.5: Material 3 EXPRESSIVE slider (request: "use
 * https://m3.material.io/blog/building-with-m3-expressive the expressive things only,
 * change all the components of this from app bar, slider …").
 *
 * The M3 Expressive slider's signature is the WAVY active track that ripples while
 * you drag. This is the stock Material3 Slider (unchanged gesture/a11y behaviour)
 * with a custom track that draws:
 *   - inactive track → straight rounded bar (surfaceVariant)
 *   - active track  → animated sine wave in the primary color
 * plus a larger pill thumb. Used by the player seek bar, the Advanced Settings
 * search-history slider and the new Sanskrit vibration-intensity selector.
 */

private const val SLIDER_WAVE_PHASE_MS = 1100

@Composable
fun WavySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
    stroke: androidx.compose.ui.unit.Dp = 4.dp,
    wavelength: androidx.compose.ui.unit.Dp = 26.dp
) {
    val wavePhase by rememberInfiniteTransition(label = "wavySlider").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = SLIDER_WAVE_PHASE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavySliderPhase"
    )

    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        thumb = {
            // M3 expressive pill thumb — larger dot with a soft outline ring
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .background(color, CircleShape)
                    .border(3.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {}
        },
        track = { sliderState ->
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
            ) {
                val w = size.width
                val h = size.height
                val mid = h / 2f
                val strokePx = stroke.toPx()
                val wavelengthPx = wavelength.toPx()
                val start = valueRange.start
                val end = valueRange.endInclusive
                val fraction = (((sliderState.value - start) / (end - start)) * 10_000f).toInt() / 10_000f

                // Inactive track — full-width straight bar
                drawLine(
                    color = trackColor,
                    start = Offset(0f, mid),
                    end = Offset(w, mid),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )

                // Active track — the M3 Expressive animated sine wave
                val span = w * fraction
                if (span > strokePx) {
                    val phase = wavePhase * 2f * Math.PI.toFloat()
                    val ampPx = (h / 2f - strokePx / 2f - 2f) * 0.9f
                    val path = Path()
                    var started = false
                    var x = 0f
                    val step = wavelengthPx / 14f
                    while (x <= span + step) {
                        val cx = x.coerceAtMost(span)
                        val y = mid + ampPx * kotlin.math.sin(
                            2f * Math.PI.toFloat() * cx / wavelengthPx + phase
                        )
                        if (!started) {
                            path.moveTo(cx, y)
                            started = true
                        } else {
                            path.lineTo(cx, y)
                        }
                        x += step
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }
        }
    )
}
