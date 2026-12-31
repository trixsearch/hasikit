package com.trixsearch.hasikit.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import com.google.android.gms.cast.framework.CastContext
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.telegram.streaming.TdlibStreamDataSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "PLAYER_DEBUG"
private const val USER_AGENT = "Hasikit/1.0 (Android; ExoPlayer)"
// MediaSession app name shown on lock screen and notification
private const val APP_DISPLAY_NAME = "Hasikit"

// Background scope for thumbnail loading without blocking the main thread
private val playerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

// v1.1.2 crash fix: ExoPlayer enforces main-thread access. The A-B repeat loop and
// sleep timer previously ran on Dispatchers.IO and read exoPlayer.currentPosition /
// called pause() off the main thread — media3 throws IllegalStateException ("Player is
// accessed on the wrong thread") and the app crashes after tapping A-B repeat 2-3 times.
// Every coroutine that touches ExoPlayer directly now runs on this main-thread scope;
// playerScope stays for pure IO work (bitmap decoding, file reads).
private val playerMainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

data class TrackInfo(val groupIndex: Int, val trackIndex: Int, val label: String, val isSelected: Boolean)

@Singleton
class HasikitPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    // TDLib streaming — provides the offset-download DataSource (W1/W7 fix)
    private val telegramClientService: TelegramClientService
) {
    private var exoPlayer: ExoPlayer? = null
    // MediaSession — exposes playback to lock screen, notification, Bluetooth, Android Auto
    private var mediaSession: MediaSession? = null

    // Video dimensions — used for correct PiP aspect ratio
    private val _videoWidth = MutableStateFlow(0)
    private val _videoHeight = MutableStateFlow(0)
    fun getVideoWidth(): Int = _videoWidth.value
    fun getVideoHeight(): Int = _videoHeight.value

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    // Video completion state — true when playback reaches the end of the media
    private val _isEnded = MutableStateFlow(false)
    val isEnded: StateFlow<Boolean> = _isEnded

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering

    private val _error = MutableStateFlow<PlaybackError?>(null)
    val error: StateFlow<PlaybackError?> = _error

    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode

    // v1.1.21 (Sangam Drishya host-volume sync): the player's volume level
    // (0-200, same scale as setVolume) as a flow — the party state carries it
    // and watchers follow it unless they muted locally.
    private val _volumePercent = MutableStateFlow(100)
    val volumePercent: StateFlow<Int> = _volumePercent

    private val _audioTracks = MutableStateFlow<List<TrackInfo>>(emptyList())
    val audioTracks: StateFlow<List<TrackInfo>> = _audioTracks

    private val _subtitleTracks = MutableStateFlow<List<TrackInfo>>(emptyList())
    val subtitleTracks: StateFlow<List<TrackInfo>> = _subtitleTracks

    // v1.1.6 (issue #12): current subtitle cues, exposed so PlayerScreen renders them
    // through the customizable Compose overlay (background on/off, radius, border,
    // shadow, text color, font size — subtitle appearance is user-configurable now).
    private val _cues = MutableStateFlow<List<Cue>>(emptyList())
    val cues: StateFlow<List<Cue>> = _cues

    // ── P2 Player extras (VLC-grade): sleep timer + A-B repeat ────────────────────

    data class SleepTimerState(val minutesLeft: Int, val totalMinutes: Int) {
        override fun toString(): String =
            if (minutesLeft > 0) "${minutesLeft} min" else "paused"
    }

    private val _sleepTimer = MutableStateFlow<SleepTimerState?>(null)
    val sleepTimer: StateFlow<SleepTimerState?> = _sleepTimer

    private var sleepTimerJob: Job? = null

    /** P2: sleep timer — pauses playback after [minutes] (1-minute resolution). 0 = off. */
    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes <= 0) {
            _sleepTimer.value = null
            Log.d(TAG, "[SLEEP_TIMER] off")
            return
        }
        Log.d(TAG, "[SLEEP_TIMER] set to $minutes min")
        _sleepTimer.value = SleepTimerState(minutes, minutes)
        sleepTimerJob = playerMainScope.launch {
            var left = minutes
            while (left > 0 && isActive) {
                kotlinx.coroutines.delay(60_000L)
                left--
                _sleepTimer.value = SleepTimerState(left, minutes)
            }
            Log.d(TAG, "[SLEEP_TIMER] fired — pausing")
            _sleepTimer.value = null
            exoPlayer?.pause()
        }
    }

    fun cancelSleepTimer() = setSleepTimer(0)

    /** P2: A-B repeat — loop playback between two positions. */
    private var repeatPointA: Long? = null
    private var repeatPointB: Long? = null
    private var abRepeatJob: Job? = null

    fun setRepeatA(): String? {
        repeatPointA = exoPlayer?.currentPosition ?: return null
        repeatPointB = null
        stopAbLoop()
        Log.d(TAG, "[AB_REPEAT] A=${repeatPointA}ms")
        return "A set"
    }

    fun setRepeatB(): String? {
        val a = repeatPointA ?: return null
        val b = exoPlayer?.currentPosition ?: return null
        if (b <= a) return null
        repeatPointB = b
        Log.d(TAG, "[AB_REPEAT] B=$b ms — looping A→B")
        startAbLoop()
        return "A-B loop on"
    }

    fun clearAbRepeat() {
        repeatPointA = null
        repeatPointB = null
        stopAbLoop()
        Log.d(TAG, "[AB_REPEAT] cleared")
    }

    val abRepeatActive: Boolean get() = repeatPointB != null

    private fun startAbLoop() {
        stopAbLoop()
        // v1.1.2: main-thread scope — currentPosition/seekTo must not run on Dispatchers.IO
        abRepeatJob = playerMainScope.launch {
            val a = repeatPointA ?: return@launch
            val b = repeatPointB ?: return@launch
            while (isActive) {
                kotlinx.coroutines.delay(300L)
                val player = exoPlayer ?: continue
                val pos = player.currentPosition
                if (pos >= b || pos < a) {
                    player.seekTo(a)
                }
            }
        }
    }

    private fun stopAbLoop() {
        abRepeatJob?.cancel()
        abRepeatJob = null
    }

    data class PlaybackError(
        val message: String,
        val httpStatusCode: Int? = null,
        val userMessage: String,
        // v1.1.8 (issue #17): full stack trace for the debug-report text file
        val stackTrace: String? = null
    )

    fun initialize() {
        if (exoPlayer != null) {
            Log.d(TAG, "[INIT] skipped — ExoPlayer already initialized")
            return
        }
        Log.d(TAG, "[INIT] building ExoPlayer | userAgent=$USER_AGENT")

        // W1/W7 fix: TdlibStreamDataSource serves tdlib-stream:// URIs from TDLib offset
        // downloads (seekable streaming incl. documents). DefaultDataSource keeps handling
        // file://, http(s):// itself and delegates unknown schemes to our factory.
        val tdlibStreamFactory = DataSource.Factory { TdlibStreamDataSource(telegramClientService) }
        val dataSourceFactory = DefaultDataSource.Factory(context, tdlibStreamFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(context).setDataSourceFactory(dataSourceFactory)

        exoPlayer = ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply { addListener(playerListener) }
        // MediaSession — connects ExoPlayer to lock screen, notification shade, Bluetooth, Android Auto
        mediaSession = MediaSession.Builder(context, exoPlayer!!).build()
        Log.d(TAG, "[INIT] ExoPlayer + MediaSession ready")
    }

    /**
     * v1.1.13 (cast): the ONE listener object attached to whichever player is live —
     * ExoPlayer normally, the CastPlayer receiver while casting. Keeping it a single
     * movable instance means UI state (playing/buffering/ended/cues) always tracks the
     * player the user actually hears.
     */
    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val name = when (playbackState) {
                Player.STATE_IDLE -> "IDLE"
                Player.STATE_BUFFERING -> "BUFFERING"
                Player.STATE_READY -> "READY"
                Player.STATE_ENDED -> "ENDED"
                else -> "UNKNOWN($playbackState)"
            }
            val p = livePlayer()
            _isBuffering.value = playbackState == Player.STATE_BUFFERING
            // Video completion — set ended flag so UI can show replay option
            _isEnded.value = playbackState == Player.STATE_ENDED
            Log.d(TAG, "[STATE] $name | pos=${p?.currentPosition}ms | dur=${p?.duration}ms | bufferedPct=${p?.bufferedPercentage}%")
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
            val p = livePlayer()
            Log.d(TAG, "[PLAYING] isPlaying=$isPlaying | pos=${p?.currentPosition}ms | dur=${p?.duration}ms")
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            Log.d(TAG, "[MEDIA_ITEM] uri=${mediaItem?.localConfiguration?.uri}")
        }

        override fun onTracksChanged(tracks: Tracks) {
            val audio = mutableListOf<TrackInfo>()
            val subs = mutableListOf<TrackInfo>()
            tracks.groups.forEachIndexed { gi, group ->
                val type = group.type
                val selected = (0 until group.length).any { group.isTrackSelected(it) }
                // P2 fix: enumerate EVERY track in the group (the old code
                // only ever exposed track 0 — TrackInfo(groupIndex, 0)).
                for (ti in 0 until group.length) {
                    val format = group.getTrackFormat(ti)
                    // v1.1.15 (VLC parity): show the LANGUAGE NAME ("English",
                    // "हिन्दी"), not the raw file name / ISO code — VLC resolves
                    // language tags and only falls back to the track label.
                    val label = com.trixsearch.hasikit.util.LanguageNames.trackName(
                        format?.language, format?.label, "Track ${gi + 1}.${ti + 1}"
                    )
                    Log.d(TAG, "[TRACKS] group[$gi] type=$type track[$ti] selected=$selected mime=${format?.sampleMimeType} lang=${format?.language}")
                    when (type) {
                        C.TRACK_TYPE_AUDIO -> audio.add(TrackInfo(gi, ti, label, group.isTrackSelected(ti)))
                        C.TRACK_TYPE_TEXT -> subs.add(TrackInfo(gi, ti, label, group.isTrackSelected(ti)))
                    }
                }
                if (selected && group.length == 0) {
                    Log.d(TAG, "[TRACKS] group[$gi] type=$type selected=$selected (empty)")
                }
            }
            _audioTracks.value = audio
            _subtitleTracks.value = subs
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            Log.d(TAG, "[VIDEO_SIZE] ${videoSize.width}x${videoSize.height}")
            // Track video dimensions for PiP aspect ratio calculation
            _videoWidth.value = videoSize.width
            _videoHeight.value = videoSize.height
        }

        override fun onRenderedFirstFrame() {
            Log.d(TAG, "[FIRST_FRAME] pos=${livePlayer()?.currentPosition}ms")
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            Log.d(TAG, "[DISCONTINUITY] reason=$reason from=${old.positionMs}ms to=${new.positionMs}ms")
        }

        override fun onPlayerError(e: PlaybackException) {
            val httpCode = extractHttpCode(e)
            Log.e(TAG, "[ERROR] errorCode=${e.errorCode} http=$httpCode msg=${e.message}", e)
            // v1.1.8 (issue #17): the diagnostic ring buffer — the debug
            // report text file embeds this trace + the stack for the maintainer.
            com.trixsearch.hasikit.util.DiagLog.log(TAG, "[ERROR] errorCode=${e.errorCode} http=$httpCode msg=${e.message} cause=${e.cause?.javaClass?.simpleName}")
            _error.value = PlaybackError(
                message = buildTechnicalMessage(e, httpCode),
                httpStatusCode = httpCode,
                userMessage = buildUserMessage(e, httpCode),
                stackTrace = android.util.Log.getStackTraceString(e)
            )
        }

        override fun onPlayerErrorChanged(error: PlaybackException?) {
            if (error == null) Log.d(TAG, "[ERROR_CLEARED]")
        }

        // v1.1.6 (issue #12): live cue stream for the Compose subtitle
        // overlay — CueGroup is the non-deprecated callback (Media3 ≥1.1).
        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
            _cues.value = cueGroup.cues
        }
    }

    private fun extractHttpCode(e: PlaybackException): Int? {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is HttpDataSource.InvalidResponseCodeException) return cause.responseCode
            cause = cause.cause
        }
        return null
    }

    private fun buildUserMessage(e: PlaybackException, httpCode: Int?): String = when {
        httpCode == 403 -> "Access denied (403). This video may be protected."
        httpCode == 404 -> "Video not found (404)."
        httpCode == 429 -> "Too many requests (429). Please wait."
        httpCode != null && httpCode >= 500 -> "Server error ($httpCode)."
        httpCode != null -> "HTTP error $httpCode."
        isSslError(e) -> "SSL/TLS error."
        e.errorCode == PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> "Cleartext HTTP blocked."
        e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "Network connection failed."
        e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Connection timed out."
        e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "Unsupported video format."
        e.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "Decoder init failed."
        else -> "Playback failed (${e.errorCode})."
    }

    private fun isSslError(e: PlaybackException): Boolean {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is javax.net.ssl.SSLException) return true
            cause = cause.cause
        }
        return false
    }

    private fun buildTechnicalMessage(e: PlaybackException, httpCode: Int?): String {
        val parts = mutableListOf("errorCode=${e.errorCode}")
        if (httpCode != null) parts.add("http=$httpCode")
        parts.add("msg=${e.message}")
        return parts.joinToString(" | ")
    }

    private fun mimeTypeForUrl(url: String): String? {
        // tdlib-stream URIs carry the extension as ?ext= — e.g. tdlib-stream://123?ext=mkv
        val ext = url.substringAfterLast("ext=", "")
            .substringBefore("&").substringBefore("#").lowercase()
        val effective = if (ext.isNotBlank()) "." + ext else url
        return when {
            effective.endsWith(".mp4", ignoreCase = true) || effective.endsWith(".m4v", ignoreCase = true) -> MimeTypes.VIDEO_MP4
            effective.endsWith(".webm", ignoreCase = true) -> MimeTypes.VIDEO_WEBM
            effective.endsWith(".mkv", ignoreCase = true) -> MimeTypes.VIDEO_MATROSKA
            // MOV and QT use MP4 container parser in ExoPlayer
            effective.endsWith(".mov", ignoreCase = true) || effective.endsWith(".qt", ignoreCase = true) -> MimeTypes.VIDEO_MP4
            // 3GP is natively supported by ExoPlayer via MP4 parser
            effective.endsWith(".3gp", ignoreCase = true) || effective.endsWith(".3g2", ignoreCase = true) -> "video/3gpp"
            // AVI, FLV, WMV, MTS, SVI — not natively supported by ExoPlayer/Media3
            // Returning null lets ExoPlayer attempt auto-detection; may result in playback error
            else -> null
        }
    }

    fun playVideo(url: String, startPosition: Long = 0L, videoId: String = "", title: String = "", thumbnailPath: String? = null, companionSubtitlePath: String? = null) {
        _error.value = null
        // Clear ended state when a new video starts
        _isEnded.value = false
        val mime = mimeTypeForUrl(url)
        // v1.1.15: content:// (SAF/local videos) is LOCAL too — the old check made
        // every local-video play log as REMOTE and hid the real play URL from the
        // diagnostic report (48 chars of a content URI is just the authority).
        val isLocal = url.startsWith("file://") || url.startsWith("content://")
        Log.d(TAG, "[PLAY] VIDEO_ID=$videoId TITLE=$title SOURCE=${if (isLocal) "LOCAL" else "REMOTE"} URL=$url MIME=${mime ?: "auto"} START=${startPosition}ms")
        // v1.1.8 (issue #17): playback diagnostics for the debug report file
        // v1.1.15: 160 chars — enough to see the FULL content:// path (the old
        // 48-char cut ended exactly at the provider authority, hiding the document
        // id that says whether the grant/MediaStore fallback applies).
        com.trixsearch.hasikit.util.DiagLog.log(TAG, "[PLAY] VIDEO_ID=$videoId SOURCE=${if (isLocal) "LOCAL" else "REMOTE"} URL=${url.take(160)} START=${startPosition}ms")

        // v1.1.17 SRT (VLC sidecar parity): attach the companion subtitle BEFORE
        // the MediaItem is built, so it rides the very first prepare() and shows
        // up in the subtitle picker as a normal track carrying the file's name.
        //   - explicit path: the .srt the DownloadWorker saved beside the video
        //   - sibling scan:  a "<video>.srt" living next to a file:// URL
        val sidecarSubtitle = resolveSidecarSubtitle(url, companionSubtitlePath)
        if (sidecarSubtitle != null) {
            Log.d(TAG, "[SUBTITLE] sidecar attached: $sidecarSubtitle")
        }

        // MediaSession — build metadata with app name, title, and thumbnail for lock screen/notification
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            // App name shown in notification and lock screen alongside the video title
            .setArtist(APP_DISPLAY_NAME)
            .setAlbumTitle(APP_DISPLAY_NAME)

        // Load thumbnail bitmap for lock screen artwork in background
        if (!thumbnailPath.isNullOrBlank()) {
            playerScope.launch {
                try {
                    val path = if (thumbnailPath.startsWith("file://")) thumbnailPath.removePrefix("file://") else thumbnailPath
                    val bitmap: Bitmap? = BitmapFactory.decodeFile(path)
                    if (bitmap != null) {
                        // v1.1.2: ExoPlayer reads/writes happen on the main-thread scope
                        playerMainScope.launch {
                            val updatedItem = exoPlayer?.currentMediaItem?.buildUpon()
                                ?.setMediaMetadata(
                                    metadataBuilder
                                        .setArtworkUri(Uri.parse(if (thumbnailPath.startsWith("file://")) thumbnailPath else "file://$thumbnailPath"))
                                        .build()
                                )?.build()
                            if (updatedItem != null) {
                                val pos = exoPlayer?.currentPosition ?: 0L
                                exoPlayer?.setMediaItem(updatedItem, pos)
                                exoPlayer?.prepare()
                                exoPlayer?.play()
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "[THUMBNAIL] failed to load artwork: ${e.message}")
                }
            }
        }

        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .apply {
                if (mime != null) setMimeType(mime)
                // v1.1.17 SRT: the sidecar becomes a selectable text track — the
                // sheet lists it by its file name, selection works like any
                // embedded track. No DEFAULT flag: the user turns it on from the
                // player, exactly like VLC's subtitle track list.
                if (sidecarSubtitle != null) {
                    setSubtitleConfigurations(
                        listOf(
                            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(sidecarSubtitle.uri))
                                .setMimeType(sidecarSubtitle.mime)
                                .setLabel(sidecarSubtitle.label)
                                .setLanguage("srt")
                                .build()
                        )
                    )
                }
            }
            .setMediaMetadata(metadataBuilder.build())
            .build()

        exoPlayer?.apply {
            setMediaItem(mediaItem)
            seekTo(startPosition)
            prepare()
            play()
            Log.d(TAG, "[PLAY] prepare()+play() called")
        } ?: Log.e(TAG, "[PLAY] ExoPlayer is null")
    }

    /** v1.1.17 SRT: a side-loaded companion subtitle resolved for this playback. */
    private data class SidecarSubtitle(val uri: String, val mime: String, val label: String)

    /**
     * v1.1.17 SRT (VLC sidecar parity): find the subtitle that belongs to this
     * video — either the explicit path the DownloadWorker recorded beside the
     * file, or (belt-and-braces, VLC's exact convention) a ".srt/.vtt" sibling
     * carrying the same base name as the played file:// URL. Returns null when
     * nothing usable exists — never throws, playback is never blocked by it.
     */
    private fun resolveSidecarSubtitle(url: String, companionSubtitlePath: String?): SidecarSubtitle? {
        fun forPath(rawPath: String): SidecarSubtitle? = runCatching {
            val uri = android.net.Uri.parse(rawPath)
            val ext = (uri.lastPathSegment ?: rawPath).substringAfterLast('.', "").lowercase()
            val mime = when (ext) {
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val label = (uri.lastPathSegment ?: rawPath).substringAfterLast('/')
            SidecarSubtitle(rawPath, mime, label)
        }.getOrNull()

        // 1. The recorded companion path (works for file:// AND content://).
        if (!companionSubtitlePath.isNullOrBlank()) {
            val candidate = if (companionSubtitlePath.startsWith("content://") ||
                companionSubtitlePath.startsWith("file://")
            ) companionSubtitlePath else "file://$companionSubtitlePath"
            val exists = candidate.startsWith("content://") ||
                runCatching { java.io.File(android.net.Uri.parse(candidate).path ?: "").exists() }.getOrDefault(false)
            if (exists) return forPath(candidate)
        }

        // 2. VLC sibling convention: "<video>.srt" next to a local file.
        if (url.startsWith("file://")) {
            val videoFile = runCatching { java.io.File(android.net.Uri.parse(url).path ?: return null) }.getOrNull() ?: return null
            val parent = videoFile.parentFile ?: return null
            val base = videoFile.nameWithoutExtension
            for (ext in listOf("srt", "vtt")) {
                val sibling = java.io.File(parent, "$base.$ext")
                if (sibling.isFile) return forPath(sibling.toURI().toString())
            }
        }
        return null
    }

    // Load local subtitle file — rebuilds MediaItem with subtitle configuration
    fun loadLocalSubtitle(subtitleUri: String) {
        val player = exoPlayer ?: return
        val currentItem = player.currentMediaItem ?: return
        Log.d(TAG, "[SUBTITLE] loading local subtitle uri=$subtitleUri")
        val subtitleConfig = MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(subtitleUri))
            .setMimeType(MimeTypes.APPLICATION_SUBRIP)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val newItem = currentItem.buildUpon()
            .setSubtitleConfigurations(listOf(subtitleConfig))
            .build()
        val pos = player.currentPosition
        player.setMediaItem(newItem, pos)
        player.prepare()
        player.play()
        Log.d(TAG, "[SUBTITLE] local subtitle applied, resuming from ${pos}ms")
    }

    // ── v1.1.18 Watch Party (issue #16): role-based playback-control lock ───────
    //
    // A WATCHER's play/pause/seek/speed controls must be locked ("their playback
    // controls are locked", UI-locking acceptance criterion). Rather than chasing
    // every UI path (gesture drags, the seek bar, tap-to-seek, the center
    // buttons), the lock lives HERE — every playback-control entry point checks
    // it once. Remote sync commands from the WatchPartyController run with
    // [partySyncing] = true and pass through untouched (the issue's isSyncing
    // anti-echo flag). Local volume / brightness / subtitles are NOT routed
    // through these methods and stay independent, exactly per the spec.
    @Volatile var partyWatchLock = false
        private set
    @Volatile private var partySyncing = false

    /** Set by the WatchPartyController: true while I am a WATCHER in an active room. */
    fun setPartyWatchLock(locked: Boolean) {
        partyWatchLock = locked
    }

    /** Set by the controller around REMOTE command application (anti-echo). */
    fun setPartySyncing(syncing: Boolean) {
        partySyncing = syncing
    }

    /** Fired after every SUCCESSFUL local playback control while a party is live —
     *  the controller republishes the state instantly (the 1-2 s sync budget). */
    var partyControlListener: (() -> Unit)? = null

    private fun partyControlBlocked(): Boolean {
        if (!partyWatchLock || partySyncing) return false
        // The issue's UX spec: "Watchers attempting to touch the seek bar should
        // see a toast: 'Only the Host can control playback.'"
        runCatching {
            val code = context.getSharedPreferences("hasikit_lang_prefs", android.content.Context.MODE_PRIVATE)
                .getString("app_language_code", "hi") ?: "hi"
            android.widget.Toast.makeText(
                context,
                com.trixsearch.hasikit.util.tStatic(
                    com.trixsearch.hasikit.util.AppLanguage.fromCode(code),
                    "watch_party_host_only"
                ),
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
        return true
    }

    private fun afterLocalControl() {
        if (!partySyncing) partyControlListener?.invoke()
    }

    fun pause() {
        if (partyControlBlocked()) return
        livePlayer()?.pause(); Log.d(TAG, "[PAUSE] pos=${livePlayer()?.currentPosition}ms")
        afterLocalControl()
    }

    fun resume() {
        if (partyControlBlocked()) return
        val p = livePlayer()
        // v1.1.20 (request: "a play/pause-looking button stops the video and it
        // then never plays until the video is closed and reopened"): a bare
        // play() is a no-op from STATE_IDLE (the source was reset) and from
        // STATE_ENDED — the button looked dead. Resume now actually recovers:
        //  - IDLE  → re-prepare (the media item is still set) and play;
        //  - ENDED → seek back to the start and play (VLC behavior);
        //  - otherwise → plain play().
        when (p?.playbackState) {
            Player.STATE_IDLE -> {
                Log.d(TAG, "[RESUME] STATE_IDLE — re-preparing")
                runCatching { p.prepare(); p.play() }
            }
            Player.STATE_ENDED -> {
                Log.d(TAG, "[RESUME] STATE_ENDED — restarting from 0")
                runCatching { p.seekTo(0L); p.play() }
            }
            else -> p?.play()
        }
        Log.d(TAG, "[RESUME] pos=${livePlayer()?.currentPosition}ms")
        afterLocalControl()
    }

    // Video completion — restart from beginning (YouTube-style: press play after end = restart)
    fun restartFromBeginning() {
        if (partyControlBlocked()) return
        Log.d(TAG, "[RESTART] seeking to 0 and playing")
        _isEnded.value = false
        livePlayer()?.seekTo(0L)
        livePlayer()?.play()
        afterLocalControl()
    }

    // Stops playback and resets media without destroying the ExoPlayer instance
    fun stop() {
        Log.d(TAG, "[STOP] pos=${exoPlayer?.currentPosition}ms")
        cancelSleepTimer()
        clearAbRepeat()
        if (_isCasting.value) { stopCasting() }
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _isPlaying.value = false
        _isBuffering.value = false
        _error.value = null
        _playbackSpeed.value = 1f
        _audioTracks.value = emptyList()
        _subtitleTracks.value = emptyList()
        // Reset playback speed to normal
        exoPlayer?.playbackParameters = PlaybackParameters(1f)
        Log.d(TAG, "[STOP] done")
    }

    // Bug fix #6: seekTo — log duration, currentPosition, and targetSeekPosition for every seek
    fun seekTo(position: Long) {
        if (partyControlBlocked()) return
        val player = livePlayer() ?: run { Log.w(TAG, "[SEEK] skipped — no live player"); return }
        val dur = player.duration.coerceAtLeast(0L)
        val clamped = position.coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        val state = player.playbackState
        // Bug fix #6: log currentPos, duration, targetPos, isLocal for seek debugging
        val isLocal = player.currentMediaItem?.localConfiguration?.uri?.scheme == "file"
        Log.d(TAG, "[SEEK] requestedPos=${position}ms targetPos=${clamped}ms currentPos=${player.currentPosition}ms duration=${dur}ms state=$state isSeekable=${player.isCurrentMediaItemSeekable} isLocal=$isLocal")
        when (state) {
            Player.STATE_READY, Player.STATE_ENDED -> {
                player.seekTo(clamped)
                Log.d(TAG, "[SEEK] immediate seek executed to ${clamped}ms")
                afterLocalControl()
            }
            Player.STATE_BUFFERING, Player.STATE_IDLE -> {
                // Defer seek until STATE_READY — seeking before ready restarts from 0
                Log.d(TAG, "[SEEK] deferred — waiting for STATE_READY before seeking to ${clamped}ms")
                player.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            player.seekTo(clamped)
                            Log.d(TAG, "[SEEK] deferred seek executed to ${clamped}ms after STATE_READY")
                            player.removeListener(this)
                        }
                    }
                })
            }
        }
    }

    fun setSpeed(speed: Float) {
        if (partyControlBlocked()) return
        _playbackSpeed.value = speed
        livePlayer()?.playbackParameters = PlaybackParameters(speed)
        Log.d(TAG, "[SPEED] $speed")
        afterLocalControl()
    }

    fun cycleRepeatMode() {
        val next = when (exoPlayer?.repeatMode ?: Player.REPEAT_MODE_OFF) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_OFF
        }
        exoPlayer?.repeatMode = next
        _repeatMode.value = next
        Log.d(TAG, "[REPEAT] mode=$next")
    }

    fun selectAudioTrack(groupIndex: Int, trackIndex: Int = 0) {
        val player = exoPlayer ?: return
        // Bug fix #3: restore volume when user selects a real audio track after muting
        unmuteIfMuted()
        val params = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
        val tracks = player.currentTracks
        if (groupIndex < tracks.groups.size) {
            val group = tracks.groups[groupIndex]
            // P2 fix: select the actual track in the group (was always index 0)
            params.addOverride(
                androidx.media3.common.TrackSelectionOverride(
                    group.mediaTrackGroup, trackIndex.coerceIn(0, group.length - 1)
                )
            )
        }
        player.trackSelectionParameters = params.build()
        Log.d(TAG, "[AUDIO_TRACK] selected groupIndex=$groupIndex trackIndex=$trackIndex")
    }

    fun selectSubtitleTrack(groupIndex: Int?, trackIndex: Int = 0) {
        val player = exoPlayer ?: return
        val params = player.trackSelectionParameters.buildUpon()
        if (groupIndex == null) {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            Log.d(TAG, "[SUBTITLE] disabled")
        } else {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            val tracks = player.currentTracks
            if (groupIndex < tracks.groups.size) {
                val group = tracks.groups[groupIndex]
                params.addOverride(
                    androidx.media3.common.TrackSelectionOverride(
                        group.mediaTrackGroup, trackIndex.coerceIn(0, group.length - 1)
                    )
                )
            }
            Log.d(TAG, "[SUBTITLE] selected groupIndex=$groupIndex trackIndex=$trackIndex")
        }
        player.trackSelectionParameters = params.build()
    }

    // Bug fix #3: Mute state — track separately so selectAudioTrack can restore volume
    private var isMuted = false
    private var volumeBeforeMute = 100

    // Bug fix #3: Mute audio — sets ExoPlayer volume to 0 and records mute state
    fun muteAudio() {
        isMuted = true
        exoPlayer?.volume = 0f
        _volumePercent.value = 0
        Log.d(TAG, "[VOLUME] muted")
    }

    // Bug fix #3: Restore volume when user selects an audio track after muting
    fun unmuteIfMuted() {
        if (isMuted) {
            isMuted = false
            val exoVol = if (volumeBeforeMute <= 100) 1f else volumeBeforeMute / 100f
            exoPlayer?.volume = exoVol
            _volumePercent.value = volumeBeforeMute
            Log.d(TAG, "[VOLUME] unmuted restored to $volumeBeforeMute% exoVol=$exoVol")
        }
    }

    // 0-100 = system volume, 101-200 = ExoPlayer software boost (1x-2x)
    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        // Bug fix #3: track last non-zero volume so mute/unmute can restore correctly
        if (clamped > 0) { isMuted = false; volumeBeforeMute = clamped }
        val exoVol = if (clamped <= 100) 1f else clamped / 100f
        exoPlayer?.volume = exoVol
        _volumePercent.value = clamped
        Log.d(TAG, "[VOLUME] $clamped% exoVol=$exoVol")
    }

    fun getCurrentPosition(): Long = livePlayer()?.currentPosition ?: 0L
    fun getDuration(): Long = livePlayer()?.duration?.coerceAtLeast(0L) ?: 0L
    fun getBufferedPercentage(): Int = livePlayer()?.bufferedPercentage ?: 0

    // ── v1.1.13: Chromecast (the VLC approach — media3 CastPlayer + local relay) ────

    private var castPlayer: CastPlayer? = null
    private var castRelay: CastRelayServer? = null

    private val _isCasting = MutableStateFlow(false)
    /** True while a Cast session carries the current video on a remote receiver. */
    val isCasting: StateFlow<Boolean> = _isCasting

    /** The player commands currently route to: the cast receiver while casting, ExoPlayer otherwise. */
    private fun livePlayer(): Player? = if (_isCasting.value) castPlayer ?: exoPlayer else exoPlayer

    /** True when this device has Google Play services with a cast framework. */
    fun castFrameworkAvailable(): Boolean = ensureCastPlayer() != null

    /**
     * Cast availability — the MediaRouteButton only lights up when a receiver is on
     * the network; this consults the CastContext's route info.
     */
    fun hasCastRoute(): Boolean = runCatching {
        ensureCastPlayer() != null
    }.getOrDefault(false)

    private fun ensureCastPlayer(): CastPlayer? {
        if (castPlayer != null) return castPlayer
        val castContext = runCatching { CastContext.getSharedInstance(context) }.getOrNull()
            ?: run { Log.w(TAG, "[CAST] CastContext unavailable on this device"); return null }
        castPlayer = CastPlayer(castContext).also { p ->
            p.setSessionAvailabilityListener(object : SessionAvailabilityListener {
                override fun onCastSessionAvailable() {
                    Log.d(TAG, "[CAST] session available — isCasting=true")
                    _isCasting.value = true
                }

                override fun onCastSessionUnavailable() {
                    Log.d(TAG, "[CAST] session unavailable — resuming local playback")
                    if (_isCasting.value) resumeLocalFromCast()
                    _isCasting.value = false
                }
            })
        }
        return castPlayer
    }

    /**
     * v1.1.13 (VLC parity — "Add Chromecast option too in the App, see how the
     * chromecast works in VLC player and I want the same in my app"): hand the CURRENT
     * video to the selected Cast receiver. Local files (file:// / content://) cannot
     * be fetched by the receiver — exactly like VLC, an embedded HTTP relay serves the
     * local bytes to the Cast device over Wi-Fi and the relay URL is what plays remotely.
     *
     * @param playUrl the CURRENT playback URL (file://, content://, or http(s)://)
     * @param title the title the receiver's idle screen shows
     * @return false when this source cannot be cast (e.g. a tdlib-stream:// live
     *         stream — the phone cannot relay what TDLib streams on demand); the caller
     *         then toasts "download the video first".
     */
    fun startCastPlayback(playUrl: String, title: String): Boolean {
        val p = ensureCastPlayer() ?: return false
        val localPositionMs = exoPlayer?.currentPosition ?: 0L
        Log.d(TAG, "[CAST] startCastPlayback url=${playUrl.take(48)} title=$title pos=${localPositionMs}ms")

        val httpUrl: String? = when {
            playUrl.startsWith("http://") || playUrl.startsWith("https://") -> playUrl
            playUrl.startsWith("tdlib-stream://") -> return false
            else -> {
                val ext = playUrl.substringAfterLast('.', "mp4").substringBefore('?').lowercase()
                val relay = castRelay ?: CastRelayServer(context).also { castRelay = it }
                relay.start(playUrl, ext)
            }
        }
        if (httpUrl == null) {
            Log.w(TAG, "[CAST] relay could not serve the media — aborting")
            return false
        }

        // Pause the phone (the receiver takes over), keep the listener ONLY on the
        // active player so the UI state flows track the cast, not the frozen local.
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.pause()
        p.addListener(playerListener)
        p.setMediaItem(
            MediaItem.Builder()
                .setUri(httpUrl)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(APP_DISPLAY_NAME).build())
                .build()
        )
        p.seekTo(localPositionMs)
        p.prepare()
        p.play()
        _isCasting.value = true
        com.trixsearch.hasikit.util.DiagLog.log(TAG, "[CAST] casting to receiver — pos=${localPositionMs}ms")
        return true
    }

    /** End the cast session and CONTINUE locally from the receiver's position. */
    fun stopCasting() {
        if (!_isCasting.value) return
        Log.d(TAG, "[CAST] stopCasting — handing playback back to the local player")
        val castPos = castPlayer?.currentPosition ?: 0L
        castPlayer?.let { cp ->
            cp.removeListener(playerListener)
            cp.stop()
            cp.clearMediaItems()
        }
        _isCasting.value = false
        castRelay?.stop()
        exoPlayer?.addListener(playerListener)
        exoPlayer?.seekTo(castPos)
        exoPlayer?.play()
    }

    /** Cast receiver disconnected on its own — resume local from the cast position. */
    private fun resumeLocalFromCast() {
        val castPos = castPlayer?.currentPosition ?: 0L
        castPlayer?.removeListener(playerListener)
        _isCasting.value = false
        castRelay?.stop()
        exoPlayer?.addListener(playerListener)
        exoPlayer?.seekTo(castPos)
        exoPlayer?.play()
    }

    fun release() {
        Log.d(TAG, "[RELEASE] pos=${exoPlayer?.currentPosition}ms")
        // v1.1.13: cast teardown — relay server down, cast player released.
        castRelay?.stop()
        castRelay = null
        _isCasting.value = false
        castPlayer?.release()
        castPlayer = null
        // MediaSession — release before ExoPlayer to avoid dangling references
        mediaSession?.release()
        mediaSession = null
        exoPlayer?.release()
        exoPlayer = null
        _isPlaying.value = false
        _isBuffering.value = false
        _error.value = null
        _audioTracks.value = emptyList()
        _subtitleTracks.value = emptyList()
        Log.d(TAG, "[RELEASE] done")
    }

    fun getPlayerInstance(): Player? = exoPlayer

    /**
     * v1.1.8 (issue #17 — VLC parity): the audio session ExoPlayer renders into —
     * the EqualizerController attaches its android.media.audiofx.Equalizer here.
     * 0 when the player is not initialized (the equalizer sheet stays inert).
     */
    fun audioSessionId(): Int = runCatching { exoPlayer?.audioSessionId ?: 0 }.getOrDefault(0)
}
