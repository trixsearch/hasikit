package com.trixsearch.hasikit.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.trixsearch.hasikit.ui.theme.AccentPalette
import com.trixsearch.hasikit.ui.theme.AccentTint

/**
 * v1.1.3 ZigZag loader (Pixel pack zigzag request, replaces the v1.1.2 curvy
 * arcs): a zigzag bolt drawn in the accent gradient whose traveling highlight
 * sweeps along the zigzag path, with a soft pulse — the signature "zigzag"
 * loader of the Pixel theme pack.
 *
 * API-compatible replacement for CurvyLoader — every existing call site works
 * unchanged.
 */
@Composable
fun CurvyLoader(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    strokeWidth: Dp = 3.dp,
    color: Color? = null,
    trackColor: Color? = null
) {
    ZigZagLoader(
        modifier = modifier,
        size = size,
        strokeWidth = strokeWidth,
        color = color,
        trackColor = trackColor
    )
}

/** The zigzag loader itself — public so new code names it correctly. */
@Composable
fun ZigZagLoader(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    strokeWidth: Dp = 3.dp,
    color: Color? = null,
    trackColor: Color? = null
) {
    val transition = rememberInfiniteTransition(label = "zigzagLoader")
    // Highlight sweeping along the zigzag path (0..1 → position on polyline)
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "zigzagSweep"
    )
    // Gentle pulse of the whole bolt
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "zigzagPulse"
    )

    Box(modifier = modifier.size(size)) {
        val stroke = with(LocalDensity.current) { strokeWidth.toPx() }
        val primary = color ?: AccentPalette.primary(AccentTint.PURPLE)
        val secondary = color ?: AccentPalette.secondary(AccentTint.PURPLE)
        Canvas(modifier = Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            // Zigzag polyline spanning the box with 6 peaks
            val segments = 6
            val stepX = w / segments
            val zigzag = mutableListOf<Offset>()
            for (i in 0..segments) {
                val x = i * stepX
                val up = (i % 2 == 0)
                val y = if (up) cy - h * 0.30f else cy + h * 0.30f
                zigzag.add(Offset(x, y))
            }
            // Track (full zigzag, faint)
            for (i in 0 until zigzag.size - 1) {
                drawLine(
                    color = trackColor ?: Color.White.copy(alpha = 0.10f),
                    start = zigzag[i],
                    end = zigzag[i + 1],
                    strokeWidth = stroke * 0.7f,
                    cap = StrokeCap.Round
                )
            }
            // Total path length for the traveling highlight
            var totalLen = 0f
            for (i in 0 until zigzag.size - 1) {
                totalLen += (zigzag[i + 1] - zigzag[i]).getDistance()
            }
            // Highlight segment: point at sweep*totalLen drawn with gradient
            var acc = 0f
            var hlStart: Offset = zigzag.first()
            var hlEnd: Offset = zigzag.last()
            var found = false
            val target = sweep * totalLen
            for (i in 0 until zigzag.size - 1) {
                val segLen = (zigzag[i + 1] - zigzag[i]).getDistance()
                if (acc + segLen >= target) {
                    val f = (target - acc) / segLen
                    hlStart = zigzag[i]
                    hlEnd = zigzag[i] + (zigzag[i + 1] - zigzag[i]) * f
                    found = true
                    break
                }
                acc += segLen
            }
            if (!found) {
                hlStart = zigzag.first()
                hlEnd = zigzag.first()
            }
            rotate(degrees = pulse * 0f, pivot = Offset(cx, cy)) {
                // Full zigzag in the accent tint (translucent base)
                for (i in 0 until zigzag.size - 1) {
                    drawLine(
                        brush = Brush.linearGradient(
                            listOf(primary.copy(alpha = 0.45f), secondary.copy(alpha = 0.45f)),
                            start = Offset(0f, 0f),
                            end = Offset(w, h)
                        ),
                        start = zigzag[i],
                        end = zigzag[i + 1],
                        strokeWidth = stroke * 0.85f,
                        cap = StrokeCap.Round
                    )
                }
                // Bright traveling highlight (2 short segments long)
                drawLine(
                    brush = Brush.linearGradient(
                        listOf(primary, secondary),
                        start = hlStart,
                        end = hlEnd
                    ),
                    start = hlStart,
                    end = hlEnd,
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
