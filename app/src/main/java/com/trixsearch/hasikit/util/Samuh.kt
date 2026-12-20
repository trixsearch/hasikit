package com.trixsearch.hasikit.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import android.content.Context
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * v1.1.15 — समूह ("Samuh") — the cluster feature.
 *
 * User rule: files whose whole name is the SAME except the episode number
 * (e.g. "Attack on titans 720p S01E01", "Attack on titans 720p S01E02", …)
 * collapse into ONE folder row ("Attack on titans 720p S01E01…") that shows how
 * many files it holds, so search results and feeds stay clean. "Attack on
 * titans 1080p S01E03" does NOT join the 720p folder — the entire remaining
 * name (quality token included) must match; ONLY the episode digits may vary.
 *
 * OFF by default; enabled per-user from Advanced Settings → Samuh.
 * Pure Kotlin grouping (no Android imports) so it is unit-testable on the JVM.
 */
object Samuh {

    /** S01E02 / S1E2 / E02 / EP02 / Episode 2 — the token whose digits may vary inside a cluster. */
    private val EPISODE_TOKEN = Regex(
        """(?i)\bS\d{1,2}[\s._-]*EP?(?:ISODE)?\d{1,4}\b|\bEP?(?:ISODE)?\s?\d{1,4}\b"""
    )

    private val SEPARATORS = Regex("[\\s._\\-]+")

    /**
     * Stable cluster key for a raw file name, or null when the name has no
     * episode marker (files without one never cluster). The key is the name
     * with the episode marker removed, lowercased and separator-normalized —
     * the season token ("S01") is preserved so S01 and S02 stay separate
     * folders, and ONLY the episode digits may vary inside one cluster:
     * "Attack.on.titans.720p.S01E02.mkv" → "attack on titans 720p s01" —
     * "…720p.S01E03" joins it, "…1080p.S01E03" and "…720p.S02E01" do not.
     */
    fun clusterKey(rawName: String): String? {
        val name = rawName.substringBeforeLast('.').trim()
        if (name.isEmpty()) return null
        val marker = EPISODE_TOKEN.find(name) ?: return null
        // Keep "S01" (season) when present; drop only the episode part.
        val season = Regex("""(?i)S\d{1,2}""").find(marker.value)?.value?.lowercase()
        val before = name.substringBefore(marker.value)
        val after = name.substringAfter(marker.value)
        val rebuilt = before + (season?.plus(" ") ?: "") + after
        val key = SEPARATORS.replace(rebuilt, " ").trim().replace(Regex("\\s{2,}"), " ").lowercase()
        return key.takeIf { it.isNotBlank() }
    }

    /** Folder display name: the first member's name with the episode digits cut ("… S01E…"). */
    fun folderDisplayName(rawName: String): String {
        val name = rawName.substringBeforeLast('.').trim()
        val marker = EPISODE_TOKEN.find(name) ?: return name
        val stem = marker.value.trimEnd { it.isDigit() } // "S01E02" → "S01E", "E04" → "E"
        val rebuilt = name.substringBefore(marker.value) + stem + "…" + name.substringAfter(marker.value)
        return rebuilt.trim()
    }

    /** One row of a Samuh-grouped list: a lone item, or a collapsed folder of ≥2 items. */
    sealed interface Entry<T> {
        data class Single<T>(val item: T) : Entry<T>
        data class Folder<T>(val key: String, val displayName: String, val items: List<T>) : Entry<T>
    }

    /**
     * Groups [items] (original order preserved) into Samuh entries. Only keys
     * with ≥2 members become folders; everything else stays a plain row.
     * Folder members are ordered naturally (S01E02 before S01E10).
     */
    fun <T> group(items: List<T>, nameOf: (T) -> String): List<Entry<T>> {
        if (items.size < 2) return items.map { Entry.Single(it) }
        val buckets = LinkedHashMap<String, MutableList<T>>()
        items.forEach { item ->
            val key = clusterKey(nameOf(item)) ?: return@forEach
            buckets.getOrPut(key) { mutableListOf() }.add(item)
        }
        val folderKeys = buckets.filterValues { it.size >= 2 }.keys
        val out = mutableListOf<Entry<T>>()
        val emitted = mutableSetOf<String>()
        items.forEach { item ->
            val key = clusterKey(nameOf(item))
            if (key == null || key !in folderKeys) {
                out += Entry.Single(item)
            } else if (key !in emitted) {
                emitted += key
                val members = buckets.getValue(key)
                    .sortedWith(compareBy(NaturalOrder) { nameOf(it) })
                val display = folderDisplayName(nameOf(members.first()))
                out += Entry.Folder(key, display, members)
            }
        }
        return out
    }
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
