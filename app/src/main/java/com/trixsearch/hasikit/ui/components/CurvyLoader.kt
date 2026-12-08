package com.trixsearch.hasikit.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.trixsearch.hasikit.ui.theme.PixelGradient
import com.trixsearch.hasikit.ui.theme.PixelOrange
import com.trixsearch.hasikit.ui.theme.PixelPink
import com.trixsearch.hasikit.ui.theme.PixelPurplePrimary

/**
 * v1.1.2 Pixel curvy loader — the reference app's signature loader style:
 * three curved, round-capped arcs sweeping around a circle with spring-like easing
 * (PixelPlayerOSS "animated player surfaces" vibe), drawn in the Pixel pink → purple
 * gradient with an orange tail. Drop-in replacement for every
 * CircularProgressIndicator in the app.
 */
@Composable
fun CurvyLoader(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    strokeWidth: Dp = 3.dp,
    color: Color? = null,
    trackColor: Color? = null
) {
    val transition = rememberInfiniteTransition(label = "curvyLoader")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = CubicBezierEasing(0.4f, 0.0f, 0.2f, 1f)),
            repeatMode = RepeatMode.Restart
        ),
        label = "curvySweep"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "curvyPulse"
    )

    Box(modifier = modifier.size(size)) {
        val stroke = with(LocalDensity.current) { strokeWidth.toPx() }
        Canvas(modifier = Modifier.size(size)) {
            val radius = (this.size.minDimension / 2f) * pulse - stroke / 2f - 1f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            // Faint track circle
            drawCircle(
                color = trackColor ?: Color.White.copy(alpha = 0.10f),
                radius = radius,
                center = center,
                style = Stroke(width = stroke * 0.7f, cap = StrokeCap.Round)
            )
            rotate(degrees = sweep, pivot = center) {
                // Three curved arcs (round caps + varying sweep lengths = "curvy")
                drawArc(
                    brush = Brush.sweepGradient(listOf(PixelPink, PixelPurplePrimary, PixelOrange, PixelPink)),
                    startAngle = 0f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                drawArc(
                    brush = Brush.sweepGradient(listOf(PixelPurplePrimary.copy(alpha = 0.55f), PixelPink.copy(alpha = 0.55f))),
                    startAngle = 150f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    style = Stroke(width = stroke * 0.75f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = PixelOrange.copy(alpha = 0.75f),
                    startAngle = 250f,
                    sweepAngle = 38f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    style = Stroke(width = stroke * 0.6f, cap = StrokeCap.Round)
                )
            }
        }
    }
}
