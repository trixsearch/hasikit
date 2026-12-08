package com.trixsearch.hasikit.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * v1.1.4 Wavy progress indicators (request: "the zigzag loader I told you is the
 * actually LinearWavyProgressIndicator … use CircularWavyProgressIndicator with pixel
 * theme with Wavy one", see m3.material.io/components/progress-indicators).
 *
 * v1.1.5 FIX: the wave rendered as a STRAIGHT line on device (request: "I see
 * LinearWavyProgressIndicator bar, but the line that shows it lacks is straight") —
 * the old canvas was only stroke*2.2 ≈ 9dp tall and the amplitude was further
 * damped by progress (0.3+0.7p), so the sine never became visible. Now the canvas
 * is at least 14dp tall, amplitude fills the full half-height and stays constant
 * while animating — the m3.material.io loading-indicator wave is clearly readable.
 *
 *  - LinearWavyProgressIndicator  — use where there is WIDTH/space (download rows,
 *    cards, dialogs). Sine-wave stroke, faint straight track + stop indicator dot
 *    at the track end.
 *  - CircularWavyProgressIndicator — use where space is tight (buttons, inline
 *    rows, search spinners). Wavy circular arc that indeterminately rotates.
 *
 * Both are pure MaterialTheme-colored (primary + surfaceVariant track) so they
 * integrate with the accent tint / theme style automatically.
 */

private const val WAVE_PHASE_DURATION_MS = 1200

/** Determinate wavy linear progress. [progress] in 0..1. */
@Composable
fun LinearWavyProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    stroke: Dp = 4.dp,
    amplitude: Float = 1f,            // 0..1 — fraction of the half-height the wave reaches
    wavelength: Dp = 24.dp,
    indeterminate: Boolean = false
) {
    val wavePhase by rememberInfiniteTransition(label = "wavyLinear").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = WAVE_PHASE_DURATION_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavyLinearPhase"
    )

    val strokePx = with(LocalDensity.current) { stroke.toPx() }
    val wavelengthPx = with(LocalDensity.current) { wavelength.toPx() }
    // v1.1.5: minimum 14dp canvas so the wave is actually VISIBLE (was stroke*2.2 ≈ 9dp)
    val height = maxOf(stroke * 3.5f, 14.dp)

    Canvas(
        modifier = modifier
            .height(height)
            .clearAndSetSemantics {
                progressBarRangeInfo = ProgressBarRangeInfo(progress().coerceIn(0f, 1f), 0f..1f)
            }
    ) {
        val w = size.width
        val h = size.height
        val mid = h / 2f
        val p = progress().coerceIn(0f, 1f)
        // v1.1.5: full half-height amplitude (minus the stroke) — no progress damping
        val ampPx = (h / 2f - strokePx / 2f) * amplitude

        // Track — straight faint line (M3 wavy track is flat with a gap around the wave)
        drawLine(
            color = trackColor,
            start = Offset(strokePx / 2f, mid),
            end = Offset(w - strokePx / 2f, mid),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
        // Stop indicator dot at the end of the track (M3 spec)
        if (p < 1f && !indeterminate) {
            drawCircle(
                color = trackColor,
                radius = strokePx / 2f,
                center = Offset(w - strokePx / 2f, mid)
            )
        }

        // Indicator — sine wave across the progress fraction
        if (p > 0f || indeterminate) {
            val span = if (indeterminate) w * 0.42f else w * p
            if (span > strokePx) {
                // One full wave phase cycle per animation loop
                val phase = wavePhase * 2f * Math.PI.toFloat()
                val path = Path()
                var started = false
                var x = strokePx / 2f
                val step = wavelengthPx / 16f
                while (x <= span + step) {
                    val cx = x.coerceAtMost(span)
                    val y = mid + ampPx * kotlin.math.sin(
                        (2f * Math.PI.toFloat() * cx / wavelengthPx) + phase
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
}

/** Indeterminate wavy linear progress (unknown duration, e.g. a busy strip). */
@Composable
fun LinearWavyProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    stroke: Dp = 4.dp,
    wavelength: Dp = 24.dp
) {
    LinearWavyProgressIndicator(
        progress = { 0.42f },
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        stroke = stroke,
        amplitude = 1f,
        wavelength = wavelength,
        indeterminate = true
    )
}

/**
 * Wavy circular progress — the tight-space partner of the linear one
 * (M3 CircularWavyProgressIndicator look).
 *
 * @param progress null → indeterminate (rotating wavy arc), else a 0..1 fraction
 */
@Composable
fun CircularWavyProgressIndicator(
    progress: (() -> Float)? = null,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    strokeWidth: Dp = 3.dp,
    diameter: Dp = 32.dp,
    amplitude: Float = 0.85f,       // 0..1 — wave depth relative to the ring radius
    wavelengthPoints: Int = 12      // number of wave crests around the circle
) {
    val rotation by rememberInfiniteTransition(label = "wavyCircular").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavyCircularRotation"
    )
    val wavePhase by rememberInfiniteTransition(label = "wavyCircularWave").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = WAVE_PHASE_DURATION_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavyCircularPhase"
    )
    val strokePx = with(LocalDensity.current) { strokeWidth.toPx() }

    val info = progress
    Canvas(
        modifier = modifier
            .size(diameter)
            .clearAndSetSemantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    (info?.invoke()?.coerceIn(0f, 1f)) ?: 0f,
                    0f..1f
                )
            }
    ) {
        val c = minOf(size.width, size.height) / 2f
        val radius = c - strokePx / 2f - 2f
        val centre = Offset(c, c)
        val ampPx = radius * 0.22f * amplitude * 2f

        fun wavyRadius(theta: Float): Float {
            val wave = kotlin.math.sin(
                theta * wavelengthPoints + wavePhase * 2f * Math.PI.toFloat()
            )
            return radius + ampPx * wave
        }

        fun ringPath(startTheta: Float, sweep: Float): Path {
            val path = Path()
            val steps = maxOf(64, (sweep / 6f).toInt().coerceAtLeast(24))
            for (i in 0..steps) {
                val t = startTheta + sweep * i / steps
                val r = wavyRadius(t)
                val p = Offset(
                    centre.x + r * kotlin.math.cos(t),
                    centre.y + r * kotlin.math.sin(t)
                )
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            return path
        }

        if (info == null) {
            // Indeterminate — full wavy ring rotating
            drawPath(
                path = ringPath(0f, 2f * Math.PI.toFloat()),
                color = color,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            // soft leading arc highlight rotates with the wave
            val rot = rotation * Math.PI.toFloat() / 180f
            drawPath(
                path = ringPath(rot, 0.28f * Math.PI.toFloat() * 2f),
                color = color.copy(alpha = 0.45f),
                style = Stroke(width = strokePx * 1.25f, cap = StrokeCap.Round)
            )
        } else {
            val p = info().coerceIn(0f, 1f)
            // Track — faint full circle
            drawPath(
                path = ringPath(0f, 2f * Math.PI.toFloat()),
                color = trackColor,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            // Indicator arc grows with progress
            if (p > 0f) {
                drawPath(
                    path = ringPath(-90f * Math.PI.toFloat() / 180f, 2f * Math.PI.toFloat() * p),
                    color = color,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
    }
}

/** Small helper Box wrapper for layouts that need a fixed-size wavy linear strip. */
@Composable
fun WavyProgressStrip(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    stroke: Dp = 4.dp
) {
    LinearWavyProgressIndicator(
        progress = progress,
        modifier = modifier.width(120.dp),
        color = color,
        trackColor = trackColor,
        stroke = stroke
    )
}
