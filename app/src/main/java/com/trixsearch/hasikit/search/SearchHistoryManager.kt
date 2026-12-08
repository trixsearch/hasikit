package com.trixsearch.hasikit.search

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SearchHistory"
private const val SEP = "\u0000"

private val Context.searchHistoryDataStore by preferencesDataStore(name = "hasikit_search")

/**
 * v1.1.2: persisted search history + adjustable size.
 *
 * Request: "search history should be there … in advance settings person can increase
 * search history from default 3 up to 25". Queries are stored (most recent first) with
 * a cap of 25; the Home search bar shows the first `limit` entries (default 3,
 * adjustable 3..25 in Advanced Settings). Separated with NUL so any user query text is
 * safe to store verbatim.
 */
@Singleton
class SearchHistoryManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /** Maximum number of stored queries (upper bound of the setting). */
    val maxEntries: Int get() = MAX_STORED

    /** Stored queries, most recent first (up to MAX_STORED entries regardless of limit). */
    val history: Flow<List<String>> = context.searchHistoryDataStore.data
        .map { prefs -> (prefs[KEY_RECENT_QUERIES] ?: "").split(SEP).filter { it.isNotBlank() } }

    /** How many of the stored queries the search bar shows — default 3, range 3..25. */
    val limit: Flow<Int> = context.searchHistoryDataStore.data
        .map { prefs -> (prefs[limitKey] ?: DEFAULT_LIMIT).coerceIn(MIN_LIMIT, MAX_STORED) }

    /** Adds [query] to the front, de-duplicated, capped at MAX_STORED entries. */
    suspend fun add(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        context.searchHistoryDataStore.edit { prefs ->
            val existing = (prefs[KEY_RECENT_QUERIES] ?: "").split(SEP).filter { it.isNotBlank() }
            val updated = (listOf(q) + existing.filter { it != q }).take(MAX_STORED)
            prefs[KEY_RECENT_QUERIES] = updated.joinToString(SEP)
        }
        Log.d(TAG, "history add '$q' (size now capped at $MAX_STORED)")
    }

    /** Removes one query from the stored list. */
    suspend fun remove(query: String) {
        context.searchHistoryDataStore.edit { prefs ->
            val existing = (prefs[KEY_RECENT_QUERIES] ?: "").split(SEP).filter { it.isNotBlank() }
            prefs[KEY_RECENT_QUERIES] = existing.filterNot { it == query }.joinToString(SEP)
        }
    }

    suspend fun clear() {
        context.searchHistoryDataStore.edit { it[KEY_RECENT_QUERIES] = "" }
        Log.d(TAG, "history cleared")
    }

    /** Sets how many entries the search bar displays (3..25). */
    suspend fun setLimit(limit: Int) {
        context.searchHistoryDataStore.edit { prefs ->
            prefs[limitKey] = limit.coerceIn(MIN_LIMIT, MAX_STORED)
        }
        Log.d(TAG, "display limit set to $limit")
    }

    companion object {
        const val DEFAULT_LIMIT = 3
        const val MIN_LIMIT = 3
        const val MAX_STORED = 25
        private val KEY_RECENT_QUERIES = stringPreferencesKey("recent_queries")
        /** Public so the Advanced Settings slider can persist the display limit directly. */
        val limitKey = intPreferencesKey("search_history_limit")
    }
}
