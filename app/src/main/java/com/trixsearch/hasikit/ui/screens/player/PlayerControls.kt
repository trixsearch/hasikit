package com.trixsearch.hasikit.ui.screens.player

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.util.Log
import android.util.Rational
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.collectAsState
import com.trixsearch.hasikit.ui.screens.settings.CastStore
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import kotlinx.coroutines.flow.map
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.trixsearch.hasikit.player.ControlLayout
import com.trixsearch.hasikit.player.HasikitPlayer
import com.trixsearch.hasikit.player.PlayerControl
import com.trixsearch.hasikit.player.TrackInfo
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * P1 PlayerScreen decomposition (W10): the controls overlay extracted from the former
 * 1,117-line composable. The position/duration polling lives ONLY inside
 * [PositionBar] (W10 fix), so the ~2 Hz tick no longer re-executes the whole screen.
 *
 * P1 chrome fixes (W9):
 *  - seek bar commits seekTo on RELEASE (was: a seek per drag tick)
 *  - buffered-position percentage shown on the track row
 *  - "Up Next" button when a queue exists
 */
@OptIn(UnstableApi::class)
@Composable
fun BoxScope.PlayerControls(
    title: String,
    player: HasikitPlayer,
    isPlaying: Boolean,
    isEnded: Boolean,
    playbackSpeed: Float,
    repeatMode: Int,
    audioTracks: List<TrackInfo>,
    subtitleTracks: List<TrackInfo>,
    fitMode: VideoFitMode,
    videoScale: Float,
    // v1.1.8 (issue #17 — VLC parity): the FILE title the top bar shows
    fileName: String = "",
    equalizerController: com.trixsearch.hasikit.player.EqualizerController? = null,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onCycleFitMode: () -> Unit,
    onLock: () -> Unit,
    onRotate: () -> Unit,
    onSpeedSheet: () -> Unit,
    onResetZoom: () -> Unit,
    hasNextInQueue: Boolean,
    onPlayNext: () -> Unit,
    // v1.1.20: while the stream buffers, the CENTER play/pause button itself
    // becomes the loader (request: "play/pause button should become my loader
    // until the video is loaded; it overlaps my circular progress bar").
    isBuffering: Boolean = false,
    // v1.1.20: the overflow's autoplay-next switch (VLC parity).
    autoplayNext: Boolean = true,
    onToggleAutoplay: (Boolean) -> Unit = {},
    durationState: androidx.compose.runtime.MutableLongState,
    seekThumbnail: (Long) -> android.graphics.Bitmap?,
    enabledControls: Set<PlayerControl> = ControlLayout.DEFAULT_TOP_CONTROLS.toSet(),
    // v1.1.6 (issue #12): scrub state hoisted to PlayerScreen — keeps the controls
    // on screen while the user holds the progress bar ("it sometimes disappears after
    // a time so make it appear till the touch response")
    onScrubbingChange: (Boolean) -> Unit = {},
    // v1.1.13: pin callback — true while any overlay sheet from this control bar is
    // open (AV / equalizer / jump-to-time / sleep) so PlayerScreen disables the
    // controls auto-hide ("when someone interact with any items like equaliser or
    // anything in the player, it should not disappear on that time").
    onPinControls: (Boolean) -> Unit = {},
    // v1.1.18 Watch Party (issue #16): opens the Create/Join party sheet.
    onWatchParty: () -> Unit = {}
) {
    val context = LocalContext.current

    var showAvSheet by remember { mutableStateOf(false) }
    var showSleepMenu by remember { mutableStateOf(false) }
    // v1.1.8 (issue #17 — VLC parity): jump-to-time dialog + equalizer sheet
    var showJumpToTime by remember { mutableStateOf(false) }
    var showEqualizer by remember { mutableStateOf(false) }
    // v1.1.17 (VLC-minimal): the three-dots overflow menu state
    var showOverflow by remember { mutableStateOf(false) }
    // v1.1.13: hoisted sheet visibility — PlayerScreen pins the controls while any
    // of them is open (the auto-hide must never swallow an interaction mid-use).
    LaunchedEffect(showAvSheet, showSleepMenu, showJumpToTime, showEqualizer, showOverflow) {
        onPinControls(showAvSheet || showSleepMenu || showJumpToTime || showEqualizer || showOverflow)
    }
    // A-B repeat tap state: null → "A-" → "A-B" → cleared
    var abRepeatA by remember { mutableStateOf<Boolean?>(null) }
    var localSubtitleUri by remember { mutableStateOf<android.net.Uri?>(null) }
    // v1.1.16: the sleep timer state drives BOTH the button tint and the sheet's
    // "X min left" label (was scoped inside the removed dropdown Box).
    val sleepTimer by player.sleepTimer.collectAsState()

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            localSubtitleUri = uri
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                Log.w("PlayerControls", "takePersistableUriPermission failed: ${e.message}")
            }
            player.loadLocalSubtitle(uri.toString())
        }
    }

    // Top bar — safe-area padded for notches/punch holes (v1.1.2: safeDrawing covers
    // status bar + camera cutout + gesture nav in BOTH orientations; plain displayCutout
    // padding reported zero insets when the window was cutout-letterboxed and the
    // rotate button hid behind the camera dot in landscape)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { Haptics.tap(); onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
        // v1.1.8 (issue #17 — VLC parity): VLC shows the FILE title in the player —
        // the actual file name when there is one, the video title otherwise.
        Text(
            text = fileName.takeIf { it.isNotBlank() } ?: title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .weight(1f)
                .basicMarquee(iterations = Int.MAX_VALUE),
            maxLines = 1
        )
        if (PlayerControl.ASPECT_RATIO in enabledControls) {
            IconButton(onClick = { Haptics.tap(); onCycleFitMode() }) { Icon(Icons.Default.AspectRatio, "Aspect Ratio", tint = Color.White) }
        }
        if (PlayerControl.SPEED in enabledControls) {
            TextButton(onClick = { Haptics.tap(); onSpeedSheet() }) {
                Text("${playbackSpeed}x", color = Color.White, fontSize = 13.sp)
            }
        }
        // v1.1.8 (issue #17 — VLC parity): ONE merged Audio+Subtitles button, exactly
        // like VLC ("VLC player has Merged Subtitle and Audio Player button into one,
        // which makes it perfect to work and simple to look") — the two separate
        // dropdowns are replaced by a single sheet with both sections.
        if (PlayerControl.AUDIO_TRACKS in enabledControls || PlayerControl.SUBTITLES in enabledControls) {
            IconButton(onClick = { Haptics.tap(); showAvSheet = true }) {
                Icon(Icons.Default.Audiotrack, "Audio & Subtitles", tint = Color.White)
            }
        }
        // v1.1.13 (Chromecast — VLC parity): the Cast button. Selecting a receiver in
        // the dialog hands the current video to the Cast session (PlayerScreen reacts
        // to isCasting; local files flow through the embedded HTTP relay).
        // v1.1.15 (BETA gate — "chromecast should not shown directly in the player,
        // it is in beta stage only shown when someone enables it from player
        // settings"): hidden until the user opts in from Player Settings.
        val castBetaEnabled by context.settingsDataStore.data
            .map { CastStore.enabled(it) }
            .collectAsState(initial = false)
        if (castBetaEnabled) {
            CastRouteButton(player = player)
        }
        // v1.1.18 Watch Party (issue #16, "संगम दृश्य"): the groups icon in the top
        // bar — Create Party (host) or join with a 6-character code (watcher).
        // v1.1.20: gated by the Sangam Drishya settings toggle (default ON).
        val watchPartyEnabled by context.settingsDataStore.data
            .map { com.trixsearch.hasikit.ui.screens.settings.WatchPartyStore.enabled(it) }
            .collectAsState(initial = true)
        if (watchPartyEnabled) {
            IconButton(onClick = { Haptics.tap(); onWatchParty() }) {
                Icon(Icons.Default.Group, t("watch_party_title"), tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        if (PlayerControl.ROTATE in enabledControls) {
            IconButton(onClick = { Haptics.tap(); onRotate() }) { Icon(Icons.Default.ScreenRotation, "Rotate", tint = Color.White) }
        }
        if (PlayerControl.PIP in enabledControls && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val activity = context as? Activity
            IconButton(onClick = {
                Haptics.tap()
                val vw = player.getVideoWidth()
                val vh = player.getVideoHeight()
                val rational = if (vw > 0 && vh > 0) {
                    val ratio = vw.toFloat() / vh
                    val clamped = ratio.coerceIn(1f / 2.39f, 2.39f)
                    if (clamped >= 1f) Rational((clamped * 100).toInt(), 100)
                    else Rational(100, (100 / clamped).toInt().coerceAtLeast(1))
                } else Rational(16, 9)
                activity?.enterPictureInPictureMode(
                    android.app.PictureInPictureParams.Builder().setAspectRatio(rational).build()
                )
            }) {
                Icon(Icons.Default.PictureInPicture, "PiP", tint = Color.White)
            }
        }
    }

    // Center controls
    // v1.1.20 (request: "when these videos start playing I see a circular
    // progress bar, but on single touch the player options overlap it — I want
    // the play/pause button to BECOME my loader until the video is loaded"):
    // while buffering the center button is a SLOW single-arc spinner; the
    // separate center overlay only renders when the controls are hidden.
    Column(
        modifier = Modifier.align(Alignment.Center),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            IconButton(onClick = { Haptics.tap(); player.seekTo(player.getCurrentPosition() - SEEK_INCREMENT_MS) }) {
                Icon(Icons.Default.Replay10, "Rewind", tint = Color.White, modifier = Modifier.size(44.dp))
            }
            if (isBuffering) {
                // The loader state — it never stops while the video is loading.
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.size(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    com.trixsearch.hasikit.ui.components.SlowArcLoader(
                        color = Color.White,
                        size = 56.dp,
                        strokeWidth = 4.dp
                    )
                }
            } else {
                IconButton(
                    onClick = { Haptics.tap(); onTogglePlay() },
                    modifier = Modifier.size(64.dp)
                ) {
                    Icon(
                        when {
                            isEnded -> Icons.Default.Replay
                            isPlaying -> Icons.Default.Pause
                            else -> Icons.Default.PlayArrow
                        },
                        "Play/Pause",
                        tint = Color.White,
                        modifier = Modifier.size(64.dp)
                    )
                }
            }
            IconButton(onClick = { Haptics.tap(); player.seekTo(player.getCurrentPosition() + SEEK_INCREMENT_MS) }) {
                Icon(Icons.Default.Forward10, "Forward", tint = Color.White, modifier = Modifier.size(44.dp))
            }
        }
        if (isBuffering) {
            Text(
                t("player_loading"),
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }

    // Bottom bar — position/duration polling scoped to this leaf ONLY (W10)
    // v1.1.2: safeDrawing bottom/horizontal padding keeps the lock button and slider
    // clear of the gesture-nav bar and side camera cutouts.
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        PositionBar(
            player = player,
            hasNextInQueue = hasNextInQueue,
            onPlayNext = onPlayNext,
            durationState = durationState,
            seekThumbnail = seekThumbnail,
            onScrubbingChange = onScrubbingChange
        )
        // v1.1.17 (VLC-minimal player, request: "hide AB and equalizer, jump in
        // time player options into the three dots in player, make the player as
        // minimalistic as possible"): the bottom bar keeps ONLY the essentials —
        // Repeat, Sleep timer, (conditional) Reset Zoom, Lock. A-B repeat,
        // Jump-to-time and the Equalizer moved into the three-dots overflow menu,
        // exactly how VLC tucks rare tools away so the bar stays clean.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { Haptics.tap(); player.cycleRepeatMode() }) {
                Icon(
                    if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    "Repeat",
                    tint = if (repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            // v1.1.16 (request: "sleep timer should open same pop up like speed in
            // player"): the old DropdownMenu is replaced by the SAME bottom-sheet
            // style the speed picker uses (SleepTimerSheet below).
            IconButton(onClick = { Haptics.tap(); showSleepMenu = true }) {
                Icon(
                    Icons.Default.Bedtime, "Sleep Timer",
                    tint = if (sleepTimer != null) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (kotlin.math.abs(videoScale - 1f) > 0.05f) {
                TextButton(onClick = onResetZoom) { Text("Reset Zoom", color = Color.White, fontSize = 11.sp) }
            }
            // Lock button — tap to lock
            IconButton(onClick = { Haptics.tap(); onLock() }) {
                Icon(Icons.Default.LockOpen, "Lock", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            // v1.1.17: the three-dots overflow — A-B repeat / Jump to time / Equalizer
            Box {
                IconButton(onClick = { Haptics.tap(); showOverflow = true }) {
                    Icon(Icons.Default.MoreVert, t("player_more_options"), tint = Color.White, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                    DropdownMenuItem(
                        text = { Text(t("player_ab_repeat")) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Repeat, null,
                                tint = if (player.abRepeatActive || abRepeatA == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        trailingIcon = {
                            Text(
                                when {
                                    player.abRepeatActive -> "A-B"
                                    abRepeatA == true -> "A-"
                                    else -> ""
                                },
                                color = if (player.abRepeatActive || abRepeatA == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                            )
                        },
                        onClick = {
                            Haptics.tap()
                            showOverflow = false
                            when {
                                player.abRepeatActive -> { player.clearAbRepeat(); abRepeatA = null }
                                abRepeatA == null -> { abRepeatA = true; player.setRepeatA() }
                                else -> { abRepeatA = false; player.setRepeatB() }
                            }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(t("player_jump_to_time")) },
                        leadingIcon = { Icon(Icons.Default.Schedule, null) },
                        onClick = { Haptics.tap(); showOverflow = false; showJumpToTime = true }
                    )
                    DropdownMenuItem(
                        text = { Text(t("player_equalizer")) },
                        leadingIcon = { Icon(Icons.Default.GraphicEq, null) },
                        onClick = { Haptics.tap(); showOverflow = false; showEqualizer = true }
                    )
                    // v1.1.20 (request: "by default playing next video is enabled
                    // (see how VLC does it) — give the option in the player too"):
                    // the autoplay-next switch, right in the overflow.
                    DropdownMenuItem(
                        text = { Text(t("player_autoplay_next")) },
                        leadingIcon = { Icon(Icons.Default.SkipNext, null) },
                        trailingIcon = {
                            androidx.compose.material3.Switch(
                                checked = autoplayNext,
                                onCheckedChange = {
                                    Haptics.tap()
                                    onToggleAutoplay(it)
                                },
                                modifier = Modifier.height(24.dp)
                            )
                        },
                        onClick = { Haptics.tap(); onToggleAutoplay(!autoplayNext) }
                    )
                }
            }
        }
    }

    // v1.1.8 (issue #17 — VLC parity): the merged Audio+Subtitles sheet
    if (showAvSheet) {
        AudioSubtitlesSheet(
            player = player,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            onPickLocalSubtitle = {
                subtitlePickerLauncher.launch(arrayOf(
                    "application/x-subrip",
                    "text/x-ssa",
                    "text/vtt",
                    "application/octet-stream",
                    "text/plain"
                ))
            },
            onDismiss = { showAvSheet = false }
        )
    }

    // v1.1.8 (issue #17 — VLC parity): jump-to-time dialog
    if (showJumpToTime) {
        JumpToTimeDialog(
            currentMs = player.getCurrentPosition(),
            durationMs = player.getDuration(),
            onSeek = { player.seekTo(it) },
            onDismiss = { showJumpToTime = false }
        )
    }

    // v1.1.8 (issue #17 — VLC parity): the equalizer sheet
    if (showEqualizer) {
        val controller = equalizerController ?: com.trixsearch.hasikit.player.EqualizerController(player)
        EqualizerSheet(
            controller = controller,
            onDismiss = { showEqualizer = false }
        )
    }

    // v1.1.16: the sleep-timer sheet — same bottom-sheet style as the speed
    // picker (request: "sleep timer should open same pop up like speed").
    if (showSleepMenu) {
        SleepTimerSheet(
            activeTimer = sleepTimer,
            onPick = { minutes ->
                Haptics.tap()
                if (minutes == null) player.cancelSleepTimer()
                else player.setSleepTimer(minutes)
                showSleepMenu = false
            },
            onDismiss = { showSleepMenu = false }
        )
    }
}

/**
 * W10 fix: this leaf alone polls position/duration/buffered — the old screen-wide
 * 500 ms state writes recomposed the whole 823-line composable ~2×/s.
 * W9 fix: Slider commits the seek ONLY on release (onValueChangeFinished); while
 * dragging it just previews the target position, and the buffered percentage is
 * shown next to the clock so the user can see how far ahead the stream is.
 *
 * v1.1.6 (issue #12):
 *  - "In the player I dont want wave progress Line, the simple one is good for it"
 *    → the WavySlider is replaced by the plain Material3 Slider.
 *  - "wherever I click it will be play from there" → a tap ANYWHERE on the progress
 *    row (not only on the thumb) seeks straight to the tapped position.
 *  - "make it appear till the touch response" → scrubbing is hoisted via
 *    [onScrubbingChange] so PlayerScreen's auto-hide timer pauses while held.
 *  - "it shows two time stamp one is current play and other is the place where user
 *    is going to play" → while scrubbing a pill shows "current ➜ target"; the clock
 *    on the left keeps ticking at the LIVE position, the pill carries the target.
 */
@Composable
private fun PositionBar(
    player: HasikitPlayer,
    hasNextInQueue: Boolean,
    onPlayNext: () -> Unit,
    durationState: androidx.compose.runtime.MutableLongState,
    seekThumbnail: (Long) -> android.graphics.Bitmap?,
    enabledControls: Set<PlayerControl> = ControlLayout.DEFAULT_TOP_CONTROLS.toSet(),
    onScrubbingChange: (Boolean) -> Unit = {}
) {
    var currentPosition by remember { mutableLongStateOf(0L) }
    var videoDuration by remember { mutableLongStateOf(0L) }
    var bufferedPct by remember { mutableStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableLongStateOf(0L) }

    // v1.1.6: report scrub start/stop to the parent (keeps controls visible while held)
    LaunchedEffect(scrubbing) { onScrubbingChange(scrubbing) }

    LaunchedEffect(Unit) {
        while (isActive) {
            currentPosition = player.getCurrentPosition()
            videoDuration = player.getDuration()
            bufferedPct = player.getBufferedPercentage()
            durationState.longValue = videoDuration
            delay(500)
        }
    }

    val displayedPosition = if (scrubbing) scrubPosition else currentPosition
    // P1 Seek UX: frame preview for the scrub position (null before extraction finishes)
    val previewFrame = if (scrubbing) seekThumbnail(scrubPosition) else null

    Column {
        if (previewFrame != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 4.dp)
                    .size(width = 96.dp, height = 54.dp)
            ) {
                Image(
                    bitmap = previewFrame.asImageBitmap(),
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        // v1.1.6: TWO timestamps while scrubbing — current play position ➜ target.
        if (scrubbing) {
            Text(
                "${Formatters.formatTime(currentPosition)}  ➜  ${Formatters.formatTime(scrubPosition)}",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 2.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
        if (hasNextInQueue) {
            IconButton(onClick = { Haptics.tap(); onPlayNext() }) {
                Icon(Icons.Default.SkipNext, "Play Next", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
        // v1.1.6: the clock shows the LIVE position even while scrubbing, so both
        // timestamps are on screen (left clock = current, pill above = current ➜ target).
        // v1.1.8: the buffered percentage rides along with the left clock (the right
        // side is VLC's clean total/time-left clock).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                Formatters.formatTime(if (scrubbing) currentPosition else displayedPosition),
                color = Color.White,
                fontSize = 12.sp
            )
            if (bufferedPct > 0) {
                Text(" · ${bufferedPct}%", color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp, maxLines = 1)
            }
        }
        // v1.1.17 (VLC parity, request: "progress bar line of player is too thick,
        // make it little thin, see how vlc player makes it"): the chunky Material3
        // slider is replaced by a custom VLC-style hairline seekbar — a 3 dp track
        // with a small dot thumb that grows slightly while dragging, tap-to-seek
        // anywhere and buffered-range shading, all in one Canvas.
        VlcSeekBar(
            positionMs = displayedPosition,
            durationMs = videoDuration,
            bufferedPct = bufferedPct,
            scrubbing = scrubbing,
            onScrubStart = { scrubbing = true },
            onScrub = { scrubPosition = it },
            onCommit = { target ->
                Haptics.tap()
                scrubbing = false
                scrubPosition = target
                player.seekTo(target)
            },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .height(26.dp)
        )
        // v1.1.8 (issue #17 — VLC parity): VLC shows the current timestamp on the
        // LEFT and the total length OR the time left on the RIGHT — tapping the
        // right clock flips between the two, exactly like VLC's seekbar row.
        var showRemaining by remember { mutableStateOf(false) }
        val remainingMs = (videoDuration - currentPosition).coerceAtLeast(0L)
        Text(
            text = if (showRemaining) "-${Formatters.formatTime(remainingMs)}" else Formatters.formatTime(videoDuration),
            color = Color.White,
            fontSize = 12.sp,
            maxLines = 1,
            modifier = Modifier.clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            ) {
                Haptics.tap()
                showRemaining = !showRemaining
            }
        )
        }
    }
}

/**
 * v1.1.17 (VLC parity): the hairline progress line VLC uses — a 3 dp track with a
 * small dot thumb (growing slightly while held), buffered-range shading and
 * tap-to-seek / drag-to-scrub gestures. Replaces the thick Material3 Slider
 * ("progress bar line of player is too thick … see how vlc player makes it").
 * Pure Canvas — no framework Slider metrics, so the thickness is exact.
 */
@Composable
private fun VlcSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedPct: Int,
    scrubbing: Boolean,
    onScrubStart: () -> Unit,
    onScrub: (Long) -> Unit,
    onCommit: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val dur = durationMs.coerceAtLeast(1L)
    val fraction = (positionMs.coerceIn(0L, dur).toFloat() / dur).coerceIn(0f, 1f)
    val bufferedFraction = (bufferedPct.coerceIn(0, 100) / 100f).coerceIn(fraction, 1f)
    val active = MaterialTheme.colorScheme.primary
    val bufferedColor = Color.White.copy(alpha = 0.45f)
    val inactiveColor = Color.White.copy(alpha = 0.30f)
    // VLC: the thumb is a small dot that grows while held.
    val thumbRadius = if (scrubbing) 7.dp else 5.dp
    var lastScrubTarget by remember { mutableLongStateOf(0L) }

    fun targetFor(x: Float, w: Float): Long =
        ((x / w).coerceIn(0f, 1f) * dur).toLong().coerceIn(0L, dur)

    Box(
        modifier = modifier
            .pointerInput(dur) {
                detectTapGestures { offset ->
                    lastScrubTarget = targetFor(offset.x, size.width.toFloat())
                    onCommit(lastScrubTarget)
                }
            }
            .pointerInput(dur) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        onScrubStart()
                        lastScrubTarget = targetFor(offset.x, size.width.toFloat())
                        onScrub(lastScrubTarget)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        lastScrubTarget = targetFor(change.position.x, size.width.toFloat())
                        onScrub(lastScrubTarget)
                    },
                    onDragEnd = { onCommit(lastScrubTarget) },
                    onDragCancel = { onCommit(lastScrubTarget) }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val trackPx = 3.dp.toPx()
            val corner = CornerRadius(trackPx / 2f, trackPx / 2f)
            // full inactive track
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(0f, cy - trackPx / 2f),
                size = Size(size.width, trackPx),
                cornerRadius = corner
            )
            // buffered range (only past the playhead is meaningful)
            if (bufferedFraction > fraction) {
                drawRoundRect(
                    color = bufferedColor,
                    topLeft = Offset(0f, cy - trackPx / 2f),
                    size = Size(size.width * bufferedFraction, trackPx),
                    cornerRadius = corner
                )
            }
            // played range
            if (fraction > 0f) {
                drawRoundRect(
                    color = active,
                    topLeft = Offset(0f, cy - trackPx / 2f),
                    size = Size(size.width * fraction, trackPx),
                    cornerRadius = corner
                )
            }
            // thumb dot
            drawCircle(
                color = active,
                radius = thumbRadius.toPx(),
                center = Offset(size.width * fraction, cy)
            )
            // a hairline white ring makes the dot read on busy frames (VLC detail)
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = thumbRadius.toPx() + 1.dp.toPx(),
                center = Offset(size.width * fraction, cy),
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}


/**
 * v1.1.16 (DRY): the ONE option-row renderer shared by the speed and sleep-timer
 * sheets — identical look, tap feedback and selected-state handling.
 */
@Composable
private fun OptionSheetRow(
    label: String,
    selected: Boolean,
    onPick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) Color.White.copy(alpha = 0.1f) else Color.Transparent)
            .pointerInput(Unit) { detectTapGestures(onTap = { Haptics.tap(); onPick() }) }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            color = if (selected) Color(0xFF2AABEE) else Color.White,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 16.sp
        )
        if (selected) Icon(Icons.Default.Check, null, tint = Color(0xFF2AABEE), modifier = Modifier.size(20.dp))
    }
}

/** Speed bottom sheet. */
@Composable
fun SpeedBottomSheet(
    currentSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF1A1A2E)) {
        Text(
            "Playback Speed",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            items(SPEED_OPTIONS) { speed ->
                OptionSheetRow(
                    label = "${speed}x",
                    selected = speed == currentSpeed,
                    onPick = { onSpeedSelected(speed) }
                )
            }
        }
    }
}

/**
 * v1.1.16 — the sleep-timer sheet, the SAME popup style as the speed picker
 * (request: "sleep timer should open same pop up like speed in player").
 * Options: Off / 15 / 30 / 45 / 60 min, with "X min left" on the active one.
 */
@Composable
fun SleepTimerSheet(
    activeTimer: com.trixsearch.hasikit.player.HasikitPlayer.SleepTimerState?,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF1A1A2E)) {
        Text(
            com.trixsearch.hasikit.util.t("sleep_timer_title"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                OptionSheetRow(
                    label = com.trixsearch.hasikit.util.t("sleep_off"),
                    selected = activeTimer == null,
                    onPick = { onPick(null) }
                )
            }
            items(listOf(15, 30, 45, 60)) { min ->
                val label = if (activeTimer != null && activeTimer.totalMinutes == min)
                    com.trixsearch.hasikit.util.t("sleep_minutes_left").replace("%1", activeTimer.minutesLeft.toString())
                else com.trixsearch.hasikit.util.t("sleep_minutes").replace("%1", min.toString())
                OptionSheetRow(
                    label = label,
                    selected = activeTimer != null && activeTimer.totalMinutes == min,
                    onPick = { onPick(min) }
                )
            }
        }
    }
}

/**
 * v1.1.14 (CRITICAL crash fix): the Cast route button for the player's top bar.
 *
 * v1.1.13 shipped this with the RAW Compose context — MediaRouteButton's
 * constructor resolves AppCompat's colorPrimary through the ACTIVITY theme, and
 * the old framework-only theme never defined it, so ColorUtils.calculateContrast
 * threw "background can not be translucent: #0" and EVERY player open crashed
 * (22 crash entries in the user's log, all this one signature).
 *
 * The button now gets a ContextThemeWrapper around the dedicated Cast theme
 * (AppCompat-based, opaque colors — see res/values/themes.xml), and the whole
 * factory is wrapped so that even on exotic OEM ROMs a cast-setup failure can
 * never take the player down: the button simply doesn't render. Tapping it opens
 * Google's device chooser; picking a receiver starts the Cast session and
 * HasikitPlayer hands the current video to the receiver (local files via the
 * embedded HTTP relay, VLC's approach). Devices without Play services never
 * render a live route.
 */
@Composable
fun CastRouteButton(
    player: com.trixsearch.hasikit.player.HasikitPlayer,
    modifier: Modifier = Modifier
) {
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { rawCtx ->
            // v1.1.20 CRITICAL (the Dec-20 crash, twice in the user's log):
            // MediaRouteButton.performClick() requires its context to BE the
            // FragmentActivity ("The activity must be a subclass of
            // FragmentActivity") — the v1.1.14 ContextThemeWrapper fixed the
            // colorPrimary crash but broke that instanceof check, so every tap
            // on the cast button killed the app. The wrapper is gone: the
            // manifest's Theme.Hasikit is AppCompat-based now and already
            // carries colorPrimary + mediaRouteTheme (see res/values/themes.xml),
            // so the RAW activity context satisfies both the theming AND the
            // FragmentActivity requirement.
            val button = androidx.mediarouter.app.MediaRouteButton(rawCtx)
            runCatching {
                com.google.android.gms.cast.framework.CastButtonFactory
                    .setUpMediaRouteButton(rawCtx, button)
            }.onFailure {
                android.util.Log.w("PlayerControls", "cast button setup unavailable: ${it.message}")
            }
            button
        },
        modifier = modifier.size(44.dp)
    )
}
