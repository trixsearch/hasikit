package com.trixsearch.hasikit.party

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * v1.1.21 — संगम दृश्य (Sangam Drishya) settings, modeled on Metrolist's
 * Listen Together settings:
 *
 *  - AUTO-APPROVE join requests (default OFF) — off = the host taps Approve
 *    for every knock; on = watchers join instantly.
 *  - SYNC HOST VOLUME (default ON) — watchers follow the host's volume level;
 *    a watcher who muted locally stays muted.
 *  - BLOCKED USERS (persisted, newline-separated names) — blocked people are
 *    auto-rejected when they knock, in any future room.
 *
 * Persistence is DataStore; the runtime mirror ([runtime]) is a plain object
 * the controller reads without suspend — MainActivity observes the store and
 * pushes every change into it (the party code must never touch DataStore from
 * its network coroutines).
 */
object SangamSettings {

    val AUTO_APPROVE = booleanPreferencesKey("sangam_auto_approve")
    val SYNC_VOLUME = booleanPreferencesKey("sangam_sync_host_volume")
    val BLOCKED = stringPreferencesKey("sangam_blocked_users")

    /** Defaults matching Metrolist: approval ON (auto-approve off), volume sync on. */
    const val DEFAULT_AUTO_APPROVE = false
    const val DEFAULT_SYNC_VOLUME = true

    suspend fun setAutoApprove(context: Context, on: Boolean) {
        context.settingsDataStore.edit { it[AUTO_APPROVE] = on }
    }

    suspend fun setSyncVolume(context: Context, on: Boolean) {
        context.settingsDataStore.edit { it[SYNC_VOLUME] = on }
    }

    suspend fun setBlocked(context: Context, names: Set<String>) {
        context.settingsDataStore.edit { it[BLOCKED] = names.joinToString("\n") }
    }

    /** The full settings tuple as one flow (MainActivity collects this). */
    fun observe(context: Context): Flow<Triple<Boolean, Boolean, Set<String>>> =
        context.settingsDataStore.data.map { prefs ->
            Triple(
                prefs[AUTO_APPROVE] ?: DEFAULT_AUTO_APPROVE,
                prefs[SYNC_VOLUME] ?: DEFAULT_SYNC_VOLUME,
                (prefs[BLOCKED] ?: "").split('\n').map { it.trim().lowercase() }
                    .filter { it.isNotBlank() }.toSet()
            )
        }
}

/**
 * The process-wide runtime mirror — read by the WatchPartyController on its
 * network threads without suspension. MainActivity pushes DataStore changes
 * here; the settings screen writes DataStore (single source of truth).
 */
object SangamRuntime {
    @Volatile var autoApprove: Boolean = SangamSettings.DEFAULT_AUTO_APPROVE
    @Volatile var syncHostVolume: Boolean = SangamSettings.DEFAULT_SYNC_VOLUME
    @Volatile var blockedUsers: Set<String> = emptySet()

    fun isBlocked(name: String): Boolean =
        name.isBlank() || name.trim().lowercase() in blockedUsers
}
