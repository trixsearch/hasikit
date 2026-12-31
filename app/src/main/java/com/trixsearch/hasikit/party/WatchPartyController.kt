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
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

/**
 * v1.1.18 — Watch Party (issue #16, "संगम दृश्य / Sangam drishya").
 * v1.1.21 — reworked to Metrolist Listen-Together parity:
 *
 *  - 8-CHARACTER room codes ([WatchPartyBus]) — collision-safe generation.
 *  - JOIN APPROVAL: a joiner KNOCKS; the host approves/rejects (or
 *    auto-approves via the Sangam Drishya setting, Metrolist default: off).
 *  - BLOCKED USERS: knocks from blocked names are auto-rejected; the host can
 *    block a member right from the roster (persisted across rooms).
 *  - HOST VOLUME SYNC: the host's volume rides the state heartbeat; watchers
 *    follow it unless they muted locally (setting, default ON).
 *  - SESSION SYNC: movie change / skip / seek / speed / play-pause all ride
 *    the same state (watchers navigate when the host switches the video).
 *
 * v1.1.21 CRITICAL FIX (the "Create room crashes" report, 2026-12-30 logs):
 * every coroutine that touches ExoPlayer now hops to Dispatchers.Main —
 * the old loops ran on Dispatchers.Default and media3 threw
 * "Player is accessed on the wrong thread" the moment a room went live.
 *
 * Transport stays the free public MQTT brokers (no server, no account — the
 * free option equivalent to Metrolist's community WebSocket), with every
 * payload AES-256-GCM encrypted under the room code.
 */
object WatchPartyController {

    private const val TAG = "WatchPartyController"

    // Timing (ms).
    private const val HEARTBEAT_MS = 2_000L
    private const val DRIFT_TOLERANCE_MS = 1_000L
    private const val DRIFT_HARD_SEEK_MS = 3_000L
    private const val DRIFT_COOLDOWN_MS = 4_000L
    private const val HOST_SILENCE_ELECT_MS = 8_000L
    private const val HOST_SILENCE_DISBAND_MS = 14_000L
    /** Metrolist's room-request budget: a knock waits up to 5 minutes. */
    private const val KNOCK_TIMEOUT_MS = 5 * 60_000L
    private const val FIRST_STATE_TIMEOUT_MS = 6_000L

    enum class Role { HOST, CO_HOST, WATCHER }

    data class Member(
        val uid: String,
        val name: String,
        val joinedAt: Long,
        val isHost: Boolean = false,
        val isCoHost: Boolean = false
    )

    /** v1.1.21: a watcher knocking at the door, awaiting the host's decision. */
    data class JoinRequest(val uid: String, val name: String, val knockedAt: Long)

    sealed interface Phase {
        data object Idle : Phase
        data object Connecting : Phase
        /** v1.1.21: the knock was sent — waiting for the host's approval. */
        data class Knocking(val code: String) : Phase
        data class Active(
            val code: String,
            val role: Role,
            val members: List<Member>,
            val videoId: String,
            val videoTitle: String,
            val hostSilent: Boolean,
            val disbandNotice: String?,
            /** v1.1.21: host-side join requests waiting for a decision. */
            val joinRequests: List<JoinRequest> = emptyList()
        ) : Phase
    }

    // ── process-wide state ─────────────────────────────────────────────────────

    /** Network/JSON/crypto coroutines — NEVER touches the player directly. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _phase = MutableStateFlow<Phase>(Phase.Idle)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    /** v1.1.21: host-side join requests (the sheet renders Approve/Reject). */
    private val _joinRequests = MutableStateFlow<List<JoinRequest>>(emptyList())
    val joinRequests: StateFlow<List<JoinRequest>> = _joinRequests.asStateFlow()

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
    private var knockTimeout: Job? = null

    // The last state received from the host (watchers) or built locally (host).
    @Volatile private var lastState: JSONObject? = null
    @Volatile private var lastStateAt: Long = 0
    @Volatile private var lastRoster: JSONArray = JSONArray()
    @Volatile private var hostUid: String = ""
    @Volatile private var isSyncing = false           // anti-echo guard
    @Volatile private var lastDriftSeekAt: Long = 0
    @Volatile private var roomCode: String = ""
    @Volatile private var myRole: Role = Role.WATCHER
    @Volatile private var joinedAtMs: Long = 0
    /** v1.1.21: my approved-join latch — the knock flow completes on it. */
    @Volatile private var knockApproved = false

    /** The player screen registers navigation so host video switches follow. */
    var onNavigateToVideo: ((videoId: String) -> Unit)? = null

    /** A short toast carrier — the player registers this (no context here). */
    var onNotice: ((message: String) -> Unit)? = null

    /**
     * v1.1.21 CRITICAL FIX: the ONE way controller code touches ExoPlayer —
     * always on the main thread ("Player is accessed on the wrong thread"
     * crashed Create-room the moment a loop touched the player).
     */
    private suspend fun <R> onPlayer(block: () -> R): R =
        withContext(Dispatchers.Main) { block() }

    // ── lifecycle ──────────────────────────────────────────────────────────────

    /**
     * HOST: create the room for the video currently in the player.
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
        // Any broker/crypto surprise surfaces as "could not connect", never a crash.
        val opened = runCatching { openRoom(code, myName, asHost = true) }.getOrDefault(false)
        if (!opened) return null
        this.player = player
        myRole = Role.HOST
        hostUid = myUid
        roomCode = code
        lastState = null
        _joinRequests.value = emptyList()
        scope.launch {
            lastState = onPlayer { buildState(videoId, videoTitle) }
            publishState()
            startHostLoop(videoId, videoTitle)
            publishMembers()
            _phase.value = Phase.Active(
                code = code, role = Role.HOST, members = currentMembers(),
                videoId = videoId, videoTitle = videoTitle,
                hostSilent = false, disbandNotice = null
            )
        }
        Log.i(TAG, "party created code=$code host=$myUid")
        return code
    }

    /**
     * JOIN with a code (typed or deep link). v1.1.21 approval flow: the joiner
     * KNOCKS and waits (up to 5 min) for the host's decision —
     * [onJoined] fires with the room's videoId once approved.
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
        if (!runCatching { openRoom(code, myName, asHost = false) }.getOrDefault(false)) {
            onJoined(false, "", "connect_failed")
            return
        }
        myRole = Role.WATCHER
        roomCode = code
        knockApproved = false
        _phase.value = Phase.Knocking(code)
        scope.launch {
            // The knock — the host (or auto-approve) answers with approve/reject.
            publishEvent(
                JSONObject().put("t", "knock").put("uid", myUid).put("name", myName).put("ts", now())
            )
            // Room-request budget (Metrolist parity): 5 minutes.
            knockTimeout = launch {
                delay(KNOCK_TIMEOUT_MS)
                if (!knockApproved && _phase.value is Phase.Knocking) {
                    leave()
                    onJoined(false, "", "timeout")
                }
            }
            // Wait for the approval flag (set by handlePayload).
            val deadline = now() + KNOCK_TIMEOUT_MS
            while (isActive && !knockApproved && now() < deadline) delay(200)
            if (!knockApproved) return@launch // timeout path handled above
            knockTimeout?.cancel()
            _phase.value = Phase.Connecting
            // Approved — wait for the host's first state heartbeat.
            val stateDeadline = now() + FIRST_STATE_TIMEOUT_MS
            while (isActive && now() < stateDeadline && lastState == null) delay(200)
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
                code = code, role = myRole, members = currentMembers(),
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
        // through republish instantly — the 1-2 s sync budget.
        p.partyControlListener = {
            if (myRole == Role.HOST || myRole == Role.CO_HOST) {
                scope.launch {
                    lastState = (lastState ?: JSONObject()).let { st ->
                        onPlayer { buildState(st.optString("videoId"), st.optString("title")) }
                    }
                    publishState()
                }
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

    /** The player-level control lock — WATCHERS can't seek/pause/speed. */
    private fun applyWatchLock() {
        player?.setPartyWatchLock(_phase.value is Phase.Active && myRole == Role.WATCHER)
    }

    fun leave() {
        if (bus != null && roomCode.isNotBlank()) {
            publishEvent(JSONObject().put("t", "bye").put("uid", myUid))
        }
        hostLoop?.cancel(); hostLoop = null
        watcherLoop?.cancel(); watcherLoop = null
        knockTimeout?.cancel(); knockTimeout = null
        runCatching { bus?.disconnect() }
        bus = null
        lastState = null
        lastStateAt = 0
        lastRoster = JSONArray()
        hostUid = ""
        isSyncing = false
        myRole = Role.WATCHER
        roomCode = ""
        knockApproved = false
        _joinRequests.value = emptyList()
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
        val me = synchronized(members) { members[myUid] }
        myRole = when {
            hostUid == myUid -> Role.HOST
            me?.isCoHost == true -> Role.CO_HOST
            else -> Role.WATCHER
        }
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

    /**
     * v1.1.21 (Metrolist parity): BLOCK a member — kick + persist the name so
     * every future knock from them is auto-rejected. [persist] is called on a
     * background-safe dispatcher by the UI (it writes DataStore).
     */
    fun blockMember(uid: String, persist: (name: String) -> Unit) {
        if (myRole != Role.HOST) return
        val name = synchronized(members) { members[uid]?.name } ?: return
        synchronized(members) { members.remove(uid) }
        publishEvent(JSONObject().put("t", "block").put("uid", uid))
        publishMembers()
        SangamRuntime.blockedUsers = SangamRuntime.blockedUsers + name.trim().lowercase()
        persist(name)
        Log.i(TAG, "blocked $name ($uid)")
    }

    // ── join approval (host-side, v1.1.21) ────────────────────────────────────

    fun approveJoin(uid: String) {
        if (myRole != Role.HOST) return
        val req = _joinRequests.value.firstOrNull { it.uid == uid } ?: return
        _joinRequests.value = _joinRequests.value.filterNot { it.uid == uid }
        synchronized(members) {
            if (!members.containsKey(uid)) {
                members[uid] = Member(uid, req.name, now())
            }
        }
        publishEvent(JSONObject().put("t", "approve").put("uid", uid))
        publishMembers()
        refreshPhase()
    }

    fun rejectJoin(uid: String) {
        if (myRole != Role.HOST) return
        _joinRequests.value = _joinRequests.value.filterNot { it.uid == uid }
        publishEvent(JSONObject().put("t", "reject").put("uid", uid).put("reason", "declined"))
    }

    // ── host state publishing ──────────────────────────────────────────────────

    /**
     * Builds the room state. MUST run on the main thread ([onPlayer]) — it
     * reads ExoPlayer position/volume.
     */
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
            // v1.1.21: host volume sync (setting-gated on the watcher side).
            .put("vol", p?.volumePercent?.value ?: 100)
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
                // v1.1.21: the player read hops to main — the crash fix.
                lastState = onPlayer { buildState(videoId, videoTitle) }
                lastStateAt = now() // my own beats keep the silence watchdog fed
                publishState()
                delay(HEARTBEAT_MS)
            }
        }
    }

    /** Re-publish immediately when the HOST/CO-HOST acts (1-2 s budget). */
    fun hostAction(videoId: String, videoTitle: String) {
        if (myRole == Role.HOST || myRole == Role.CO_HOST) {
            scope.launch {
                lastState = onPlayer { buildState(videoId, videoTitle) }
                publishState()
            }
        }
    }

    // ── watcher loops: apply + drift correction ────────────────────────────────

    private fun startWatcherLoop() {
        watcherLoop?.cancel()
        watcherLoop = scope.launch {
            while (isActive && bus != null) {
                delay(HEARTBEAT_MS)
                val st = lastState ?: continue
                if (player == null) continue

                // Host silence detection → elect / disband.
                val silentFor = now() - lastStateAt
                if (silentFor > HOST_SILENCE_DISBAND_MS) { maybeElectOrDisband(); continue }

                if (myRole == Role.HOST) continue // promoted meanwhile

                // Drift correction: expected = P0 + (now - T0) * rate
                val t0 = st.optLong("ts")
                val rate = st.optDouble("rate", 1.0).toFloat()
                val p0 = st.optLong("pos")
                val playing = st.optBoolean("playing")
                val expected = if (playing) p0 + ((now() - t0) * rate).toLong() else p0
                // v1.1.21: every player access below runs on main — the crash fix.
                val actual = onPlayer { player?.getCurrentPosition() ?: 0L }
                val diff = abs(actual - expected)

                if (diff > DRIFT_TOLERANCE_MS && now() - lastDriftSeekAt > DRIFT_COOLDOWN_MS) {
                    isSyncing = true
                    onPlayer {
                        val p = player ?: return@onPlayer
                        p.setPartySyncing(true)
                        if (playing && p.isPlaying.value != true) p.resume()
                        if (!playing && p.isPlaying.value == true) p.pause()
                        p.seekTo(expected)
                        p.setPartySyncing(false)
                    }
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
            successor == null -> {
                onNotice?.invoke("host_left")
                leave()
            }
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

    private suspend fun handlePayload(topic: String, payload: ByteArray) {
        if (!topic.contains(roomCode)) return
        val json = runCatching {
            WatchPartyBus.decrypt(roomCode, payload)?.let { JSONObject(String(it)) }
        }.getOrNull() ?: return

        when (json.optString("t")) {
            "knock" -> {
                // v1.1.21 (Metrolist parity): the host decides — blocked names
                // auto-reject, auto-approve lets them straight in, otherwise
                // the request waits in the sheet.
                val uid = json.optString("uid")
                if (myRole != Role.HOST || uid == myUid) return
                val name = json.optString("name")
                when {
                    SangamRuntime.isBlocked(name) ->
                        publishEvent(JSONObject().put("t", "reject").put("uid", uid).put("reason", "blocked"))
                    SangamRuntime.autoApprove -> {
                        synchronized(members) {
                            if (!members.containsKey(uid)) members[uid] = Member(uid, name, now())
                        }
                        publishEvent(JSONObject().put("t", "approve").put("uid", uid))
                        publishMembers()
                        refreshPhase()
                    }
                    else -> {
                        _joinRequests.value =
                            (_joinRequests.value.filterNot { it.uid == uid }) + JoinRequest(uid, name, now())
                        refreshPhase()
                    }
                }
            }
            "approve" -> {
                // The host approved MY knock (joiner side).
                if (json.optString("uid") == myUid) {
                    knockApproved = true
                }
            }
            "reject" -> {
                val uid = json.optString("uid")
                if (uid == myUid) {
                    val reason = json.optString("reason")
                    knockApproved = false
                    leave()
                    onNotice?.invoke(if (reason == "blocked") "blocked" else "rejected")
                } else if (myRole == Role.HOST) {
                    _joinRequests.value = _joinRequests.value.filterNot { it.uid == uid }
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
            "block" -> {
                if (json.optString("uid") == myUid) {
                    onNotice?.invoke("blocked")
                    leave()
                }
            }
            "kick" -> {
                if (json.optString("uid") == myUid) {
                    onNotice?.invoke("kicked")
                    leave()
                }
            }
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
                    // Host switched the movie — follow.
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

                // Apply playback through the anti-echo guard — on the MAIN
                // thread (v1.1.21 crash fix). Volume follows the host unless
                // the watcher muted locally (Metrolist parity).
                val playing = json.optBoolean("playing")
                val pos = json.optLong("pos")
                val rate = json.optDouble("rate", 1.0).toFloat()
                val vol = json.optInt("vol", 100)
                isSyncing = true
                onPlayer {
                    val p = player ?: return@onPlayer
                    p.setPartySyncing(true)
                    runCatching {
                        if (abs(p.playbackSpeed.value - rate) > 0.01f) p.setSpeed(rate)
                        if (SangamRuntime.syncHostVolume && p.volumePercent.value > 1) {
                            p.setVolume(vol)
                        }
                        if (playing && p.isPlaying.value != true) p.resume()
                        if (!playing && p.isPlaying.value == true) p.pause()
                        if (abs(p.getCurrentPosition() - pos) > DRIFT_TOLERANCE_MS) p.seekTo(pos)
                    }
                    p.setPartySyncing(false)
                }
                lastDriftSeekAt = now()
                isSyncing = false
                applyWatchLock()
            }
        }
    }

    private fun refreshPhase() {
        val active = _phase.value as? Phase.Active ?: return
        _phase.value = active.copy(
            role = myRole,
            members = currentMembers(),
            joinRequests = if (myRole == Role.HOST) _joinRequests.value else emptyList()
        )
        applyWatchLock()
    }

    val isActive: Boolean get() = _phase.value != Phase.Idle

    private fun now(): Long = System.currentTimeMillis()
}
