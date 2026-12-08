package com.trixsearch.hasikit

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

private const val TAG = "HasikitApp"

@HiltAndroidApp
// Implement Configuration.Provider so WorkManager uses HiltWorkerFactory for DI injection
class HasikitApp : Application(), Configuration.Provider {

    @Inject lateinit var telegramClientService: TelegramClientService
    // HiltWorkerFactory — required for @HiltWorker injection in DownloadWorker
    @Inject lateinit var workerFactory: HiltWorkerFactory

    // Provide WorkManager configuration with Hilt's worker factory
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Application started — packageName=$packageName")
        Log.d(TAG, "Android SDK=${android.os.Build.VERSION.SDK_INT} device=${android.os.Build.MODEL}")
        // v1.1.5: whole-app touch vibration — the haptics engine caches the Vibrator
        // and mirrors the enabled/level prefs (निम्न/मध्यम/उच्च/अति-उच्च) from DataStore.
        com.trixsearch.hasikit.util.Haptics.initialize(this)
        logBuildConfig()
        logStorageInfo()
        // v1.1.3 updater cleanup: delete update APKs left in the public Downloads
        // folder from PREVIOUS versions (if the running build is already newer, the
        // APK was installed — "if installed will be deleted from download place").
        runCatching { com.trixsearch.hasikit.update.UpdateApkManager.cleanupStaleApks(this) }
            .onFailure { Log.w(TAG, "update APK cleanup failed: ${it.message}") }
        telegramClientService.initClient()
    }

    private fun logBuildConfig() {
        Log.i(TAG, "API_ID=${BuildConfig.TELEGRAM_API_ID}")
        Log.i(TAG, "API_HASH_PRESENT=${BuildConfig.TELEGRAM_API_HASH.isNotBlank()}")
    }

    private fun logStorageInfo() {
        try {
            val moviesDir = getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)
            Log.d(TAG, "Downloads dir: $moviesDir exists=${moviesDir?.exists()}")
            val cache = cacheDir
            Log.d(TAG, "Cache dir: $cache exists=${cache.exists()}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to log storage info", e)
        }
    }
}
