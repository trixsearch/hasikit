package com.trixsearch.hasikit.player

import android.media.audiofx.Equalizer
import android.util.Log

private const val TAG = "EqualizerController"

/**
 * v1.1.8 (issue #17 — VLC parity): the VLC-style AUDIO EQUALIZER.
 *
 * Wraps android.media.audiofx.Equalizer attached to the ExoPlayer instance's audio
 * session. Presets cover the common VLC defaults plus a CUSTOM mode that stores
 * the user's band gains; the whole thing is created lazily on first open so no
 * effect object (or permission cost) exists until the user opens the sheet.
 */
class EqualizerController(private val player: HasikitPlayer) {

    /** VLC-like preset list shown in the sheet. */
    data class Preset(val id: Int, val label: String, val gains: FloatArray?) {
        override fun equals(other: Any?) = other is Preset && other.id == id
        override fun hashCode() = id
    }

    val presets: List<Preset> = listOf(
        Preset(PRESET_FLAT, "Flat", null),
        Preset(PRESET_CUSTOM, "Custom", null),
        Preset(PRESET_BASS, "Bass Boost", floatArrayOf(8f, 6f, 3f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
        Preset(PRESET_TREBLE, "Treble", floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 2f, 4f, 6f)),
        Preset(PRESET_VOCAL, "Vocal Boost", floatArrayOf(-2f, 0f, 2f, 4f, 4f, 3f, 2f, 0f, 0f, 0f)),
        Preset(PRESET_DEEP, "Deep/Loud", floatArrayOf(10f, 8f, 5f, 2f, 0f, 0f, 2f, 4f, 6f, 8f))
    )

    private var equalizer: Equalizer? = null
    private var bands: Int = 0
    private var currentPreset = PRESET_FLAT
    private val customGains = FloatArray(10) // millibels per band, custom mode

    val bandCount: Int get() = bands
    val selectedPreset: Int get() = currentPreset

    /** Band center frequencies in Hz (display); empty before [ensureCreated]. */
    private var bandFreqs: MutableList<Int> = mutableListOf()

    /**
     * Attach the Equalizer to the player's audio session. No-op on failure —
     * playback must NEVER break because the equalizer could not be created.
     */
    private fun ensureCreated(): Boolean {
        if (equalizer != null) return true
        return runCatching {
            val sessionId = player.audioSessionId()
            val eq = Equalizer(0, sessionId)
            eq.enabled = false
            equalizer = eq
            bands = eq.numberOfBands.toInt().coerceAtMost(10)
            bandFreqs = mutableListOf()
            for (i in 0 until bands) bandFreqs.add(eq.getBandFreqRangeIfAvailable(i))
            true
        }.getOrElse {
            Log.w(TAG, "Equalizer creation failed (playback unaffected): ${it.message}")
            false
        }
    }

    private fun Equalizer.getBandFreqRangeIfAvailable(index: Int): Int =
        runCatching { getBandFreqRange(index.toShort()).firstOrNull() ?: 0 }.getOrDefault(0)

    /** Apply a preset id; PRESET_CUSTOM keeps the user's band gains. */
    fun applyPreset(presetId: Int) {
        currentPreset = presetId
        if (!ensureCreated()) return
        val eq = equalizer ?: return
        runCatching {
            when (presetId) {
                PRESET_FLAT -> {
                    eq.enabled = false
                    for (i in 0 until bands) eq.setBandLevel(i.toShort(), 0)
                }
                else -> {
                    val preset = presets.firstOrNull { it.id == presetId } ?: return
                    eq.enabled = true
                    if (preset.gains != null) {
                        for (i in 0 until bands) {
                            val gain = preset.gains.getOrElse(i) { 0f }
                            setBand(i, gain)
                        }
                    } else {
                        // CUSTOM — replay the user's own gains
                        for (i in 0 until bands) setBand(i, customGains.getOrElse(i) { 0f })
                        eq.enabled = true
                    }
                }
            }
            Log.d(TAG, "applied preset=$presetId enabled=${eq.enabled}")
        }
    }

    /** Set one band's gain in dB (clamped to the device's range). CUSTOM mode only. */
    fun setCustomBandLevel(band: Int, gainDb: Float) {
        if (band !in 0 until bands) return
        currentPreset = PRESET_CUSTOM
        customGains[band] = gainDb
        if (!ensureCreated()) return
        val eq = equalizer ?: return
        runCatching {
            eq.enabled = true
            setBand(band, gainDb)
        }
    }

    /** Current custom gain for a band (for the sheet's sliders), in dB. */
    fun customBandLevel(band: Int): Float = customGains.getOrElse(band) { 0f }

    /** Center frequency for a band (for the sheet's labels), Hz. */
    fun bandFrequency(band: Int): Int = bandFreqs.getOrElse(band) { 0 }

    /** The playable band range in dB as (min, max). */
    fun bandLevelRange(): Pair<Int, Int> {
        if (!ensureCreated()) return -15 to 15
        val eq = equalizer ?: return -15 to 15
        return runCatching {
            val range = eq.bandLevelRange
            (range[0] / 100) to (range[1] / 100)
        }.getOrDefault(-15 to 15)
    }

    private fun setBand(band: Int, gainDb: Float) {
        val eq = equalizer ?: return
        runCatching {
            val range = eq.bandLevelRange
            val min = range[0] / 100
            val max = range[1] / 100
            val mb = (gainDb.coerceIn(min.toFloat(), max.toFloat()) * 100).toInt().toShort()
            eq.setBandLevel(band.toShort(), mb)
        }
    }

    /** Release the effect (called when the player screen goes away). */
    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
    }

    companion object {
        const val PRESET_FLAT = 0
        const val PRESET_CUSTOM = 1
        const val PRESET_BASS = 2
        const val PRESET_TREBLE = 3
        const val PRESET_VOCAL = 4
        const val PRESET_DEEP = 5
    }
}
