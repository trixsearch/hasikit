package com.trixsearch.hasikit.download

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "DownloadGate"

/**
 * v1.1.2: sequential-by-default download queue.
 *
 * Request: "first a file will download then only second starts" by default, with an
 * Advanced Settings switch for parallel downloads. Previously every download ran its
 * own WorkManager job simultaneously, which (a) showed cards overlapping in Library
 * and (b) split the bandwidth across files (1 file = 4 MB/s, 2 files = 8 MB/s total —
 * i.e. each file was individually capped). Sequential mode serialises all transfers
 * on one fair Mutex, so the ACTIVE file gets the whole connection budget and runs as
 * fast as the network allows.
 */
@Singleton
class DownloadGate @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val queueMutex = Mutex()

    /** DataStore key — shared with the Advanced Settings toggle (default: sequential). */
    val isParallelEnabled = kotlinx.coroutines.flow.flow {
        context.settingsDataStore.data.collect { prefs ->
            emit(prefs[KEY_PARALLEL_DOWNLOADS] ?: false)
        }
    }

    /**
     * Runs [block] inside a download slot. Sequential mode: one transfer at a time
     * (the mutex is fair — FIFO waiters, so queue order is preserved). Parallel mode:
     * no gate at all. The mode is read fresh per acquisition so toggling the setting
     * applies to subsequently scheduled downloads immediately.
     */
    suspend fun <T> withDownloadSlot(block: suspend () -> T): T {
        val parallel = context.settingsDataStore.data.first()[KEY_PARALLEL_DOWNLOADS] ?: false
        if (parallel) {
            Log.d(TAG, "parallel mode — transfer starts ungated")
            return block()
        }
        return queueMutex.withLock {
            Log.d(TAG, "sequential mode — slot acquired")
            block()
        }
    }

    companion object {
        val KEY_PARALLEL_DOWNLOADS = booleanPreferencesKey("parallel_downloads")
    }
}
