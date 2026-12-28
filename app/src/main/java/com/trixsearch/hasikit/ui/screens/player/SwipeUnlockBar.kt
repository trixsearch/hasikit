package com.trixsearch.hasikit.ui.screens.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t
import kotlin.math.roundToInt

/**
 * v1.1.13 (VLC parity — "Swipe to unlock player lock animation is not there, so make
 * it perfect and should look like vlc player"): the locked-screen unlock control.
 *
 * A pill track with a draggable circular knob — drag the knob to the right end and
 * the player unlocks (haptic confirmation, knob finishes smoothly into the edge);
 * release early and the knob springs back with a visible animation. The label sits
 * in the track center, exactly the affordance VLC's lock screen shows.
 */
@Composable
fun SwipeToUnlockBar(
    modifier: Modifier = Modifier,
    onUnlocked: () -> Unit
) {
    val density = LocalDensity.current
    val trackWidth = 250.dp
    val knobSize = 52.dp
    val trackHeight = 60.dp
    val edgePadding = 4.dp
    val maxDragPx = with(density) { (trackWidth - knobSize - edgePadding * 2).toPx() }
    var dragPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableFloatStateOf(0f) } // >0 while a gesture is live
    // The RENDERED offset. v1.1.17 FIX ("lock slider has a delay from the touch
    // response"): while dragging we now SNAP to the finger (snap() = zero lag,
    // exactly the 1:1 feel of VLC's lock slider). The old StiffnessVeryLow spring
    // made the knob visibly trail the finger. The spring is only used for the
    // release/spring-back animation.
    val animatedOffset by animateFloatAsState(
        targetValue = dragPx,
        animationSpec = if (dragging > 0f) {
            androidx.compose.animation.core.snap()
        } else {
            spring(
                dampingRatio = androidx.compose.animation.core.Spring.DampingRatioLowBouncy,
                stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
            )
        },
        label = "unlockKnob"
    )
    val progress = (dragPx / maxDragPx).coerceIn(0f, 1f)
    val unlockedNow = dragPx >= maxDragPx * 0.88f

    // Complete the unlock when the drag reaches the threshold.
    LaunchedEffect(unlockedNow) {
        if (unlockedNow) {
            Haptics.tap()
            dragPx = maxDragPx
            onUnlocked()
            // Reset after the finish animation so the bar is fresh next time.
            kotlinx.coroutines.delay(450)
            dragPx = 0f
        }
    }

    Box(
        modifier = modifier
            .width(trackWidth)
            .height(trackHeight)
            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startX = down.position.x
                    dragging = 1f
                    // Current knob position in track coords when the gesture began.
                    val startOffset = dragPx
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        val x = change.position.x
                        val delta = x - startX
                        if (kotlin.math.abs(delta) > 2f) moved = true
                        // Rightward drags move the knob; leftward pulls it back to 0.
                        dragPx = (startOffset + delta).coerceIn(0f, maxDragPx)
                        change.consume()
                    }
                    if (!moved) {
                        // A plain tap on the bar does not unlock — spring back.
                        dragPx = 0f
                    }
                    dragging = 0f
                    if (dragPx < maxDragPx * 0.88f) dragPx = 0f
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Label — fades out as the knob approaches the end of the track.
        Text(
            t("swipe_to_unlock"),
            color = Color.White.copy(alpha = (0.9f * (1f - progress * 1.3f)).coerceIn(0.15f, 0.9f)),
            fontSize = 13.sp,
            modifier = Modifier
                .padding(start = edgePadding + knobSize + 8.dp)
                .padding(end = edgePadding)
        )
        // The knob.
        Box(
            modifier = Modifier
                .padding(edgePadding)
                .offset { IntOffset(animatedOffset.roundToInt(), 0) }
                .size(knobSize)
                .background(Color.White, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.LockOpen,
                contentDescription = "Swipe to unlock",
                tint = Color.Black,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

