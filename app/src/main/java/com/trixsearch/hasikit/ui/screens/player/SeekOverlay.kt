package com.trixsearch.hasikit.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trixsearch.hasikit.ui.components.CurvyLoader
import com.trixsearch.hasikit.player.HasikitPlayer
import com.trixsearch.hasikit.util.Formatters

/**
 * P1 PlayerScreen decomposition (W10) — overlay/feedback visuals extracted from the
 * former 1,117-line PlayerScreen.kt: feedback pills, drag-seek timestamp, buffering
 * indicator, end-of-video countdown, and the playback error panel with a Retry that
 * actually re-resolves the stream.
 */
@Composable
fun FeedbackPill(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

/** Large timestamp shown while the horizontal drag-seek gesture is active. */
@Composable
fun SeekPreviewOverlay(
    seekPreviewTime: Long,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Text(
            text = Formatters.formatTime(seekPreviewTime),
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Centered buffering spinner — hidden while an error panel is visible.
 *
 * v1.1.20: only shown while the CONTROLS ARE HIDDEN — when the controls are up,
 * the center play/pause button itself becomes the loader (PlayerControls), so
 * the two never overlap ("the play/pause button overlaps my circular progress
 * bar"). The spinner is the slow single-arc one ("make the speed of the loader
 * slow, it is moving too fast").
 */
@Composable
fun BufferingIndicator(
    isBuffering: Boolean,
    errorVisible: Boolean,
    modifier: Modifier = Modifier,
    // v1.1.18: the live "Loading… X%" label (0 = hide the label — e.g. while the
    // URL is still resolving and no bytes have flowed yet).
    percent: Int = 0
) {
    if (isBuffering && !errorVisible) {
        Column(modifier = modifier, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            com.trixsearch.hasikit.ui.components.SlowArcLoader(
                color = Color.White,
                size = 44.dp,
                strokeWidth = 3.dp
            )
            if (percent > 0) {
                Text(
                    "${com.trixsearch.hasikit.util.t("player_loading")} $percent%",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp)
                )
                // The thin VLC-style progress line under the label.
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .width(140.dp)
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.25f), androidx.compose.foundation.shape.RoundedCornerShape(2.dp))
                ) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                            .height(3.dp)
                            .background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(2.dp))
                    )
                }
            }
        }
    }
}

/** End-of-video countdown — 5 s before auto-advance/repeat, cancellable. */
@Composable
fun EndCountdownOverlay(
    autoplayNext: Boolean,
    endCountdown: Int,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(16.dp))
            .padding(horizontal = 28.dp, vertical = 20.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (autoplayNext) "Playing next in $endCountdown…" else "Replaying in $endCountdown…",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onCancel) {
                Text(com.trixsearch.hasikit.util.t("action_cancel"), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/**
 * v1.1.6 (issue #12): end-of-video panel for the no-queue case — "if there is no
 * video stop the video and put there play again button". Playback STOPS at the end
 * (no more silent auto-restart) and a big Play Again button invites the user to
 * replay; when a next video exists it is offered alongside.
 */
@Composable
fun EndedOverlay(
    hasNext: Boolean,
    onReplay: () -> Unit,
    onPlayNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(16.dp))
            .padding(horizontal = 32.dp, vertical = 24.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Video ended",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.FilledIconButton(onClick = onReplay) {
                    Icon(Icons.Default.Replay, "Play again", tint = Color.White, modifier = Modifier.size(28.dp))
                }
                if (hasNext) {
                    Spacer(Modifier.width(16.dp))
                    androidx.compose.material3.FilledIconButton(onClick = onPlayNext) {
                        Icon(Icons.Default.SkipNext, "Play next", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                }
            }
            if (hasNext) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Play again  •  next video",
                    color = Color.Gray,
                    style = MaterialTheme.typography.labelSmall
                )
            } else {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Play again",
                    color = Color.Gray,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

/**
 * Playback error panel. The Retry button (W9 fix) re-resolves the stream URL when the
 * original play URL is empty — previously it was a no-op in the streaming path.
 *
 * v1.1.7 (issue #15 pt.7 + pt.9): alongside Retry the panel now offers
 *  - "Open in (other app)" — hand the file to VLC/MX Player when the in-app
 *    player can't handle it, and
 *  - "Send feedback" — composes a full DEBUG REPORT (app version, device,
 *    Android, error code/HTTP, video id + title, play URL) and routes it to the
 *    maintainer chat screen pre-filled, exactly as requested: "each of these time
 *    give a send feedback option, with whole debug report in text … this report
 *    is sent through the chat screen of chat with maintainer".
 */
@Composable
fun ErrorOverlay(
    error: HasikitPlayer.PlaybackError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onSendFeedback: (() -> Unit)? = null,
    onOpenInExternal: (() -> Unit)? = null
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Error, null, tint = Color.Red)
        Spacer(Modifier.height(8.dp))
        Text(error.userMessage, color = Color.White, style = MaterialTheme.typography.bodyLarge)
        if (error.httpStatusCode != null) {
            Text("HTTP ${error.httpStatusCode}", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
        Text(error.message, color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        Button(onClick = onRetry, colors = ButtonDefaults.buttonColors()) { Text(com.trixsearch.hasikit.util.t("action_retry")) }
        if (onSendFeedback != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSendFeedback) {
                Icon(Icons.Default.BugReport, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(com.trixsearch.hasikit.util.t("action_send_feedback"))
            }
        }
        if (onOpenInExternal != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenInExternal) {
                Icon(Icons.Default.OpenInNew, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(com.trixsearch.hasikit.util.t("action_open_in_other"))
            }
        }
    }
}
