package com.trixsearch.hasikit.util

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val TAG = "Haptics"

/**
 * v1.1.5: whole-app touch vibration (request: "add vibration in the whole app, and
 * the vibration is by default set on low, but there should be an option to disable
 * touch vibration in the whole app … in the option make a progress bar someone can
 * select how much vibration he needs Nimna, Madhyam, Uchch, ati-uccha").
 *
 * Four Sanskrit intensity levels — the names are ALWAYS shown in Devanagari
 * (निम्न / मध्यम / उच्च / अति-उच्च) with their celestial icons:
 *   निम्न     = half moon   (crescent)
 *   मध्यम    = full moon
 *   उच्च       = sun
 *   अति-उच्च   = angry sun (flame)
 *
 * [initialize] must be called once from HasikitApp.onCreate; afterwards every
 * touch surface in the app calls the context-free [tap] helper, so haptics feel
 * identical on cards, menus, sliders, player controls, chat buttons, etc.
 */
enum class HapticLevel(
    val key: String,
    val devanagari: String,
    val latin: String,
    val icon: ImageVector,
    /** 1..255 — vibration amplitude when the device supports amplitude control. */
    val amplitude: Int,
    /** One-shot duration in ms. */
    val durationMs: Long
) {
    NIMNA("nimna", "निम्न", "Nimna", Icons.Default.Bedtime, 48, 14),
    MADHYAM("madhyam", "मध्यम", "Madhyam", Icons.Default.Circle, 118, 22),
    UCHCH("uchch", "उच्च", "Uchch", Icons.Default.WbSunny, 190, 30),
    ATI_UCHCH("ati_uchch", "अति-उच्च", "Ati-uccha", Icons.Default.LocalFireDepartment, 255, 44);

    /** "निम्न (Nimna)" — Devanagari first, transliteration second (Sanskrit names always kept). */
    val label: String get() = "$devanagari ($latin)"

    companion object {
        fun fromKey(key: String?): HapticLevel =
            entries.firstOrNull { it.key == key } ?: NIMNA
    }
}

object Haptics {

    /** Enabled + level mirrors the DataStore prefs; safe to read from any thread. */
    @Volatile var enabled: Boolean = true
    @Volatile var level: HapticLevel = HapticLevel.NIMNA

    private var vibrator: Vibrator? = null
    private var scope: CoroutineScope? = null

    val KEY_ENABLED = booleanPreferencesKey("haptics_enabled")
    val KEY_LEVEL = stringPreferencesKey("haptics_level")

    fun initialize(context: Context) {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope?.launch {
            context.settingsDataStore.data.collect { prefs ->
                enabled = prefs[KEY_ENABLED] ?: true
                level = HapticLevel.fromKey(prefs[KEY_LEVEL])
                Log.d(TAG, "prefs → enabled=$enabled level=${level.key}")
            }
        }
        Log.d(TAG, "initialized — default level ${level.devanagari}")
    }

    /** Standard touch feedback with the user's selected intensity. */
    fun tap() {
        if (!enabled) return
        perform(level)
    }

    /** Preview a specific level (the Settings selector answers with exactly this feel). */
    fun perform(l: HapticLevel) {
        val vib = vibrator ?: return
        try {
            val effect = if (vib.hasAmplitudeControl()) {
                VibrationEffect.createOneShot(l.durationMs, l.amplitude)
            } else {
                VibrationEffect.createOneShot(l.durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vib.vibrate(effect)
        } catch (e: Exception) {
            Log.w(TAG, "vibrate failed: ${e.message}")
        }
    }

    fun setEnabled(context: Context, on: Boolean) {
        scope?.launch {
            context.settingsDataStore.edit { it[KEY_ENABLED] = on }
        }
    }

    fun setLevel(context: Context, l: HapticLevel) {
        scope?.launch {
            context.settingsDataStore.edit { it[KEY_LEVEL] = l.key }
        }
    }
}
