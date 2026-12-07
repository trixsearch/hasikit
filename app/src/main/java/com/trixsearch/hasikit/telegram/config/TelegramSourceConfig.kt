package com.trixsearch.hasikit.telegram.config

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.trixsearch.hasikit.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TelegramSourceConfig"
private val Context.sourcesDataStore by preferencesDataStore(name = "hasikit_sources")
private val KEY_USER_SOURCES = stringPreferencesKey("user_sources")

/**
 * Represents a single Telegram content source.
 * identifier can be:
 *   - @username  (public channel/group)
 *   - -1001234567890  (numeric chat ID)
 *   - https://t.me/+xxxxxxxx  (private invite link)
 * inviteLink is optional — used as fallback when chatId resolution fails for private channels.
 */
data class TelegramSource(
    val identifier: String,
    val displayName: String,
    val isOfficial: Boolean = false,
    // Optional invite link — used as fallback for private channels the user already joined
    val inviteLink: String? = null
) {
    /** Normalised for SearchPublicChat — strips @ and https://t.me/ */
    val username: String
        get() = identifier
            .removePrefix("https://t.me/")
            .removePrefix("@")
            .trim()

    /** True if this is a numeric chat ID (negative supergroup ID) */
    val isChatId: Boolean
        get() = identifier.trimStart('-').all { it.isDigit() } && identifier.startsWith("-")

    /** True if this is a private invite link */
    val isInviteLink: Boolean
        get() = identifier.startsWith("https://t.me/+") || identifier.startsWith("t.me/+")
}

@Singleton
class TelegramSourceConfig @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val apiId: Int = BuildConfig.TELEGRAM_API_ID
    val apiHash: String = BuildConfig.TELEGRAM_API_HASH

    /**
     * Official sources bundled in the app — the single constants file for seed channels.
     * Users cannot delete these. This is the existing initialization path used by
     * HomeViewModel.loadAllSources()/autoRefresh, so seeding is idempotent by
     * construction (a static list — no duplicates on restart).
     *
     * Seed channels (verified):
     *  - -1001420355232 — "Test hasikit channel which is for testing purpose" (@testhasikit)
     *  - -1004421643973 — fallback title derived from the chat id; no username invented
     */
    val officialSources: List<TelegramSource> = buildList {
        add(
            TelegramSource(
                identifier = "@testhasikit",
                displayName = "Test hasikit channel which is for testing purpose",
                isOfficial = true
            )
        )
        add(
            TelegramSource(
                identifier = "-1001420355232",
                displayName = "Test hasikit channel which is for testing purpose",
                isOfficial = true,
                inviteLink = "https://t.me/+KxXHaRdAledkYjM9"
            )
        )
        add(
            TelegramSource(
                identifier = "-1004421643973",
                // Fallback title derived from the chat id — username is NOT known, so
                // none is invented. The real title resolves at runtime from TDLib chat data.
                displayName = "Channel -1004421643973",
                isOfficial = true
            )
        )
        // CI/env-configured source channel(s) (TELEGRAM_SOURCE_CHANNEL from local.properties /
        // GitHub environment secrets). Blank by default — nothing is added when unset.
        // Accepts a single identifier ("@channel" / "-1001234567890" / invite link) or a
        // comma-separated list of them. Identifiers already covered by the seeds above
        // (matched by username or chat id) are deduplicated.
        if (BuildConfig.TELEGRAM_SOURCE_CHANNEL.isNotBlank()) {
            BuildConfig.TELEGRAM_SOURCE_CHANNEL.split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { raw ->
                    // `this` is the list being built (buildList receiver) — dedupe
                    // against what has already been added.
                    val dupe = this.any { existing ->
                        existing.identifier == raw ||
                            (raw.startsWith("@") && existing.username == raw.removePrefix("@")) ||
                            (existing.isChatId && raw == existing.identifier)
                    }
                    if (!dupe) {
                        add(
                            TelegramSource(
                                identifier = raw,
                                displayName = raw,
                                isOfficial = true
                            )
                        )
                    }
                }
        }
    }

    /** User-added sources stored in DataStore (serialised as comma-separated "identifier|name" pairs) */
    val userSourcesFlow: Flow<List<TelegramSource>> = context.sourcesDataStore.data
        .map { prefs ->
            val raw = prefs[KEY_USER_SOURCES] ?: ""
            if (raw.isBlank()) emptyList()
            else raw.split(";;").mapNotNull { entry ->
                val parts = entry.split("|", limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank())
                    TelegramSource(identifier = parts[0], displayName = parts[1], isOfficial = false)
                else null
            }
        }

    suspend fun addUserSource(source: TelegramSource) {
        context.sourcesDataStore.edit { prefs ->
            val existing = prefs[KEY_USER_SOURCES] ?: ""
            val entries = if (existing.isBlank()) mutableListOf() else existing.split(";;").toMutableList()
            val newEntry = "${source.identifier}|${source.displayName}"
            if (!entries.contains(newEntry)) {
                entries.add(newEntry)
                prefs[KEY_USER_SOURCES] = entries.joinToString(";;")
                Log.d(TAG, "addUserSource: ${source.identifier}")
            }
        }
    }

    suspend fun removeUserSource(identifier: String) {
        context.sourcesDataStore.edit { prefs ->
            val existing = prefs[KEY_USER_SOURCES] ?: ""
            val entries = existing.split(";;").filter { entry ->
                !entry.startsWith("$identifier|")
            }
            prefs[KEY_USER_SOURCES] = entries.joinToString(";;")
            Log.d(TAG, "removeUserSource: $identifier")
        }
    }

    // Legacy compat — single source channel from BuildConfig
    val sourceChannel: String = BuildConfig.TELEGRAM_SOURCE_CHANNEL
    val sourceChannelUsername: String
        get() = sourceChannel.removePrefix("https://t.me/").removePrefix("@").trim()
}
