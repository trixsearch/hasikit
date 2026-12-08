package com.trixsearch.hasikit.ui.screens.player

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.trixsearch.hasikit.player.HasikitPlayer
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import com.trixsearch.hasikit.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import androidx.datastore.preferences.core.booleanPreferencesKey
import kotlin.coroutines.resume

private const val TAG = "PLAYER_DEBUG"

// FIX #14 — keys must match exactly what SettingsViewModel writes.
private val KEY_RESUME_AFTER_CALL = booleanPreferencesKey("resume_after_call")
private val KEY_PAUSE_ON_HEADPHONE = booleanPreferencesKey("pause_on_headphone_removal")
private val KEY_BACKGROUND_AUDIO = booleanPreferencesKey("background_audio")
// Autoplay settings keys — read by PlayerScreen to decide what to do after video ends
private val KEY_AUTOPLAY_NEXT = booleanPreferencesKey("autoplay_next_video")
// P2 ControlLayout: persisted user layout (comma-separated PlayerControl ids)
val KEY_PLAYER_CONTROL_LAYOUT = androidx.datastore.preferences.core.stringPreferencesKey("player_control_layout")

enum class VideoFitMode(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL("Fill", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    ZOOM("Zoom", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FIXED_WIDTH("16:9", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH),
    FIXED_HEIGHT("4:3", AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT),
    STRETCH("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL),
}

val FIT_CYCLE = listOf(
    VideoFitMode.FIT,
    VideoFitMode.FILL,
    VideoFitMode.STRETCH,
    VideoFitMode.FIXED_WIDTH,
    VideoFitMode.FIXED_HEIGHT,
    VideoFitMode.ZOOM,
)

/**
 * PlayerScreen — the decomposed player (P1, W10). Owns lifecycle/audio-focus effects,
 * state hoisting and wiring; visuals live in PlayerControls / GestureLayer / SeekOverlay,
 * and playback resolution in PlayerViewModel (which now returns tdlib-stream:// URIs
 * instead of the old poll-loop partial-file path).
 *
 * Queue / Up Next (P1): when a queue is provided, the player auto-advances at 95 %
 * watched and pre-buffers the next item's first window at ~90 % (vega WATCHED_FRACTION
 * pattern) — replacing the old 5 s end-countdown-only behavior.
 */
@OptIn(UnstableApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    videoId: String,
    title: String,
    player: HasikitPlayer,
    videoUrl: String,
    localPath: String?,
    telegramFileId: String = "",
    fileName: String = "",
    thumbnail: String? = null,
    sourceLabel: String = "",
    queue: List<com.trixsearch.hasikit.domain.model.Video> = emptyList(),
    onPlayVideo: (com.trixsearch.hasikit.domain.model.Video) -> Unit = {},
    onBack: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val activity = context as? Activity

    val isPlaying by player.isPlaying.collectAsState()
    val isBuffering by player.isBuffering.collectAsState()
    val isEnded by player.isEnded.collectAsState()
    val error by player.error.collectAsState()
    val playbackSpeed by player.playbackSpeed.collectAsState()
    val repeatMode by player.repeatMode.collectAsState()
    val audioTracks by player.audioTracks.collectAsState()
    val subtitleTracks by player.subtitleTracks.collectAsState()

    // P1/W9: controls auto-hide; showControls/isLocked survive configuration changes
    var showControls by rememberSaveable { mutableStateOf(true) }
    var isLocked by rememberSaveable { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var fitMode by remember { mutableStateOf(VideoFitMode.FIT) }
    var fitOverlayText by remember { mutableStateOf<String?>(null) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var volumeFeedback by remember { mutableStateOf<String?>(null) }
    var brightnessFeedback by remember { mutableStateOf<String?>(null) }
    var speedFeedback by remember { mutableStateOf<String?>(null) }
    var videoScale by remember { mutableFloatStateOf(1f) }
    var isLandscape by remember { mutableStateOf(true) }
    // Horizontal seek preview — shows target timestamp while finger is dragging
    var seekPreviewTime by remember { mutableLongStateOf(0L) }
    var showSeekPreview by remember { mutableStateOf(false) }
    // End countdown overlay
    var endCountdown by remember { mutableIntStateOf(0) }
    var showEndCountdown by remember { mutableStateOf(false) }
    // Black screen fix: tracks when player.initialize() has completed
    var playerInitialized by remember { mutableStateOf(false) }
    // Shared duration holder — written by PositionBar's leaf poller (W10), read by the
    // gesture layer at gesture time without recomposing the whole screen.
    val durationState = remember { mutableLongStateOf(0L) }
    // P1 Seek UX: local file path backing playback (for seek thumbnail extraction)
    var resolvedFilePath by remember { mutableStateOf<String?>(localPath) }

    // W9 fix: controls auto-hide after CONTROLS_HIDE_DELAY, reset by any interaction
    // (any tap toggles/re-shows controls, which restarts this effect).
    LaunchedEffect(showControls, isLocked, isPlaying, isEnded, error) {
        if (showControls && !isLocked) {
            delay(CONTROLS_HIDE_DELAY)
            showControls = false
        }
    }

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxSystemVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }

    var virtualVolumePct by remember {
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableIntStateOf((current * 100f / maxSystemVolume).toInt())
    }
    var brightnessPct by remember {
        val current = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableIntStateOf(if (current < 0f) 50 else (current * 100).toInt())
    }

    val playUrl = remember(localPath, videoUrl, telegramFileId) {
        when {
            !localPath.isNullOrBlank() -> if (localPath.startsWith("file://")) localPath else "file://$localPath"
            videoUrl.isNotBlank() -> videoUrl
            else -> ""
        }
    }

    val controlsScope = rememberCoroutineScope()

    // FIX #14 — Read player preferences from the shared settingsDataStore
    val resumeAfterCall by context.settingsDataStore.data
        .map { it[KEY_RESUME_AFTER_CALL] ?: true }
        .collectAsState(initial = true)
    val pauseOnHeadphoneRemoval by context.settingsDataStore.data
        .map { it[KEY_PAUSE_ON_HEADPHONE] ?: true }
        .collectAsState(initial = true)
    val backgroundAudio by context.settingsDataStore.data
        .map { it[KEY_BACKGROUND_AUDIO] ?: true }
        .collectAsState(initial = true)
    val autoplayNext by context.settingsDataStore.data
        .map { it[KEY_AUTOPLAY_NEXT] ?: true }
        .collectAsState(initial = true)
    // P2 ControlLayout: which top-bar controls the user enabled (Advanced Settings editor)
    val playerControlLayout by context.settingsDataStore.data
        .map { prefs -> com.trixsearch.hasikit.player.ControlLayout.parse(prefs[KEY_PLAYER_CONTROL_LAYOUT]) }
        .collectAsState(initial = com.trixsearch.hasikit.player.ControlLayout.DEFAULT_TOP_CONTROLS)

    // Track whether playback was interrupted by a phone call so we can resume
    var wasPlayingBeforeCall by remember { mutableStateOf(false) }

    // Audio focus: request focus before playback to prevent crashes with other media apps
    val audioFocusRequest = remember {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setOnAudioFocusChangeListener { focusChange ->
                when (focusChange) {
                    AudioManager.AUDIOFOCUS_LOSS -> player.pause()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> player.pause()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player.setVolume(30)
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        player.setVolume(100)
                        player.resume()
                    }
                }
            }
            .build()
    }

    // Request audio focus on enter, abandon on exit
    DisposableEffect(Unit) {
        if (audioFocusRequest != null) audioManager.requestAudioFocus(audioFocusRequest)
        onDispose {
            if (audioFocusRequest != null) audioManager.abandonAudioFocusRequest(audioFocusRequest)
        }
    }

    // Resume playback after phone calls
    DisposableEffect(resumeAfterCall) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    when (state) {
                        TelephonyManager.CALL_STATE_RINGING,
                        TelephonyManager.CALL_STATE_OFFHOOK -> {
                            if (player.isPlaying.value) { wasPlayingBeforeCall = true; player.pause() }
                        }
                        TelephonyManager.CALL_STATE_IDLE -> {
                            if (resumeAfterCall && wasPlayingBeforeCall) { wasPlayingBeforeCall = false; player.resume() }
                            else wasPlayingBeforeCall = false
                        }
                    }
                }
            }
            val registered = try {
                telephonyManager.registerTelephonyCallback(context.mainExecutor, callback)
                true
            } catch (e: SecurityException) {
                Log.w(TAG, "TelephonyCallback not registered — READ_PHONE_STATE not granted: ${e.message}")
                false
            }
            onDispose { if (registered) telephonyManager.unregisterTelephonyCallback(callback) }
        } else {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
                    val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                    when (state) {
                        TelephonyManager.EXTRA_STATE_RINGING,
                        TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                            if (player.isPlaying.value) { wasPlayingBeforeCall = true; player.pause() }
                        }
                        TelephonyManager.EXTRA_STATE_IDLE -> {
                            if (!telecomManager.isInCall) {
                                if (resumeAfterCall && wasPlayingBeforeCall) { wasPlayingBeforeCall = false; player.resume() }
                                else wasPlayingBeforeCall = false
                            }
                        }
                    }
                }
            }
            val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            context.registerReceiver(receiver, filter)
            onDispose { context.unregisterReceiver(receiver) }
        }
    }

    // Pause on headphone removal listener
    DisposableEffect(pauseOnHeadphoneRemoval) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && pauseOnHeadphoneRemoval) {
                    player.pause()
                }
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        context.registerReceiver(receiver, filter)
        onDispose { context.unregisterReceiver(receiver) }
    }

    // Screen lock / background audio listener
    DisposableEffect(backgroundAudio) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_SCREEN_OFF && !backgroundAudio) {
                    player.pause()
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        context.registerReceiver(receiver, filter)
        onDispose { context.unregisterReceiver(receiver) }
    }

    // Bug fix #1: Volume Gesture Sensitivity — one full swipe = 0→100%, second = 100→200%
    fun applyVolume(pct: Int) {
        val clamped = pct.coerceIn(0, 200)
        virtualVolumePct = clamped
        val newSystemVol = (minOf(clamped, 100) * maxSystemVolume / 100f).toInt().coerceIn(0, maxSystemVolume)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newSystemVol, 0)
        player.setVolume(clamped)
        volumeFeedback = "Volume $clamped%"
    }

    fun applyBrightness(pct: Int) {
        val clamped = pct.coerceIn(1, 100)
        brightnessPct = clamped
        activity?.window?.let { w -> val p = w.attributes; p.screenBrightness = clamped / 100f; w.attributes = p }
        brightnessFeedback = "☀ Brightness $clamped%"
    }

    // Manual control toggle — single tap shows if hidden, hides if visible
    fun toggleControls() {
        if (!isLocked) showControls = !showControls
    }

    DisposableEffect(videoId) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch {
            player.initialize()
            Log.d(TAG, "[RENDERER] player initialized — signalling surface refresh via playerInitialized flag")
            playerInitialized = true
            val startPos = viewModel.getInitialPosition(videoId)
            // W1 fix: streaming resolves to a tdlib-stream:// URI via PlayerViewModel —
            // no more 60×500 ms poll loop, no growing-file FileDataSource playback.
            val resolvedUrl = when {
                playUrl.isNotBlank() -> playUrl
                telegramFileId.isNotBlank() -> viewModel.resolvePlayUrl(telegramFileId, fileName) ?: return@launch
                else -> return@launch
            }
            if (resolvedUrl.startsWith("file://")) {
                resolvedFilePath = resolvedUrl.removePrefix("file://")
                // P1 Seek UX: pre-extract ~10 evenly spaced preview frames off-thread
                viewModel.preloadSeekThumbnails(videoId, resolvedFilePath, player.getDuration())
            }
            player.playVideo(url = resolvedUrl, startPosition = startPos, videoId = videoId, title = title, thumbnailPath = null)
            // v1.1.2 History-tab fix: record the video into watch_history the moment
            // playback actually starts (the row was never written before, so the Library
            // History tab stayed empty). saveProgress() refreshes watchedAt afterwards.
            viewModel.recordWatchHistory(videoId, title, thumbnail, sourceLabel)
        }
        scope.launch {
            while (isActive) {
                delay(5000)
                if (player.getDuration() > 0) {
                    viewModel.saveProgress(videoId, player.getCurrentPosition(), player.getDuration())
                    // P1 Queue/Up Next: pre-buffer next item at ~90 %, auto-advance at 95 %
                    maybeAdvanceQueue(player, viewModel, videoId, queue, onPlayVideo, autoplayNext)
                }
            }
        }
        onDispose {
            scope.cancel()
            viewModel.saveProgress(videoId, player.getCurrentPosition(), player.getDuration())
            player.stop()
            playerInitialized = false
        }
    }

    DisposableEffect(Unit) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        // v1.1.2 notch fix: render into the display cutout so Compose receives REAL cutout
        // insets. With the default cutout mode the window is letterboxed away from the
        // camera notch, displayCutout insets arrive as zero and the rotate/lock buttons
        // end up underneath the camera dot. SHORT_EDGES + safeDrawing padding in
        // PlayerControls keeps every control clear of the notch in any orientation.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            activity?.window?.attributes = activity?.window?.attributes?.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                activity?.window?.attributes = activity?.window?.attributes?.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
            }
            activity?.window?.let { w -> val p = w.attributes; p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; w.attributes = p }
        }
    }

    // P1 Seek UX: duration becomes available only after prepare() — preload previews then
    var seekPreviewsLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(durationState.longValue) {
        val dur = durationState.longValue
        if (!seekPreviewsLoaded && dur > 0L) {
            seekPreviewsLoaded = true
            viewModel.preloadSeekThumbnails(videoId, resolvedFilePath, dur)
        }
    }

    // End countdown (kept for the no-queue case)
    LaunchedEffect(isEnded) {
        if (isEnded) {
            if (queue.isEmpty()) {
                showEndCountdown = true
                endCountdown = 5
                while (endCountdown > 0) {
                    delay(1000L)
                    endCountdown--
                }
                showEndCountdown = false
                player.restartFromBeginning()
            }
            // With a queue, maybeAdvanceQueue already navigated at 95 % — nothing to do.
        } else {
            showEndCountdown = false
            endCountdown = 0
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                // FIX: black screen — inflate PlayerView from XML so app:surface_type="texture_view"
                // can be applied (Media3 1.5.1 exposes no public surface-type setter).
                val inflated = android.view.LayoutInflater.from(ctx)
                    .inflate(com.trixsearch.hasikit.R.layout.player_view_texture, null, false) as PlayerView
                inflated.apply {
                    this.player = player.getPlayerInstance()
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    post { requestLayout(); invalidate() }
                }
            },
            update = { view ->
                val instance = player.getPlayerInstance()
                if (view.player !== instance || playerInitialized) {
                    Log.d(TAG, "[RENDERER] re-attaching player to PlayerView surface playerInitialized=$playerInitialized")
                    view.player = null
                    view.player = instance
                    view.post { view.requestLayout(); view.invalidate() }
                }
                view.resizeMode = fitMode.resizeMode
                view.scaleX = videoScale
                view.scaleY = videoScale
            },
            modifier = Modifier.fillMaxSize()
        )

        // Gesture layer (W10 decomposition) — controls toggling + drag gestures
        if (!isLocked) {
            GestureLayer(
                player = player,
                duration = { durationState.longValue },
                isPlaying = isPlaying,
                playbackSpeed = playbackSpeed,
                onSingleTap = { toggleControls() },
                onSeekPreview = { t ->
                    if (t != null) { seekPreviewTime = t; showSeekPreview = true } else showSeekPreview = false
                },
                onSeekFeedback = { seekFeedback = it },
                onSpeedFeedback = { speedFeedback = it },
                onVolumeFeedback = { volumeFeedback = it },
                onBrightnessFeedback = { brightnessFeedback = it },
                applyVolume = { applyVolume(it) },
                applyBrightness = { applyBrightness(it) },
                currentVolumePct = { virtualVolumePct },
                currentBrightnessPct = { brightnessPct },
                onVideoScaleChange = { videoScale = it },
                currentVideoScale = videoScale,
                scope = controlsScope
            )
        } else {
            // LOCKED — inert full-screen layer that swallows taps so they never reach
            // the AndroidView below (v1.1.5: no more temporary unlock chip; the
            // always-visible unlock button at the bottom of the Box is the affordance).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { })
                    }
            )
        }

        // Feedback overlays
        seekFeedback?.let { FeedbackPill(it, Modifier.align(Alignment.Center).padding(bottom = 80.dp)) }
        if (showSeekPreview) {
            SeekPreviewOverlay(
                seekPreviewTime = seekPreviewTime,
                modifier = Modifier.align(Alignment.Center).padding(bottom = 120.dp)
            )
        }
        speedFeedback?.let { FeedbackPill(it, Modifier.align(Alignment.Center).padding(bottom = 80.dp)) }
        volumeFeedback?.let { FeedbackPill(it, Modifier.align(Alignment.CenterStart).padding(start = 40.dp, bottom = 80.dp)) }
        brightnessFeedback?.let { FeedbackPill(it, Modifier.align(Alignment.CenterEnd).padding(end = 40.dp, bottom = 80.dp)) }
        fitOverlayText?.let { FeedbackPill(it, Modifier.align(Alignment.Center).padding(bottom = 80.dp)) }

        BufferingIndicator(
            isBuffering = isBuffering,
            errorVisible = error != null,
            modifier = Modifier.align(Alignment.Center)
        )

        if (showEndCountdown) {
            EndCountdownOverlay(
                autoplayNext = autoplayNext,
                endCountdown = endCountdown,
                onCancel = { showEndCountdown = false; endCountdown = 0 },
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // v1.1.5: the old temporary center unlock chip is REPLACED by the
        // always-visible unlock button below (white, black border, grey shadow).

        // v1.1.5: LOCKED-STATE UNLOCK BUTTON — always visible while locked, bottom
        // centre, rendered LAST so it is the topmost (fully clickable) element.
        // White fill + black border + grey shadow per the request ("the unlock
        // button goes all the way Up, which is not clickable, make it clickable and
        // make it of white color with black border and grey shadow"). Pops in with
        // the M3 expressive spring scale.
        androidx.compose.animation.AnimatedVisibility(
            visible = isLocked,
            enter = androidx.compose.animation.scaleIn(
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                )
            ) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 24.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = CircleShape,
                        ambientColor = Color(0xFF9E9E9E),
                        spotColor = Color(0xFF6E6E6E)
                    )
                    .background(Color.White, CircleShape)
                    .border(2.dp, Color.Black, CircleShape)
                    .clickable {
                        com.trixsearch.hasikit.util.Haptics.tap()
                        isLocked = false
                        showControls = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.LockOpen,
                    contentDescription = "Unlock player",
                    tint = Color.Black,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        if (error != null) {
            ErrorOverlay(
                error = error!!,
                onRetry = {
                    // W9 fix: Retry actually re-resolves the stream when playUrl is empty
                    // (was a no-op in the streaming path).
                    controlsScope.launch {
                        val url = when {
                            playUrl.isNotBlank() -> playUrl
                            telegramFileId.isNotBlank() ->
                                viewModel.resolvePlayUrl(telegramFileId, fileName)
                            else -> null
                        }
                        if (url != null) {
                            player.playVideo(url = url, startPosition = player.getCurrentPosition(), videoId = videoId, title = title, thumbnailPath = null)
                        }
                    }
                },
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Controls overlay — W9: auto-hides after 3 s; any tap toggles
        AnimatedVisibility(visible = showControls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
                PlayerControls(
                        title = title,
                        player = player,
                        isPlaying = isPlaying,
                        isEnded = isEnded,
                        playbackSpeed = playbackSpeed,
                        repeatMode = repeatMode,
                        audioTracks = audioTracks,
                        subtitleTracks = subtitleTracks,
                        fitMode = fitMode,
                        videoScale = videoScale,
                        onBack = onBack,
                        onTogglePlay = {
                            when {
                                isEnded -> player.restartFromBeginning()
                                isPlaying -> player.pause()
                                else -> player.resume()
                            }
                        },
                        onCycleFitMode = {
                            val idx = FIT_CYCLE.indexOf(fitMode)
                            fitMode = FIT_CYCLE[(idx + 1) % FIT_CYCLE.size]
                            fitOverlayText = fitMode.label
                            controlsScope.launch { delay(2000); fitOverlayText = null }
                        },
                        onLock = { isLocked = true; showControls = false },
                        onRotate = {
                            isLandscape = !isLandscape
                            activity?.requestedOrientation = if (isLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        },
                        onSpeedSheet = { showSpeedSheet = true },
                        onResetZoom = { videoScale = 1f },
                        hasNextInQueue = queue.isNotEmpty(),
                        onPlayNext = { queue.firstOrNull()?.let(onPlayVideo) },
                        durationState = durationState,
                        seekThumbnail = { posMs -> viewModel.getSeekThumbnail(videoId, posMs) },
                        enabledControls = playerControlLayout.toSet()
                    )
            }
        }

        // Speed bottom sheet
        if (showSpeedSheet) {
            SpeedBottomSheet(
                currentSpeed = playbackSpeed,
                onSpeedSelected = { speed -> player.setSpeed(speed); showSpeedSheet = false },
                onDismiss = { showSpeedSheet = false }
            )
        }
    }
}

/**
 * P1 Queue/Up Next logic (vega WATCHED_FRACTION pattern), extracted so it is testable
 * and callable from the progress tick: at ~90 % pre-buffer the next item, at 95 %
 * auto-advance via [onPlayVideo] (which navigates to the next player entry).
 */
fun maybeAdvanceQueue(
    player: HasikitPlayer,
    viewModel: PlayerViewModel,
    currentVideoId: String,
    queue: List<com.trixsearch.hasikit.domain.model.Video>,
    onPlayVideo: (com.trixsearch.hasikit.domain.model.Video) -> Unit,
    autoplayNext: Boolean
) {
    if (queue.isEmpty()) return
    val duration = player.getDuration()
    val position = player.getCurrentPosition()
    if (duration <= 0L) return
    val fraction = position.toFloat() / duration.toFloat()
    val next = queue.firstOrNull() ?: return
    if (fraction >= WATCHED_FRACTION_AUTO_ADVANCE) {
        if (autoplayNext) {
            Log.d(TAG, "[QUEUE] auto-advancing to next video at fraction=$fraction")
            viewModel.saveProgress(currentVideoId, duration, duration)
            onPlayVideo(next)
        }
    } else if (fraction >= PREBUFFER_FRACTION) {
        Log.d(TAG, "[QUEUE] pre-buffering next video fileId=${next.telegramFileId}")
        viewModel.prebuffer(next.telegramFileId)
    }
}
