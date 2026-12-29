package com.trixsearch.hasikit.party

import android.util.Log
import com.trixsearch.hasikit.player.HasikitPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

/**
 * v1.1.18 — Watch Party (issue #16, "संगम दृश्य / Sangam drishya").
 *
 * Role-based synchronized co-watching, exactly per the issue spec:
 *
 *  - HOST: creates the room (6-char code), owns the Global Playback State —
 *    play / pause / seek / speed — and publishes a STATE heartbeat every 2 s.
 *  - CO-HOST: a watcher the Host promoted; may control playback too.
 *  - WATCHER: playback controls are LOCKED (toast "only the Host can control
 *    playback"); volume / brightness / subtitles stay strictly LOCAL.
 *
 *  - Sync: watchers apply remote commands through an `isSyncing` guard (the
 *    issue's anti-echo requirement) and run drift correction —
 *      expected = P0 + (now - T0) * rate
 *    — snapping back whenever they drift past the tolerance window.
 *  - Late join: the 2 s heartbeat IS the join path — a newcomer waits at most
 *    one beat for the full state (video, position, rate, roster).
 *  - Host switch: if the host's heartbeat dies, the senior co-host (earliest
 *    join in the last roster — computed identically on every client) takes over
 *    and starts publishing. No co-hosts → the room disbands with a banner.
 *  - Same video: the state carries the Hasikit videoId; when the host changes
 *    video, watchers navigate to it ([onNavigateToVideo]).
 *
 * The controller is a process-wide singleton (object) — the Player attaches
 * and detaches as it comes and goes; the MQTT room survives player screens.
 */
object WatchPartyController {

    private const val TAG = "WatchPartyController"

    // Timing (ms) — the issue's "update watchers within 1-2 seconds" budget.
    private const val HEARTBEAT_MS = 2_000L
    private const val DRIFT_TOLERANCE_MS = 1_000L     // issue: correct > 1 s drift
    private const val DRIFT_HARD_SEEK_MS = 3_000L
    private const val DRIFT_COOLDOWN_MS = 4_000L
    private const val HOST_SILENCE_ELECT_MS = 8_000L
    private const val HOST_SILENCE_DISBAND_MS = 14_000L

    enum class Role { HOST, CO_HOST, WATCHER }

    data class Member(
        val uid: String,
        val name: String,
        val joinedAt: Long,
        val isHost: Boolean = false,
        val isCoHost: Boolean = false
    )

    sealed interface Phase {
        data object Idle : Phase
        data object Connecting : Phase
        data class Active(
            val code: String,
            val role: Role,
            val members: List<Member>,
            val videoId: String,
            val videoTitle: String,
            val hostSilent: Boolean,     // "Reconnecting…" banner
            val disbandNotice: String?   // "Host left — party ended"
        ) : Phase
    }

    // ── process-wide state ─────────────────────────────────────────────────────

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _phase = MutableStateFlow<Phase>(Phase.Idle)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    /** Set by the deep link (hasikit://watchparty/<code>) — consumed by the UI. */
    private val _pendingJoinCode = MutableStateFlow<String?>(null)
    val pendingJoinCode: StateFlow<String?> = _pendingJoinCode.asStateFlow()

    /** My display name in the roster — set from the logged-in Telegram user. */
    @Volatile var myDisplayName: String = "Viewer"

    fun offerDeepLinkCode(raw: String) {
        WatchPartyBus.normalizeCode(raw)?.let { _pendingJoinCode.value = it }
    }

    fun consumeDeepLinkCode() {
        _pendingJoinCode.value = null
    }

    // Device identity — stable across party sessions.
    val myUid: String = UUID.randomUUID().toString().take(8)

    private var bus: WatchPartyBus.Room? = null
    private var player: HasikitPlayer? = null
    private var hostLoop: Job? = null
    private var watcherLoop: Job? = null

    // The last state received from the host (watchers) or built locally (host).
    @Volatile private var lastState: JSONObject? = null
    @Volatile private var lastStateAt: Long = 0
    @Volatile private var lastRoster: JSONArray = JSONArray()
    @Volatile private var hostUid: String = ""
    @Volatile private var isSyncing = false           // anti-echo guard (issue §2)
    @Volatile private var lastDriftSeekAt: Long = 0
    @Volatile private var roomCode: String = ""
    @Volatile private var myRole: Role = Role.WATCHER
    @Volatile private var joinedAtMs: Long = 0

    /** The player screen registers navigation so host video switches follow. */
    var onNavigateToVideo: ((videoId: String) -> Unit)? = null

    /** A short toast carrier — the player registers this (no context here). */
    var onNotice: ((message: String) -> Unit)? = null

    // ── lifecycle ──────────────────────────────────────────────────────────────

    /**
     * HOST: create the room for the video currently in [playerState].
     * Returns the code (null when no broker could be reached).
     */
    fun createParty(
        player: HasikitPlayer,
        videoId: String,
        videoTitle: String,
        myName: String = myDisplayName
    ): String? {
        leave()
        val code = WatchPartyBus.newRoomCode()
        // v1.1.20: belt-and-braces — a broker/connect failure must surface as
        // "could not connect", never as a crash (the room build touches Paho,
        // crypto and the network; any surprise is contained here).
        val opened = runCatching { openRoom(code, myName, asHost = true) }.getOrDefault(false)
        if (!opened) return null
        this.player = player
        myRole = Role.HOST
        hostUid = myUid
        roomCode = code
        lastState = buildState(videoId, videoTitle)
        publishState()
        startHostLoop(videoId, videoTitle)
        publishMembers()
        _phase.value = Phase.Active(
            code = code, role = Role.HOST, members = currentMembers(),
            videoId = videoId, videoTitle = videoTitle,
            hostSilent = false, disbandNotice = null
        )
        Log.i(TAG, "party created code=$code host=$myUid")
        return code
    }

    /**
     * JOIN with a code (typed or deep link). Connects and waits for the host's
     * state; [onJoined] fires with the room's videoId so the caller can open
     * the player — the PlayerScreen attaches via [attachPlayer].
     */
    fun joinParty(
        rawCode: String,
        myName: String,
        onJoined: (ok: Boolean, videoId: String, notice: String?) -> Unit
    ) {
        val code = WatchPartyBus.normalizeCode(rawCode)
        if (code == null) {
            onJoined(false, "", "invalid")
            return
        }
        leave()
        if (!openRoom(code, myName, asHost = false)) {
            onJoined(false, "", "connect_failed")
            return
        }
        myRole = Role.WATCHER
        roomCode = code
        _phase.value = Phase.Connecting
        scope.launch {
            // Announce, then wait (up to 6 s) for the host heartbeat.
            publishEvent(JSONObject().put("t", "hello").put("uid", myUid).put("name", myName).put("ts", now()))
            val deadline = now() + 6_000
            while (isActive && now() < deadline && lastState == null) delay(200)
            val state = lastState
            if (state == null) {
                if (isActive && _phase.value is Phase.Connecting) {
                    leave()
                    onJoined(false, "", "timeout")
                }
                return@launch
            }
            val videoId = state.optString("videoId")
            _phase.value = Phase.Active(
                code = code, role = Role.WATCHER, members = currentMembers(),
                videoId = videoId, videoTitle = state.optString("title"),
                hostSilent = false, disbandNotice = null
            )
            onJoined(true, videoId, null)
            startWatcherLoop()
            Log.i(TAG, "joined party $code as watcher")
        }
    }

    /** The player screen attaches itself whenever it opens (host or watcher). */
    fun attachPlayer(p: HasikitPlayer) {
        player = p
        applyWatchLock()
        // Local controls (blocked for watchers at the player level) that DO go
        // through republish instantly — the issue's 1-2 s sync budget.
        p.partyControlListener = {
            if (myRole == Role.HOST || myRole == Role.CO_HOST) {
                lastState = (lastState ?: JSONObject()).let { st ->
                    buildState(st.optString("videoId"), st.optString("title"))
                }
                publishState()
            }
        }
    }

    fun detachPlayer(p: HasikitPlayer) {
        if (player === p) {
            p.partyControlListener = null
            p.setPartyWatchLock(false)
            player = null
        }
    }

    /** v1.1.18: the player-level control lock — WATCHERS can't seek/pause/speed. */
    private fun applyWatchLock() {
        player?.setPartyWatchLock(_phase.value is Phase.Active && myRole == Role.WATCHER)
    }

    fun leave() {
        if (bus != null && roomCode.isNotBlank()) {
            publishEvent(JSONObject().put("t", "bye").put("uid", myUid))
        }
        hostLoop?.cancel(); hostLoop = null
        watcherLoop?.cancel(); watcherLoop = null
        bus?.disconnect(); bus = null
        lastState = null
        lastStateAt = 0
        lastRoster = JSONArray()
        hostUid = ""
        isSyncing = false
        myRole = Role.WATCHER
        roomCode = ""
        player?.setPartyWatchLock(false)
        _phase.value = Phase.Idle
    }

    // ── roles / roster (host-side) ─────────────────────────────────────────────

    private val members = LinkedHashMap<String, Member>()

    private fun currentMembers(): List<Member> = synchronized(members) {
        members.values.map { it.copy(isHost = it.uid == hostUid) }.sortedBy { it.joinedAt }
    }

    /** Rebuilds each member's host/co-host flags from the roster state. */
    private fun applyRoster(roster: JSONArray) {
        synchronized(members) {
            members.clear()
            for (i in 0 until roster.length()) {
                val m = roster.optJSONObject(i) ?: continue
                val uid = m.optString("uid")
                members[uid] = Member(
                    uid = uid,
                    name = m.optString("name"),
                    joinedAt = m.optLong("ts"),
                    isHost = uid == hostUid,
                    isCoHost = m.optBoolean("co")
                )
            }
        }
        // My own flags.
        val me = synchronized(members) { members[myUid] }
        myRole = when {
            hostUid == myUid -> Role.HOST
            me?.isCoHost == true -> Role.CO_HOST
            else -> Role.WATCHER
        }
        // A promotion (watcher → co-host) unlocks the player controls live.
        applyWatchLock()
    }

    private fun publishMembers() {
        synchronized(members) {
            if (!members.containsKey(myUid)) {
                members[myUid] = Member(myUid, "Host", joinedAtMs, isHost = true)
            }
        }
        lastRoster = JSONArray().apply {
            synchronized(members) {
                members.values.forEach { m ->
                    put(
                        JSONObject()
                            .put("uid", m.uid)
                            .put("name", m.name)
                            .put("ts", m.joinedAt)
                            .put("co", m.isCoHost)
                    )
                }
            }
        }
        publishState()
    }

    fun promote(uid: String, coHost: Boolean) {
        if (myRole != Role.HOST) return
        synchronized(members) { members[uid]?.let { members[uid] = it.copy(isCoHost = coHost) } }
        publishMembers()
    }

    fun kick(uid: String) {
        if (myRole != Role.HOST) return
        synchronized(members) { members.remove(uid) }
        publishEvent(JSONObject().put("t", "kick").put("uid", uid))
        publishMembers()
    }

    // ── host state publishing ──────────────────────────────────────────────────

    private fun buildState(videoId: String, videoTitle: String): JSONObject {
        val p = player
        return JSONObject()
            .put("t", "state")
            .put("host", myUid)
            .put("videoId", videoId)
            .put("title", videoTitle)
            .put("playing", p?.isPlaying?.value == true)
            .put("pos", p?.getCurrentPosition() ?: 0L)
            .put("rate", p?.playbackSpeed?.value ?: 1f)
            .put("roster", lastRoster)
            .put("ts", now())
    }

    private fun publishState() {
        val st = lastState ?: return
        bus?.publishState(WatchPartyBus.encrypt(roomCode, st.toString().toByteArray()))
    }

    private fun publishEvent(json: JSONObject) {
        bus?.publishEvent(WatchPartyBus.encrypt(roomCode, json.toString().toByteArray()))
    }

    /** The host republishes its full state (heartbeat) every 2 s. */
    private fun startHostLoop(videoId: String, videoTitle: String) {
        hostLoop?.cancel()
        hostLoop = scope.launch {
            while (isActive && bus != null) {
                lastState = buildState(videoId, videoTitle)
                lastStateAt = now() // my own beats keep the silence watchdog fed
                publishState()
                delay(HEARTBEAT_MS)
            }
        }
    }

    /** Re-publish immediately when the HOST/CO-HOST acts (issue: 1-2 s budget). */
    fun hostAction(videoId: String, videoTitle: String) {
        if (myRole == Role.HOST || myRole == Role.CO_HOST) {
            lastState = buildState(videoId, videoTitle)
            publishState()
        }
    }

    // ── watcher loops: apply + drift correction ────────────────────────────────

    private fun startWatcherLoop() {
        watcherLoop?.cancel()
        watcherLoop = scope.launch {
            while (isActive && bus != null) {
                delay(HEARTBEAT_MS)
                val st = lastState ?: continue
                val p = player ?: continue

                // Host silence detection → elect / disband.
                val silentFor = now() - lastStateAt
                if (silentFor > HOST_SILENCE_DISBAND_MS) { maybeElectOrDisband(); continue }

                if (myRole == Role.HOST) continue // promoted meanwhile

                // Drift correction (issue §3): expected = P0 + (now - T0) * rate
                val t0 = st.optLong("ts")
                val rate = st.optDouble("rate", 1.0).toFloat()
                val p0 = st.optLong("pos")
                val playing = st.optBoolean("playing")
                val expected = if (playing) p0 + ((now() - t0) * rate).toLong() else p0
                val actual = p.getCurrentPosition()
                val diff = abs(actual - expected)

                if (diff > DRIFT_TOLERANCE_MS && now() - lastDriftSeekAt > DRIFT_COOLDOWN_MS) {
                    isSyncing = true
                    p.setPartySyncing(true)
                    if (playing && p.isPlaying.value != true) p.resume()
                    if (!playing && p.isPlaying.value == true) p.pause()
                    if (diff > DRIFT_HARD_SEEK_MS || !playing) p.seekTo(expected)
                    else p.seekTo(expected) // snap — simple, VLC-syncplay-like
                    p.setPartySyncing(false)
                    lastDriftSeekAt = now()
                    delay(80)
                    isSyncing = false
                }
            }
        }
    }

    /** Deterministic host election from the last roster (senior co-host wins). */
    private fun maybeElectOrDisband() {
        val coHosts = synchronized(members) { members.values.filter { it.isCoHost } }.sortedBy { it.joinedAt }
        val successor = coHosts.firstOrNull()
        val active = _phase.value as? Phase.Active
        when {
            // No successor anywhere — the party ends for me with a notice.
            successor == null -> {
                onNotice?.invoke("host_left")
                leave()
            }
            // I am the senior co-host — take over publishing immediately.
            successor.uid == myUid -> {
                Log.i(TAG, "host lost — $myUid taking over as host")
                hostUid = myUid
                myRole = Role.HOST
                lastStateAt = now()
                lastState = (lastState ?: JSONObject()).put("host", myUid)
                if (active != null) {
                    startHostLoop(active.videoId, active.videoTitle)
                    _phase.value = active.copy(role = Role.HOST, hostSilent = false, members = currentMembers())
                }
            }
            // Someone else succeeds — show the reconnecting banner until their
            // heartbeat arrives.
            active != null -> _phase.value = active.copy(hostSilent = true)
        }
    }

    // ── inbound messages ───────────────────────────────────────────────────────

    private fun openRoom(code: String, myName: String, asHost: Boolean): Boolean {
        joinedAtMs = now()
        synchronized(members) {
            members.clear()
            members[myUid] = Member(myUid, myName, joinedAtMs, isHost = asHost)
        }
        val will = WatchPartyBus.encrypt(code, JSONObject().put("t", "bye").put("uid", myUid).toString().toByteArray())
        val room = WatchPartyBus.Room(
            code = code,
            onMessage = { topic, payload -> scope.launch { handlePayload(topic, payload) } },
            onConnectionLost = { cause ->
                Log.w(TAG, "connection lost: ${cause?.message}")
                val active = _phase.value as? Phase.Active
                if (active != null) _phase.value = active.copy(hostSilent = true)
            }
        )
        if (!room.connect(will)) return false
        bus = room
        return true
    }

    private fun handlePayload(topic: String, payload: ByteArray) {
        if (!topic.contains(roomCode)) return
        val json = runCatching {
            WatchPartyBus.decrypt(roomCode, payload)?.let { JSONObject(String(it)) }
        }.getOrNull() ?: return

        when (json.optString("t")) {
            "hello" -> {
                val uid = json.optString("uid")
                if (myRole == Role.HOST && uid != myUid) {
                    synchronized(members) {
                        if (!members.containsKey(uid)) {
                            members[uid] = Member(uid, json.optString("name"), json.optLong("ts"))
                        }
                    }
                    publishMembers()
                    refreshPhase()
                }
            }
            "bye" -> {
                val uid = json.optString("uid")
                if (myRole == Role.HOST) {
                    synchronized(members) { members.remove(uid) }
                    publishMembers()
                    refreshPhase()
                } else if (uid == hostUid) {
                    // Host left gracefully — wait for the election window.
                    lastStateAt = 0
                }
            }
            "kick" -> {
                if (json.optString("uid") == myUid) {
                    onNotice?.invoke("kicked")
                    leave()
                }
            }
            "state" -> {
                if (myRole == Role.HOST) return // I am the source of truth
                val prev = lastState
                lastState = json
                lastStateAt = now()
                hostUid = json.optString("host")
                val roster = json.optJSONArray("roster")
                if (roster != null) { lastRoster = roster; applyRoster(roster) }

                val videoId = json.optString("videoId")
                val active = _phase.value as? Phase.Active
                if (prev != null && prev.optString("videoId") != videoId && videoId.isNotBlank()) {
                    // Host switched the video — follow (issue edge case #2).
                    onNavigateToVideo?.invoke(videoId)
                }
                if (active != null) {
                    _phase.value = active.copy(
                        role = myRole,
                        members = currentMembers(),
                        videoId = videoId,
                        videoTitle = json.optString("title"),
                        hostSilent = false
                    )
                }

                // Apply playback through the anti-echo guard — the player-level
                // partySyncing flag lets these calls through the watcher lock.
                val p = player ?: return
                val playing = json.optBoolean("playing")
                val pos = json.optLong("pos")
                val rate = json.optDouble("rate", 1.0).toFloat()
                isSyncing = true
                p.setPartySyncing(true)
                runCatching {
                    if (abs(p.playbackSpeed.value - rate) > 0.01f) p.setSpeed(rate)
                    if (playing && p.isPlaying.value != true) p.resume()
                    if (!playing && p.isPlaying.value == true) p.pause()
                    if (abs(p.getCurrentPosition() - pos) > DRIFT_TOLERANCE_MS) p.seekTo(pos)
                }
                p.setPartySyncing(false)
                lastDriftSeekAt = now()
                isSyncing = false
                applyWatchLock()
            }
        }
    }

    private fun refreshPhase() {
        val active = _phase.value as? Phase.Active ?: return
        _phase.value = active.copy(role = myRole, members = currentMembers())
        applyWatchLock()
    }

    val isActive: Boolean get() = _phase.value is Phase.Active || _phase.value is Phase.Connecting

    private fun now(): Long = System.currentTimeMillis()
}
