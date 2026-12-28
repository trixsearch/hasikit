package com.trixsearch.hasikit.util

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * v1.1.18 — स्पीड डायल (Speed Dial, Metrolist parity): the pinned-videos quick
 * row on Home. Long-press any video → "Pin to Speed Dial"; the Home screen shows
 * the pins first (Metrolist's MAX_PINNED discipline, capped at 12) plus a
 * Surprise tile that plays a random video.
 *
 * Only video IDS are stored — the cards resolve against the live feed/catalog,
 * so a pin never carries stale metadata.
 */
object SpeedDialStore {
    const val MAX_PINS = 12
    val KEY = stringSetPreferencesKey("speed_dial_video_ids")

    fun ids(prefs: androidx.datastore.preferences.core.Preferences): Set<String> =
        prefs[KEY] ?: emptySet()

    fun flow(context: Context): Flow<Set<String>> =
        context.settingsDataStore.data.map { ids(it) }

    suspend fun toggle(context: Context, videoId: String) {
        context.settingsDataStore.edit { prefs ->
            val current = ids(prefs)
            prefs[KEY] = if (videoId in current) {
                current - videoId
            } else {
                // FIFO trim at the cap — the OLDEST pin falls off (Metrolist's
                // "refuses when already at 27" adapted to a silent trim).
                ((listOf(videoId) + current).distinct()).take(MAX_PINS).toSet()
            }
        }
    }
}
