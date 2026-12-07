package com.trixsearch.hasikit.ui.screens.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.trixsearch.hasikit.player.HasikitPlayer
import kotlin.math.abs

/**
 * P1 PlayerScreen decomposition (W10) — the full-screen gesture handler extracted into
 * its own layer. Gesture set (unchanged behavior):
 *  - axis-locked horizontal drag → seek with live timestamp preview
 *  - left-half vertical drag → brightness; right-half vertical → volume
 *  - double tap zones: -10 s / play-pause / +10 s
 *  - long press right side → 2x speed, release restores
 *  - pinch → zoom
 *
 * All feedback pills are surfaced to the parent via callbacks so the parent owns
 * the transient overlay state.
 */
@Composable
fun GestureLayer(
    player: HasikitPlayer,
    duration: () -> Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    onSingleTap: () -> Unit,
    onSeekPreview: (Long?) -> Unit,       // non-null while dragging, null on commit
    onSeekFeedback: (String?) -> Unit,
    onSpeedFeedback: (String?) -> Unit,
    onVolumeFeedback: (String?) -> Unit,
    onBrightnessFeedback: (String?) -> Unit,
    applyVolume: (Int) -> Unit,
    applyBrightness: (Int) -> Unit,
    currentVolumePct: () -> Int,
    currentBrightnessPct: () -> Int,
    onVideoScaleChange: (Float) -> Unit,
    currentVideoScale: Float,
    scope: kotlinx.coroutines.CoroutineScope,
    modifier: Modifier = Modifier
) {
    var videoScale by remember { mutableFloatStateOf(currentVideoScale) }
    val prevSpeedRef = remember { mutableFloatStateOf(1f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Axis-locked gesture: determine direction on first movement, then commit
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startX = down.position.x
                    val startY = down.position.y
                    var totalX = 0f
                    var totalY = 0f
                    var axis: String? = null // "h" = horizontal seek, "vL" = brightness, "vR" = volume
                    var seekBase = 0L
                    var volumeBase = 0
                    var brightnessBase = 0

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        val dx = change.position.x - startX
                        val dy = change.position.y - startY
                        totalX = dx
                        totalY = dy

                        // Lock axis once movement exceeds threshold
                        if (axis == null && (abs(dx) > GESTURE_LOCK_THRESHOLD_PX || abs(dy) > GESTURE_LOCK_THRESHOLD_PX)) {
                            axis = when {
                                // Horizontal dominant → seek
                                abs(dx) >= abs(dy) -> { seekBase = player.getCurrentPosition(); "h" }
                                // Left half of screen → brightness
                                startX < size.width / 2f -> { brightnessBase = currentBrightnessPct(); "vL" }
                                // Right half of screen → volume
                                else -> { volumeBase = currentVolumePct(); "vR" }
                            }
                        }

                        when (axis) {
                            "h" -> {
                                // Horizontal Seek Sensitivity — SEEK_SWIPE_RANGE_MS controls total range
                                val delta = (totalX / size.width * SEEK_SWIPE_RANGE_MS).toLong()
                                val target = (seekBase + delta).coerceIn(0L, duration())
                                onSeekPreview(target)
                                onSeekFeedback("${if (delta >= 0) "⏩" else "⏪"} ${com.trixsearch.hasikit.util.Formatters.formatTime(target)}")
                            }
                            "vL" -> {
                                // Delta relative to gesture start — one swipe = 100%
                                val delta = (-totalY / size.height * BRIGHTNESS_SWIPE_SENSITIVITY).toInt()
                                applyBrightness(brightnessBase + delta)
                            }
                            "vR" -> {
                                val delta = (-totalY / size.height * VOLUME_SWIPE_SENSITIVITY).toInt()
                                applyVolume(volumeBase + delta)
                            }
                        }
                        change.consume()
                    }

                    // On release: commit seek if horizontal gesture
                    if (axis == "h") {
                        val delta = (totalX / size.width * SEEK_SWIPE_RANGE_MS).toLong()
                        player.seekTo((seekBase + delta).coerceIn(0L, duration()))
                        onSeekPreview(null)
                        scope.launchDelayed(800) { onSeekFeedback(null) }
                    } else if (axis == "vL") {
                        scope.launchDelayed(1200) { onBrightnessFeedback(null) }
                    } else if (axis == "vR") {
                        scope.launchDelayed(1200) { onVolumeFeedback(null) }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    // Single tap toggles controls
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapPos ->
                        when {
                            tapPos.x < size.width * DOUBLE_TAP_LEFT_ZONE -> {
                                player.seekTo((player.getCurrentPosition() - SEEK_INCREMENT_MS).coerceAtLeast(0L))
                                onSeekFeedback("⏪ -10s")
                                scope.launchDelayed(800) { onSeekFeedback(null) }
                            }
                            tapPos.x > size.width * DOUBLE_TAP_RIGHT_ZONE -> {
                                player.seekTo((player.getCurrentPosition() + SEEK_INCREMENT_MS).coerceAtLeast(0L))
                                onSeekFeedback("⏩ +10s")
                                scope.launchDelayed(800) { onSeekFeedback(null) }
                            }
                            else -> {
                                // Center zone — double tap toggles play/pause
                                if (isPlaying) player.pause() else player.resume()
                            }
                        }
                    },
                    onLongPress = { tapPos ->
                        // Long press right side — activate 2x speed
                        if (tapPos.x >= size.width / 2f) {
                            prevSpeedRef.floatValue = playbackSpeed
                            player.setSpeed(2f)
                            onSpeedFeedback("⚡ 2x")
                        }
                    }
                )
            }
            // Release detection for long-press 2x speed restore
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitFirstDown(requireUnconsumed = false)
                        val downTime = System.currentTimeMillis()
                        var longPressed = false
                        while (true) {
                            val event = awaitPointerEvent()
                            if (!longPressed && System.currentTimeMillis() - downTime >= LONG_PRESS_THRESHOLD_MS) {
                                longPressed = true
                            }
                            if (event.changes.all { !it.pressed }) {
                                if (longPressed) {
                                    player.setSpeed(prevSpeedRef.floatValue)
                                    onSpeedFeedback(null)
                                }
                                break
                            }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    videoScale = (videoScale * zoom).coerceIn(0.5f, 3f)
                    onVideoScaleChange(videoScale)
                }
            }
    )
}

/** Small helper: run [block] after [delayMs] on this scope. */
private fun kotlinx.coroutines.CoroutineScope.launchDelayed(
    delayMs: Long,
    block: suspend () -> Unit
) = launch {
    delay(delayMs)
    block()
}
