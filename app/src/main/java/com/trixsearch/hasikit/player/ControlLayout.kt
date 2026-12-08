package com.trixsearch.hasikit.player

/**
 * P2 Control layout (vega controlLayout.ts pattern): the player's top control bar has a
 * fixed order; this module makes it user-assignable. A pure Kotlin model with
 * validation + persistence via DataStore — the player consults [enabledControls] to
 * decide which affordances render.
 *
 * v1.1.4 (request: "In the settings player controls there are some of the things
 * that cannot be toggled to hide … or by default put everything enable in player
 * controls"): the phantom entries that the top bar NEVER rendered (Sleep Timer,
 * A-B Repeat, Lock, Repeat Mode) are GONE from the editor — only controls the
 * player actually implements remain, and EVERYTHING is enabled by default.
 */
enum class PlayerControl(val id: String, val label: String) {
    ASPECT_RATIO("aspect", "Aspect Ratio"),
    SPEED("speed", "Speed"),
    AUDIO_TRACKS("audio", "Audio Tracks"),
    SUBTITLES("subs", "Subtitles"),
    ROTATE("rotate", "Rotate"),
    PIP("pip", "PiP"),
}

object ControlLayout {

    /** Cap: every implemented control fits (all six). */
    const val MAX_TOP_CONTROLS = 6

    /** Default layout: EVERYTHING enabled (v1.1.4 request). */
    val DEFAULT_TOP_CONTROLS: List<PlayerControl> = PlayerControl.entries.toList()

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
