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
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.FolderOpen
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.trixsearch.hasikit.util.t
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
import androidx.datastore.preferences.core.edit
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
// v1.1.15: the user's custom aspect ratios (comma-separated "W:H" strings — same
// key SettingsViewModel writes; the setting now lives in Player Settings and is
// WIRED INTO the player's aspect cycle, which previously ignored it entirely).
private val KEY_CUSTOM_ASPECT_RATIOS = androidx.datastore.preferences.core.stringPreferencesKey("custom_aspect_ratios")

/** One stop of the aspect cycle: a built-in mode or a user-defined W:H ratio. */
internal data class AspectChoice(val mode: VideoFitMode?, val ratio: Float?, val label: String)

/** "18:9" → 2f (null when unparseable). */
internal fun parseAspectRatio(spec: String): Float? {
    val parts = spec.split(":")
    if (parts.size != 2) return null
    val w = parts[0].trim().toFloatOrNull() ?: return null
    val h = parts[1].trim().toFloatOrNull() ?: return null
    return if (w > 0f && h > 0f) w / h else null
}

// v1.1.14 (language gaps — "aspect ratios name" not translating): each mode
// carries an i18n KEY resolved through t() at display time instead of a
// hardcoded English label (the old "Fit"/"Fill"/… labels stayed English in
// every language).
enum class VideoFitMode(val labelKey: String, val resizeMode: Int) {
    FIT("aspect_fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL("aspect_fill", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    ZOOM("aspect_zoom", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FIXED_WIDTH("aspect_169", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH),
    FIXED_HEIGHT("aspect_43", AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT),
    STRETCH("aspect_stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL),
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
    // v1.1.17 SRT: the .srt the DownloadWorker saved beside the video file — the
    // player attaches it as a side-loaded track so it shows in the subtitle picker.
    companionSubtitlePath: String? = null,
    queue: List<com.trixsearch.hasikit.domain.model.Video> = emptyList(),
    onPlayVideo: (com.trixsearch.hasikit.domain.model.Video) -> Unit = {},
    // v1.1.7 (issue #15 pt.9): navigate to the maintainer chat with a pre-filled
    // debug report after a playback error. Null keeps the overlay minimal.
    onOpenFeedback: (() -> Unit)? = null,
    // v1.1.7 (issue #15 pt.7): hand the video to an external player app.
    onOpenInExternal: (() -> Unit)? = null,
    // v1.1.18 Watch Party: opens another videoId (the host switched the video).
    onOpenVideoId: (String) -> Unit = {},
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
    // v1.1.6 (issue #12): the unlock button auto-hides 2 s after locking ("it should
    // disappear automatically in 2 seconds") and a single tap ANYWHERE else on the
    // locked screen toggles it back ("else if in locked screen I single touch
    // elsewhere other than unlock button it should disappear or appear on click").
    var showUnlockButton by rememberSaveable { mutableStateOf(true) }
    // v1.1.6 (issue #12): scrubbing hoisted from PositionBar — the controls auto-hide
    // timer pauses while the user holds the progress bar ("it sometimes disappears
    // after a time so make it appear till the touch response").
    var isScrubbing by remember { mutableStateOf(false) }
    // v1.1.13: true while ANY player overlay (AV/equalizer/speed/jump sheets) is open —
    // pins the controls on screen so they never auto-hide mid-interaction.
    var controlsPinned by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    // v1.1.18 Watch Party (issue #16): the Create/Join sheet + the live room state.
    var showWatchPartySheet by remember { mutableStateOf(false) }
    val watchPartyPhase by com.trixsearch.hasikit.party.WatchPartyController.phase.collectAsState()
    var fitMode by remember { mutableStateOf(VideoFitMode.FIT) }
    var fitOverlayText by remember { mutableStateOf<String?>(null) }
    // v1.1.14: localized aspect labels resolved IN COMPOSITION (t() is composable);
    // the cycle callback is a plain lambda, so it reads from this map instead.
    val fitLabels = VideoFitMode.entries.associateWith { mode -> com.trixsearch.hasikit.util.t(mode.labelKey) }

    // v1.1.15 (custom aspect ratios — now REALLY in the cycle): built-in modes
    // first, then every user-defined W:H from Player Settings, VLC-style stretch.
    var customRatioSpec by remember { mutableStateOf<String?>(null) }   // e.g. "18:9" when active
    val customAspectRatios by context.settingsDataStore.data
        .map { it[KEY_CUSTOM_ASPECT_RATIOS]?.split(",")?.mapNotNull { s -> s.trim().takeIf { x -> parseAspectRatio(x) != null } } ?: emptyList() }
        .collectAsState(initial = emptyList())

    // v1.1.15 (local-video recovery): when a content:// URI cannot be opened
    // (lost SAF grant), offer to re-select the file or grant video access.
    var overrideUrl by remember { mutableStateOf<String?>(null) }       // from the re-select picker
    var playAttempt by remember { mutableStateOf(0) }                    // bump = retry the play effect
    var grantLostUri by remember { mutableStateOf<String?>(null) }      // shows the recovery dialog
    // v1.1.16: the failing URI as it was when the dialog opened — feeds the
    // re-select repair (persist the fresh URI over the broken local_videos row).
    var grantLostUriSnapshot by remember { mutableStateOf<String?>(null) }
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
    // v1.1.13 CRITICAL FIX (the "resizing the player blinks / goes black a second"):
    // the old update block re-attached the ExoPlayer to the PlayerView on EVERY
    // recomposition while playerInitialized stayed true — every state change (fit
    // mode, zoom, progress ticks, rotation) tore the surface down and rebuilt it,
    // flashing black. The view now attaches the player instance exactly ONCE (or
    // when the instance genuinely changes); resize/zoom changes only touch the view
    // properties — the surface survives, so resizing looks like STRETCHING, not a
    // black blink.
    var surfaceAttached by remember { mutableStateOf(false) }
    // Shared duration holder — written by PositionBar's leaf poller (W10), read by the
    // gesture layer at gesture time without recomposing the whole screen.
    val durationState = remember { mutableLongStateOf(0L) }
    // P1 Seek UX: local file path backing playback (for seek thumbnail extraction)
    var resolvedFilePath by remember { mutableStateOf<String?>(localPath) }
    // v1.1.8 (issue #17 — VLC parity): the equalizer, attached to the player's audio
    // session. ONE instance per player entry; released when the screen goes away.
    val equalizerController = remember {
        com.trixsearch.hasikit.player.EqualizerController(player)
    }
    DisposableEffect(Unit) {
        onDispose { equalizerController.release() }
    }

    // v1.1.18 Watch Party (issue #16): attach THIS player to the party session —
    // the controller locks watcher controls at the player level, follows host
    // video switches, and surfaces notices as toasts. Detached on dispose.
    // (t() is composable — the notice strings resolve HERE, before the effect.)
    val partyHostOnlyMsg = t("watch_party_host_only")
    val partyHostLeftMsg = t("watch_party_host_left")
    val partyKickedMsg = t("watch_party_kicked")
    // v1.1.21 (approval flow): the host declined the knock / blocked the name.
    val partyRejectedMsg = t("watch_party_rejected")
    val partyBlockedMsg = t("watch_party_blocked_toast")
    DisposableEffect(Unit) {
        val party = com.trixsearch.hasikit.party.WatchPartyController
        party.attachPlayer(player)
        party.onNotice = { key ->
            val msg = when (key) {
                "host_only" -> partyHostOnlyMsg
                "host_left" -> partyHostLeftMsg
                "kicked" -> partyKickedMsg
                "rejected" -> partyRejectedMsg
                "blocked" -> partyBlockedMsg
                else -> key
            }
            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
        }
        party.onNavigateToVideo = { targetVideoId ->
            if (targetVideoId != videoId) onOpenVideoId(targetVideoId)
        }
        onDispose {
            party.onNotice = null
            party.onNavigateToVideo = null
            party.detachPlayer(player)
        }
    }

    // W9 fix: controls auto-hide after CONTROLS_HIDE_DELAY, reset by any interaction
    // (any tap toggles/re-shows controls, which restarts this effect).
    // v1.1.6 (issue #12): paused while scrubbing the progress bar (see isScrubbing).
    // v1.1.13 (VLC parity): paused while ANY overlay is interacting with the user —
    // "when someone interact with any items like equaliser or anything in the player,
    // it should not disappear on that time" — sheets/dialogs PIN the controls open.
    LaunchedEffect(showControls, isLocked, isPlaying, isEnded, error, isScrubbing, controlsPinned) {
        if (showControls && !isLocked && !isScrubbing && !controlsPinned) {
            delay(CONTROLS_HIDE_DELAY)
            showControls = false
        }
    }
    // v1.1.13: showControls turns itself ON whenever an overlay pins the controls —
    // the AV/equalizer/speed sheets must never sit over a hidden control set.
    LaunchedEffect(controlsPinned) {
        if (controlsPinned) showControls = true
    }

    // v1.1.6 (issue #12): IMMERSIVE full screen — "when player controls hide on the
    // same time I should see a full Screen view, right now time and battery shown".
    // The status bar / navigation bar hide together WITH the controls and come back
    // when the controls do (swipe-reveal, BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE).
    // v1.1.16 FIX (request: "after locking the player, upper notifications and
    // down sidebar buttons should hide like it works without player lock"):
    // the old condition `showControls || isLocked` FORCE-SHOWED the system bars
    // while locked — the exact opposite. Locked now hides them exactly like the
    // unlocked-hidden state (locking also sets showControls=false, so the bars
    // only ever show while the controls are visible).
    LaunchedEffect(showControls) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (showControls) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // v1.1.6 (issue #12): unlock-button 2 s auto-hide — visible right after locking,
    // hidden 2 s later; any tap on the locked layer re-reveals (restarts the timer).
    LaunchedEffect(isLocked, showUnlockButton) {
        if (isLocked && showUnlockButton) {
            delay(2_000L)
            showUnlockButton = false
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
            // v1.1.11: SAF content:// URIs (custom download folder = SAF tree) must pass
            // through AS-IS — the old branch prefixed EVERYTHING with "file://", and
            // "file://content://…" is a malformed URI ExoPlayer can never open.
            !localPath.isNullOrBlank() -> when {
                localPath.startsWith("file://") -> localPath
                localPath.startsWith("content://") -> localPath
                else -> "file://$localPath"
            }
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
    // v1.1.6 (issue #12): subtitle appearance (Advanced Settings → Subtitle Appearance)
    // drives the Compose subtitle overlay + hides Media3's built-in subtitle view.
    val subtitleAppearance by context.settingsDataStore.data
        .map { prefs -> com.trixsearch.hasikit.ui.screens.settings.SubtitleAppearanceStore.read(prefs) }
        .collectAsState(initial = com.trixsearch.hasikit.ui.screens.settings.SubtitleAppearanceStore.DEFAULTS)
    // v1.1.6 (issue #12): live cues rendered through the customizable overlay.
    val cues by player.cues.collectAsState()
    // v1.1.6 (issue #12): external (gallery / ACTION_VIEW) videos skip ALL DB writes —
    // no watch-history rows, no watch-progress rows for "external_*" ids.
    val isExternalVideo = videoId.startsWith("external_")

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

    DisposableEffect(videoId, playAttempt) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch {
            player.initialize()
            Log.d(TAG, "[RENDERER] player initialized — signalling surface refresh via playerInitialized flag")
            playerInitialized = true
            // v1.1.7 (issue #15 pt.18): Metrolist-style dynamic theme — every video
            // that starts rolls the RandomThemeBus (hash-stable: same video → same
            // palette). No-op while a fixed accent is selected; with RANDOM the
            // whole app re-themes live as the user moves between videos.
            com.trixsearch.hasikit.ui.theme.RandomThemeBus.roll(videoId)
            // v1.1.6: external videos never had a saved position — always start at 0.
            val startPos = if (isExternalVideo) 0L else viewModel.getInitialPosition(videoId)
            // W1 fix: streaming resolves to a tdlib-stream:// URI via PlayerViewModel —
            // no more 60×500 ms poll loop, no growing-file FileDataSource playback.
            val resolvedUrl = when {
                // v1.1.15: a re-selected URI (grant-recovery picker) wins.
                overrideUrl != null -> overrideUrl!!
                playUrl.isNotBlank() -> playUrl
                // v1.1.10: videoId passed along so a STALE file id (post-restart TDLib)
                // can be re-resolved from the message before playback starts.
                telegramFileId.isNotBlank() -> viewModel.resolvePlayUrl(telegramFileId, fileName, videoId) ?: return@launch
                else -> return@launch
            }
            // v1.1.15 (the "local videos still don't play" fix): SAF grants die
            // silently on some OEM pickers / ACTION_VIEW recreations, and the play
            // then died with Source error 2000 (EACCES). Repair before playing:
            // the URI as-is when it opens, else its MediaStore twin (media.documents
            // "msf:N" IS a MediaStore row — opens under READ_MEDIA_VIDEO with no
            // SAF grant). Neither opens → the recovery dialog instead of a crash.
            var finalUrl = resolvedUrl
            if (resolvedUrl.startsWith("content://")) {
                val playable = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.trixsearch.hasikit.util.LocalMedia.resolvePlayable(
                        context, android.net.Uri.parse(resolvedUrl)
                    )
                }
                if (playable == null) {
                    Log.w(TAG, "[PLAY] content URI unopenable (grant lost) — showing recovery dialog")
                    com.trixsearch.hasikit.util.DiagLog.log(TAG, "[PLAY] GRANT_LOST url=${resolvedUrl.take(160)}")
                    grantLostUri = resolvedUrl
                    return@launch
                }
                finalUrl = playable.toString()
            }
            if (resolvedUrl.startsWith("file://")) {
                resolvedFilePath = resolvedUrl.removePrefix("file://")
                // P1 Seek UX: pre-extract ~10 evenly spaced preview frames off-thread
                viewModel.preloadSeekThumbnails(videoId, resolvedFilePath, player.getDuration())
            }
            player.playVideo(url = finalUrl, startPosition = startPos, videoId = videoId, title = title, thumbnailPath = null, companionSubtitlePath = companionSubtitlePath)
            // v1.1.2 History-tab fix: record the video into watch_history the moment
            // playback actually starts — SKIPPED for external/gallery videos.
            if (!isExternalVideo) {
                viewModel.recordWatchHistory(videoId, title, thumbnail, sourceLabel)
            }
        }
        scope.launch {
            while (isActive) {
                delay(5000)
                if (player.getDuration() > 0) {
                    if (!isExternalVideo) {
                        viewModel.saveProgress(videoId, player.getCurrentPosition(), player.getDuration())
                    }
                    // P1 Queue/Up Next: pre-buffer next item at ~90 %, auto-advance at 95 %
                    maybeAdvanceQueue(player, viewModel, videoId, queue, onPlayVideo, autoplayNext)
                }
            }
        }
        onDispose {
            scope.cancel()
            if (!isExternalVideo) {
                viewModel.saveProgress(videoId, player.getCurrentPosition(), player.getDuration())
            }
            player.stop()
            playerInitialized = false
        }
    }

    DisposableEffect(Unit) {
        // v1.1.6 (issue #12): orientation guard — "After completing a video, screen
        // turns to Portrait" — the auto-advance navigation replaces THIS player entry
        // with the NEXT one; the old unconditional UNSPECIFIED reset on dispose let the
        // device's portrait sensor kick in between the two entries (the flash). A
        // process-wide counter keeps the orientation locked while ANY player entry is
        // alive; the reset only happens when the LAST one goes away.
        PlayerOrientationGuard.activePlayers++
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
            PlayerOrientationGuard.activePlayers--
            if (PlayerOrientationGuard.activePlayers <= 0) {
                PlayerOrientationGuard.activePlayers = 0
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    activity?.window?.attributes = activity?.window?.attributes?.apply {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                    }
                }
                activity?.window?.let { w -> val p = w.attributes; p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; w.attributes = p }
                // v1.1.6: leave immersive mode when the player is fully closed
                activity?.window?.let { w ->
                    runCatching {
                        WindowCompat.getInsetsController(w, w.decorView)
                            .show(WindowInsetsCompat.Type.systemBars())
                    }
                }
            }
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

    // End-of-video handling — v1.1.6 (issue #12): "by default play next video when a
    // video ends, if there is no video stop the video and put there play again button".
    // With a queue: advance IMMEDIATELY on the actual end (the 95 % tick may have been
    // missed on short videos). Without a queue: playback STOPS and the EndedOverlay
    // offers a Play Again button — the silent 5-second auto-restart is gone.
    LaunchedEffect(isEnded) {
        if (isEnded) {
            if (queue.isNotEmpty()) {
                if (autoplayNext) {
                    Log.d(TAG, "[QUEUE] video ended — advancing to next video")
                    viewModel.saveProgress(videoId, player.getDuration(), player.getDuration())
                    onPlayVideo(queue.first())
                }
            }
            // No queue → STOP here; the EndedOverlay below carries the Play Again button.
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
                    // v1.1.6 (issue #12): the built-in subtitle view is hidden — subtitles
                    // render through the customizable Compose overlay (SubtitleOverlay)
                    // which honors the Advanced-Settings appearance (bg/radius/border/
                    // shadow/color/size) that Media3's SubtitleView cannot express.
                    subtitleView?.visibility = android.view.View.GONE
                    post { requestLayout(); invalidate() }
                }
            },
            update = { view ->
                // v1.1.13: attach ONCE (or when the instance really changes) — never
                // on every recomposition. See the surfaceAttached comment above.
                val instance = player.getPlayerInstance()
                if (instance != null && view.player !== instance) {
                    Log.d(TAG, "[RENDERER] attaching player instance to PlayerView surface")
                    view.player = instance
                    view.post { view.requestLayout(); view.invalidate() }
                    surfaceAttached = true
                } else if (!surfaceAttached && playerInitialized) {
                    Log.d(TAG, "[RENDERER] post-init attach — player became ready after the view")
                    view.player = player.getPlayerInstance()
                    view.post { view.requestLayout(); view.invalidate() }
                    surfaceAttached = view.player != null
                }
                // v1.1.15: a CUSTOM ratio (Player Settings) stretches the frame to
                // the user's W:H; built-ins keep their resize mode. media3's
                // PlayerView only forwards resizeMode — the aspectRatio itself
                // lives on its INNER AspectRatioFrameLayout (child 0), so that is
                // what gets the override, and it is reset from the live video size
                // when leaving a custom stop.
                // media3's AspectRatioFrameLayout exposes setAspectRatio() but NO
                // getter, so Kotlin cannot synthesize an `aspectRatio` property —
                // the setter is called directly.
                val contentFrame = view.getChildAt(0) as? AspectRatioFrameLayout
                val ratio = customRatioSpec?.let { parseAspectRatio(it) }
                if (ratio != null) {
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                    contentFrame?.setAspectRatio(ratio)
                } else {
                    view.resizeMode = fitMode.resizeMode
                    val vw = player.getVideoWidth()
                    val vh = player.getVideoHeight()
                    if (vw > 0 && vh > 0) contentFrame?.setAspectRatio(vw.toFloat() / vh)
                }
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
            // LOCKED — full-screen layer that swallows taps so they never reach the
            // AndroidView below. v1.1.6 (issue #12): a single touch ANYWHERE toggles the
            // unlock bar's visibility; the bar re-reveals on tap.
            // v1.1.13 (VLC parity — "Swipe to unlock player lock animation is not there,
            // so make it perfect and should look like vlc player"): a real swipe-to-unlock
            // SLIDER — a pill track with a draggable knob, exactly VLC's locked-screen
            // unlock bar. Drag the knob to the right edge to unlock (haptic + smooth
            // finish); release early and it springs back. Tap anywhere else to show/
            // hide the bar.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = {
                            showUnlockButton = !showUnlockButton
                        })
                    }
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showUnlockButton,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    SwipeToUnlockBar(
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(bottom = 28.dp),
                        onUnlocked = {
                            isLocked = false
                            showControls = true
                            showUnlockButton = false
                        }
                    )
                }
            }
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

        // v1.1.6 (issue #12): subtitles render through the customizable overlay —
        // same styling widget as the settings' live preview (WYSIWYG); lifted above
        // the bottom bar while the controls are on screen.
        // v1.1.13 CRITICAL FIX ("subtitles are showing at the TOP of the video, I want
        // them in the bottom like VLC"): the overlay was never aligned to the parent
        // Box — a wrap-content Box defaults to the TOP of the player. It now anchors
        // to the bottom (zIndex keeps it above controls/gl layers), exactly the
        // bottom-of-screen position VLC renders at, lifting over the control bar
        // when the controls are visible.
        SubtitleOverlay(
            cues = cues,
            appearance = subtitleAppearance,
            lifted = showControls,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(6f)
        )

        // v1.1.18 (request: "clicking a file plays it directly, but until it
        // starts show that the video is loading with a progress bar and a
        // percentage of how much is loaded"): the center loader now covers the
        // WHOLE load window — async URL resolution (before the player even
        // buffers) AND ExoPlayer buffering — and shows "Loading… X%" with the
        // live buffered percentage while the stream fills.
        var loadPercent by remember { mutableStateOf(0) }
        LaunchedEffect(isBuffering, playerInitialized) {
            if (isBuffering || !playerInitialized) {
                while (true) {
                    loadPercent = player.getBufferedPercentage()
                    delay(250)
                }
            }
        }
        // v1.1.20 (request: "on single touch I see the player options and the
        // play/pause button overlaps my circular progress bar"): the center
        // loader now shows ONLY while the controls are hidden — when the
        // controls are up, the play/pause button itself is the loader.
        BufferingIndicator(
            isBuffering = (isBuffering || !playerInitialized) && !showControls,
            errorVisible = error != null,
            percent = if (isBuffering || !playerInitialized) loadPercent else 0,
            modifier = Modifier.align(Alignment.Center)
        )

        // v1.1.6 (issue #12): no-queue end state — playback has STOPPED; the Play
        // Again button (plus next-video, if any) replaces the old auto-restart.
        if (isEnded && error == null) {
            EndedOverlay(
                hasNext = queue.isNotEmpty(),
                onReplay = { player.restartFromBeginning() },
                onPlayNext = { queue.firstOrNull()?.let(onPlayVideo) },
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // v1.1.13 (VLC parity): the swipe-to-unlock BAR inside the locked layer ABOVE
        // replaced the old unlock button — a draggable knob that unlocks at the end of
        // the track, springs back when released early.

        // v1.1.15 (local-video grant recovery): the URI could not be opened even
        // through the MediaStore twin — offer granting video access (usually
        // fixes the twin path) or re-selecting the file (fresh persistable grant).
        // v1.1.16: a snapshot of the failing URI feeds the re-select repair above
        // (the callback runs after grantLostUri is cleared).
        grantLostUri?.let { failingUri ->
            grantLostUriSnapshot = failingUri
            val videoPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) playAttempt++   // re-run the play effect; the twin opens now
                else grantLostUri = null
            }
            val reselectLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
            ) { uri ->
                grantLostUri = null
                if (uri != null) {
                    com.trixsearch.hasikit.util.LocalMedia.takePersistableGrant(context, uri)
                    // v1.1.16 ("it plays that file but without import"): persist the
                    // re-selected URI into the local_videos row so the import is
                    // REPAIRED, not just played once — next time it opens directly.
                    grantLostUriSnapshot?.let { oldUri ->
                        viewModel.updateLocalVideoUri(oldUri, uri.toString())
                    }
                    overrideUrl = uri.toString()
                    playAttempt++
                }
            }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { grantLostUri = null },
                icon = { androidx.compose.material3.Icon(Icons.Default.FolderOpen, null) },
                title = { androidx.compose.material3.Text(com.trixsearch.hasikit.util.t("local_video_permission_title"), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) },
                text = { androidx.compose.material3.Text(com.trixsearch.hasikit.util.t("local_video_permission_lost"), style = androidx.compose.material3.MaterialTheme.typography.bodySmall) },
                confirmButton = {
                    androidx.compose.material3.Button(onClick = {
                        val perm = if (android.os.Build.VERSION.SDK_INT >= 33)
                            android.Manifest.permission.READ_MEDIA_VIDEO
                        else android.Manifest.permission.READ_EXTERNAL_STORAGE
                        videoPermissionLauncher.launch(perm)
                    }) { androidx.compose.material3.Text(com.trixsearch.hasikit.util.t("grant_video_access")) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        runCatching { reselectLauncher.launch(arrayOf("video/*")) }
                    }) { androidx.compose.material3.Text(t("reselect_video")) }
                }
            )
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
                                viewModel.resolvePlayUrl(telegramFileId, fileName, videoId)
                            else -> null
                        }
                        if (url != null) {
                            // v1.1.15: repair lost-grant content URIs on retry too.
                            val repaired = if (url.startsWith("content://")) {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    com.trixsearch.hasikit.util.LocalMedia.resolvePlayable(
                                        context, android.net.Uri.parse(url)
                                    )?.toString()
                                }
                            } else url
                            if (repaired != null) {
                                player.playVideo(url = repaired, startPosition = player.getCurrentPosition(), videoId = videoId, title = title, thumbnailPath = null)
                            }
                        }
                    }
                },
                // v1.1.8 (issue #17): Send Feedback — build the WHOLE debug report
                // (version, device, error, STACK TRACE, the playback-pipeline
                // diagnostic tail and the relevant code map), write it to a real
                // .txt file in cacheDir and route it to the maintainer chat, which
                // sends it as a TEXT FILE (Telegram document) — not a chat message.
                onSendFeedback = onOpenFeedback?.let { nav ->
                    {
                        val report = com.trixsearch.hasikit.util.buildPlayerFeedbackReport(
                            context = context,
                            stage = "player-error-overlay",
                            videoId = videoId,
                            title = title,
                            fileName = fileName,
                            playUrl = playUrl,
                            errorMessage = error!!.message,
                            httpStatusCode = error!!.httpStatusCode,
                            errorCode = null,
                            stackTrace = error!!.stackTrace
                        )
                        val reportFile = com.trixsearch.hasikit.util.writeDebugReportFile(context, report)
                        if (reportFile != null) {
                            com.trixsearch.hasikit.util.PendingFeedback.offerFile(reportFile)
                        } else {
                            com.trixsearch.hasikit.util.PendingFeedback.offer(report)
                        }
                        nav()
                    }
                },
                // v1.1.7 (issue #15 pt.7): Open in — external player fallback
                onOpenInExternal = onOpenInExternal,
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
                        // v1.1.8 (issue #17 — VLC parity): the FILE title the top bar shows
                        fileName = fileName,
                        equalizerController = equalizerController,
                        onBack = onBack,
                        onTogglePlay = {
                            // v1.1.18 Watch Party: the PLAYER blocks watcher controls
                            // (toast "only the Host can control playback") — every
                            // control path funnels through the same lock.
                            when {
                                isEnded -> player.restartFromBeginning()
                                isPlaying -> player.pause()
                                else -> player.resume()
                            }
                        },
                        onCycleFitMode = {
                            // v1.1.15: the cycle now includes the user's CUSTOM
                            // ratios from Player Settings (they were configured but
                            // never applied before). Built-ins first, then customs.
                            val cycle: List<AspectChoice> =
                                FIT_CYCLE.map { AspectChoice(it, null, fitLabels[it] ?: "") } +
                                    customAspectRatios.map { AspectChoice(null, parseAspectRatio(it), it) }
                            val currentIdx = cycle.indexOfFirst { c ->
                                (c.mode != null && c.mode == fitMode && customRatioSpec == null) ||
                                    (c.ratio != null && customRatioSpec == c.label)
                            }.let { if (it < 0) 0 else it }
                            val next = cycle[(currentIdx + 1) % cycle.size]
                            if (next.mode != null) {
                                fitMode = next.mode
                                customRatioSpec = null
                                fitOverlayText = next.label
                            } else {
                                customRatioSpec = next.label
                                fitOverlayText = next.label
                            }
                            controlsScope.launch { delay(2000); fitOverlayText = null }
                        },
                        onLock = { isLocked = true; showControls = false },
                        onRotate = {
                            isLandscape = !isLandscape
                            activity?.requestedOrientation = if (isLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        },
                        onSpeedSheet = { showSpeedSheet = true },
                        onResetZoom = { videoScale = 1f },
                        // v1.1.18 Watch Party (issue #16): the groups-icon button in
                        // the top bar opens the Create/Join sheet.
                        onWatchParty = { showWatchPartySheet = true },
                        hasNextInQueue = queue.isNotEmpty(),
                        onPlayNext = { queue.firstOrNull()?.let(onPlayVideo) },
                        // v1.1.20: the center button is the loader while buffering,
                        // and the overflow carries the autoplay-next switch.
                        isBuffering = isBuffering || !playerInitialized,
                        autoplayNext = autoplayNext,
                        onToggleAutoplay = { enabled ->
                            controlsScope.launch {
                                context.settingsDataStore.edit { it[KEY_AUTOPLAY_NEXT] = enabled }
                            }
                        },
                        durationState = durationState,
                        seekThumbnail = { posMs -> viewModel.getSeekThumbnail(videoId, posMs) },
                        enabledControls = playerControlLayout.toSet(),
                        // v1.1.6 (issue #12): scrub keeps the controls alive (no auto-hide)
                        onScrubbingChange = { isScrubbing = it },
                        // v1.1.13: sheets opened from the control bar pin the controls open
                        onPinControls = { controlsPinned = it }
                    )
            }
        }

        // v1.1.13 (Chromecast): the casting pill — visible while a Cast session carries
        // the video; mirrors VLC's cast chip. Tap = disconnect and resume local playback.
        val casting by player.isCasting.collectAsState()
        var castHandled by remember { mutableStateOf(false) }
        // Resolved at composition time (t() is composable — the LaunchedEffect body
        // below is a plain coroutine and cannot call it).
        val castNeedsDownloadMsg = t("cast_download_first")
        // When the user picks a receiver in the route dialog, the session becomes
        // available HERE — hand the current video to the receiver (relay for local
        // files, direct URL for http sources).
        LaunchedEffect(casting) {
            if (casting && !castHandled) {
                castHandled = true
                val ok = runCatching { player.startCastPlayback(playUrl, title) }.getOrDefault(false)
                if (!ok) {
                    android.widget.Toast.makeText(
                        context, castNeedsDownloadMsg, android.widget.Toast.LENGTH_LONG
                    ).show()
                    player.stopCasting()
                }
            } else if (!casting && castHandled) {
                castHandled = false
            }
        }
        if (casting) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 4.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .clickable {
                        com.trixsearch.hasikit.util.Haptics.tap()
                        player.stopCasting()
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Cast,
                    contentDescription = "Casting",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(t("cast_connected"), color = Color.White, fontSize = 11.sp, maxLines = 1)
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

        // v1.1.18 Watch Party (issue #16, "संगम दृश्य"): the floating room chip —
        // code + participant count; tap reopens the sheet (roster, crown, leave).
        when (val wp = watchPartyPhase) {
            is com.trixsearch.hasikit.party.WatchPartyController.Phase.Active -> {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(top = 4.dp, end = 8.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .clickable { showWatchPartySheet = true }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        androidx.compose.material.icons.Icons.Default.Group,
                        contentDescription = t("watch_party_title"),
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${wp.code} · ${wp.members.size}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                    )
                }
            }
            else -> Unit
        }

        // The Watch Party sheet itself.
        if (showWatchPartySheet) {
            WatchPartySheet(
                player = player,
                videoId = videoId,
                videoTitle = title,
                myName = com.trixsearch.hasikit.party.WatchPartyController.myDisplayName,
                onDismiss = { showWatchPartySheet = false }
            )
        }
    }
}

/**
 * P1 Queue/Up Next logic, extracted so it is testable and callable from the
 * progress tick.
 *
 * v1.1.17 CRITICAL FIX (VLC parity — "a 2h36 video completes at 2h28 and the
 * last part never plays"): the old code auto-advanced to the next queue video
 * at WATCHED_FRACTION_AUTO_ADVANCE = 95 %, which literally cut the final ~5 %
 * of every movie (2h28 of 2h36 = 94.9 % — exactly the reported symptom) and,
 * because the jump also saved progress as fully watched, restarting the video
 * landed straight back at the early "end". VLC NEVER leaves a video before its
 * real STATE_ENDED — the queue now advances ONLY on the genuine end (handled by
 * the isEnded effect above). This tick keeps ONE job: quietly pre-buffering the
 * next queue item at ~90 % (a 1 MB TDLib window) so the next episode starts
 * instantly — it does not touch playback of the current one.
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
    if (fraction >= PREBUFFER_FRACTION) {
        Log.d(TAG, "[QUEUE] pre-buffering next video fileId=${next.telegramFileId}")
        viewModel.prebuffer(next.telegramFileId)
    }
}

/**
 * v1.1.6 (issue #12): process-wide count of live player entries. While ≥1 player is
 * on the back stack the orientation stays SENSOR_LANDSCAPE — the auto-advance
 * navigation (player → player) no longer flashes through portrait ("After completing
 * a video, screen turns to Portrait so handle it perfectly").
 */
object PlayerOrientationGuard {
    @Volatile var activePlayers: Int = 0
}
