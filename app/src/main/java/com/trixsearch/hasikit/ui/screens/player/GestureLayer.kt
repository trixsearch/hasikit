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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
 *  - long press (BOTH sides — v1.1.6, issue #12 "Hold to 2x speed is only working on
 *    the right side, I want it work in both sides of screen") → 2x speed, release restores
 *  - pinch → zoom (content stays visible — see the multi-touch guard below)
 *
 * All feedback pills are surfaced to the parent via callbacks so the parent owns
 * the transient overlay state.
 *
 * v1.1.6 (issue #12) STALE-LAMBDA FIX: every callback/value read inside a
 * pointerInput(Unit) block is captured by the FIRST composition — the block never
 * re-launches when the key stays Unit, so isPlaying/playbackSpeed and even the
 * parent callbacks went STALE. "Double tap to pause works but double tap to resume
 * doesn't" was exactly this: after pausing, the captured isPlaying was still true, so
 * the next double tap called pause() again. rememberUpdatedState fixes ALL of it.
 *
 * v1.1.6 (issue #12) PINCH BLACK-SCREEN FIX: a two-finger zoom used to be seen by the
 * axis-locked drag handler as ONE long vertical drag → it locked to the brightness
 * axis and dragged the backlight to 1% — "the video screen turned to Black, which is
 * not helpful during scaling". Now the drag handler bails out the moment a second
 * finger lands, leaving the pinch free to scale the video (and the screen lit).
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

    // ── v1.1.6: live references — pointerInput(Unit) lambdas never re-launch, so
    // anything they read must go through rememberUpdatedState to stay current.
    val isPlayingNow by rememberUpdatedState(isPlaying)
    val playbackSpeedNow by rememberUpdatedState(playbackSpeed)
    val onSingleTapNow by rememberUpdatedState(onSingleTap)
    val onSeekPreviewNow by rememberUpdatedState(onSeekPreview)
    val onSeekFeedbackNow by rememberUpdatedState(onSeekFeedback)
    val onSpeedFeedbackNow by rememberUpdatedState(onSpeedFeedback)
    val onVolumeFeedbackNow by rememberUpdatedState(onVolumeFeedback)
    val onBrightnessFeedbackNow by rememberUpdatedState(onBrightnessFeedback)
    val applyVolumeNow by rememberUpdatedState(applyVolume)
    val applyBrightnessNow by rememberUpdatedState(applyBrightness)
    val currentVolumePctNow by rememberUpdatedState(currentVolumePct)
    val currentBrightnessPctNow by rememberUpdatedState(currentBrightnessPct)
    val onVideoScaleChangeNow by rememberUpdatedState(onVideoScaleChange)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Axis-locked gesture: determine direction on first movement, then commit.
                // SINGLE-TOUCH ONLY — a second finger (pinch-zoom) aborts it entirely.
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
                    var multiTouch = false

                    while (true) {
                        val event = awaitPointerEvent()
                        // v1.1.6: pinch guard — the moment a second pointer joins, stop
                        // treating this as a drag so zoom owns the gesture and the
                        // brightness axis never blacks the screen out.
                        if (event.changes.size > 1) {
                            multiTouch = true
                            if (axis != null) onSeekPreviewNow(null)
                            axis = null
                        }
                        if (multiTouch) {
                            // Consume nothing; let the transform detector handle the pinch.
                            if (event.changes.all { !it.pressed }) break
                            continue
                        }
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
                                startX < size.width / 2f -> { brightnessBase = currentBrightnessPctNow(); "vL" }
                                // Right half of screen → volume
                                else -> { volumeBase = currentVolumePctNow(); "vR" }
                            }
                        }

                        when (axis) {
                            "h" -> {
                                // Horizontal Seek Sensitivity — SEEK_SWIPE_RANGE_MS controls total range.
                                // v1.1.16 (request: "on sliding left/right I see two timestamps
                                // instead of 1"): the drag used to drive BOTH the big
                                // SeekPreviewOverlay AND a timestamp pill — only the big
                                // overlay shows now, exactly ONE timestamp on screen.
                                val delta = (totalX / size.width * SEEK_SWIPE_RANGE_MS).toLong()
                                val target = (seekBase + delta).coerceIn(0L, duration())
                                onSeekPreviewNow(target)
                            }
                            "vL" -> {
                                // Delta relative to gesture start — one swipe = 100%
                                val delta = (-totalY / size.height * BRIGHTNESS_SWIPE_SENSITIVITY).toInt()
                                applyBrightnessNow(brightnessBase + delta)
                            }
                            "vR" -> {
                                val delta = (-totalY / size.height * VOLUME_SWIPE_SENSITIVITY).toInt()
                                applyVolumeNow(volumeBase + delta)
                            }
                        }
                        change.consume()
                    }

                    // On release: commit seek if horizontal gesture
                    if (axis == "h") {
                        val delta = (totalX / size.width * SEEK_SWIPE_RANGE_MS).toLong()
                        val target = (seekBase + delta).coerceIn(0L, duration())
                        player.seekTo(target)
                        // v1.1.16: one timestamp only — the committed time shows briefly
                        // as a single pill, then clears.
                        onSeekFeedbackNow(
                            "${if (delta >= 0) "⏩" else "⏪"} ${com.trixsearch.hasikit.util.Formatters.formatTime(target)}"
                        )
                        onSeekPreviewNow(null)
                        scope.launchDelayed(800) { onSeekFeedbackNow(null) }
                    } else if (axis == "vL") {
                        scope.launchDelayed(1200) { onBrightnessFeedbackNow(null) }
                    } else if (axis == "vR") {
                        scope.launchDelayed(1200) { onVolumeFeedbackNow(null) }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    // Single tap toggles controls
                    onTap = { onSingleTapNow() },
                    onDoubleTap = { tapPos ->
                        when {
                            tapPos.x < size.width * DOUBLE_TAP_LEFT_ZONE -> {
                                player.seekTo((player.getCurrentPosition() - SEEK_INCREMENT_MS).coerceAtLeast(0L))
                                onSeekFeedbackNow("⏪ -10s")
                                scope.launchDelayed(800) { onSeekFeedbackNow(null) }
                            }
                            tapPos.x > size.width * DOUBLE_TAP_RIGHT_ZONE -> {
                                player.seekTo((player.getCurrentPosition() + SEEK_INCREMENT_MS).coerceAtLeast(0L))
                                onSeekFeedbackNow("⏩ +10s")
                                scope.launchDelayed(800) { onSeekFeedbackNow(null) }
                            }
                            else -> {
                                // Center zone — double tap toggles play/pause.
                                // v1.1.6 fix: read the LIVE playing state from the player
                                // itself (the old captured Boolean was stale → after one
                                // pause, double tap could never resume).
                                if (player.isPlaying.value) player.pause() else player.resume()
                            }
                        }
                    },
                    onLongPress = { _ ->
                        // v1.1.6 (issue #12): hold-to-2x now works on BOTH sides of the
                        // screen (was right half only). The live speed is remembered and
                        // restored on release by the third pointerInput below.
                        // v1.1.16 (request): "press and hold for 2x should respond back
                        // with a vibration when 2x starts" — the SAME intensity the user
                        // picked in Vibration settings (Haptics.tap()).
                        com.trixsearch.hasikit.util.Haptics.tap()
                        prevSpeedRef.floatValue = playbackSpeedNow
                        player.setSpeed(2f)
                        onSpeedFeedbackNow("⚡ 2x")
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
                                    onSpeedFeedbackNow(null)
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
                    onVideoScaleChangeNow(videoScale)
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
