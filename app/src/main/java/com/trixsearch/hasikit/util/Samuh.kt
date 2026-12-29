package com.trixsearch.hasikit.util

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * v1.1.15 — समूह ("Samuh") — the cluster feature.
 *
 * v1.1.16 UPGRADE: the grouping model moved to [MediaGrouping] (shared with the
 * नवीन Naveen Preview — DRY, one logical engine):
 *  - Movies collapse into ONE folder by exact normalized name + year, holding
 *    every variant (1080p / 720p / 480p / Dual Audio / domain releases).
 *  - Series collapse into ONE folder per show with SEASON subfolders
 *    (S1, S2, …, Special Season = season 0), episodes inside, quality variants
 *    inside each episode.
 *  - Shows sharing a title base (Dragon Ball ⊃ Dragon Ball Z / Dragon Ball
 *    Super) nest under a franchise folder.
 *  - Files without any parseable identity stay plain rows; the display falls
 *    back to the FILE NAME when no title text exists.
 *
 * OFF by default; enabled per-user from Advanced Settings → Samuh.
 * Pure Kotlin grouping (no Android imports) so it is unit-testable on the JVM.
 */
object Samuh {

    /** v1.1.16: the whole grouping model lives in MediaGrouping now (DRY). */

    /** Groups videos into Samuh entries (logical folders + plain singles). */
    fun <T> group(items: List<T>, inputs: MediaGrouping.Inputs<T>): List<MediaGrouping.Entry<T>> =
        MediaGrouping.group(items, inputs)
}

/**
 * v1.1.15: the DataStore toggle behind Advanced Settings → Samuh.
 * Default OFF — the user opts in ("only enable by the person itself").
 */
object SamuhStore {
    val KEY = booleanPreferencesKey("samuh_cluster_enabled")

    fun enabled(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY] ?: false

    fun flow(context: Context): Flow<Boolean> =
        context.settingsDataStore.data.map { enabled(it) }

    suspend fun setEnabled(context: Context, on: Boolean) {
        context.settingsDataStore.edit { it[KEY] = on }
    }
}

/**
 * v1.1.16 — नवीन प्रीव्यू (Naveen Preview) toggle: the BETA Home carousel
 * "Seen Newly Uploaded Things here". Default OFF; enabling/disabling is
 * reactive — the Home screen collects this flow, no restart needed.
 */
object NaveenStore {
    val KEY = booleanPreferencesKey("naveen_preview_enabled")

    fun enabled(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY] ?: false

    fun flow(context: Context): Flow<Boolean> =
        context.settingsDataStore.data.map { enabled(it) }

    suspend fun setEnabled(context: Context, on: Boolean) {
        context.settingsDataStore.edit { it[KEY] = on }
    }
}

/**
 * v1.1.16 — Undo Delete toggle (Storage Management).
 * v1.1.20 (request: "By default Undo delete should be enabled in the app"):
 * DEFAULT ON — every delete shows a 3-second UNDO snackbar first. Turning the
 * toggle off makes deleting immediate again.
 */
object UndoDeleteStore {
    val KEY = booleanPreferencesKey("undo_delete_enabled")

    fun enabled(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY] ?: true

    fun flow(context: Context): Flow<Boolean> =
        context.settingsDataStore.data.map { enabled(it) }

    suspend fun setEnabled(context: Context, on: Boolean) {
        context.settingsDataStore.edit { it[KEY] = on }
    }
}
