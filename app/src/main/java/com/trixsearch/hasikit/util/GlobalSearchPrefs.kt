package com.trixsearch.hasikit.util

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * v1.1.3: Global Search (BETA) preference — Advanced Settings toggle.
 *
 * When ON, Home search ALSO runs TDLib's SearchMessages over ALL chats the
 * account can see (not only the configured source channels), so the same video
 * name / string is found "all over Telegram". Results download into the
 * Library like any other video.
 *
 * The DataStore instance is the shared settingsDataStore declared in
 * SettingsScreen.kt ("hasikit_settings").
 */
object GlobalSearchPrefs {
    val KEY = booleanPreferencesKey("global_search_enabled")

    suspend fun isEnabled(context: Context): Boolean =
        context.settingsDataStore.data.map { it[KEY] ?: false }.first()

    suspend fun setEnabled(context: Context, enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY] = enabled }
    }
}
