package com.trixsearch.hasikit.player

/**
 * P2 Control layout (vega controlLayout.ts pattern): the player's top control bar has a
 * fixed order; this module makes it user-assignable. A pure Kotlin model with
 * validation + persistence via DataStore — the player consults [enabledControls] to
 * decide which affordances render.
 */
/** Identifiers of the player's optional top-bar controls (top level for test clarity). */
enum class PlayerControl(val id: String, val label: String) {
        ASPECT_RATIO("aspect", "Aspect Ratio"),
        SPEED("speed", "Speed"),
        AUDIO_TRACKS("audio", "Audio Tracks"),
        SUBTITLES("subs", "Subtitles"),
        ROTATE("rotate", "Rotate"),
        PIP("pip", "PiP"),
        SLEEP_TIMER("sleep", "Sleep Timer"),
        AB_REPEAT("abrepeat", "A-B Repeat"),
    LOCK("lock", "Lock"),
    REPEAT_MODE("repeat", "Repeat Mode"),
}

object ControlLayout {

    /** Vega-style cap: at most this many controls in the top bar at once. */
    const val MAX_TOP_CONTROLS = 5

    /** Default layout (order matters; index 0 renders leftmost after Back/Title). */
    val DEFAULT_TOP_CONTROLS = listOf(
        PlayerControl.ASPECT_RATIO,
        PlayerControl.SPEED,
        PlayerControl.AUDIO_TRACKS,
        PlayerControl.SUBTITLES,
        PlayerControl.PIP
    )

    /** Parses a persisted comma-separated id list; invalid/duplicate ids are dropped, capped at MAX. */
    fun parse(raw: String?): List<PlayerControl> {
        if (raw.isNullOrBlank()) return DEFAULT_TOP_CONTROLS
        val seen = mutableSetOf<PlayerControl>()
        return raw.split(",")
            .mapNotNull { id -> PlayerControl.entries.firstOrNull { it.id == id.trim() } }
            .filter { seen.add(it) }
            .take(MAX_TOP_CONTROLS)
    }

    /** Serialises a layout back to its persisted form (round-trips [parse]). */
    fun serialize(controls: List<PlayerControl>): String =
        controls.map { it.id }.joinToString(",")

    /** True when the control should render given the current layout. */
    fun enabledControls(layoutRaw: String?): List<PlayerControl> = parse(layoutRaw)

    /** Validation helper for the settings editor: appends a control if room remains. */
    fun toggle(layoutRaw: String?, control: PlayerControl): String {
        val current = parse(layoutRaw).toMutableList()
        return if (current.contains(control)) {
            serialize(current.filter { it != control })
        } else if (current.size < MAX_TOP_CONTROLS) {
            current.add(control)
            serialize(current)
        } else {
            serialize(current) // full — unchanged (editor shows the cap)
        }
    }
}
