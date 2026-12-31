package com.trixsearch.hasikit

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.util.ContinuousLogger
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

private const val TAG = "HasikitApp"

/**
 * v1.1.9: SharedPreferences file + key for the pending-crash flag.
 * Written by the crash interceptor below, read by the startup crash prompt in
 * MainActivity (Module 3).
 */
const val CRASH_PREFS = "hasikit_crash"
const val KEY_HAS_PENDING_CRASH = "has_pending_crash"

@HiltAndroidApp
// Implement Configuration.Provider so WorkManager uses HiltWorkerFactory for DI injection
class HasikitApp : Application(), Configuration.Provider,
    coil.ImageLoaderFactory {

    @Inject lateinit var telegramClientService: TelegramClientService
    // HiltWorkerFactory — required for @HiltWorker injection in DownloadWorker
    @Inject lateinit var workerFactory: HiltWorkerFactory

    /**
     * v1.1.21 (request: "the app lags a lot on low-end phones — learn how
     * Metrolist handles it"): a dedicated Coil ImageLoader tuned like theirs —
     * 25% of the app heap for the DECODED-bitmap memory cache and a bounded
     * disk cache. The default loader shares a tiny global cache and re-decodes
     * posters constantly while scrolling, which is the biggest jank source on
     * low-RAM devices. Crossfade stays off for lists (cheaper first frame).
     */
    override fun newImageLoader(): coil.ImageLoader =
        coil.ImageLoader.Builder(this)
            .memoryCache {
                // Coil 2.7: 25% of the app heap for decoded bitmaps (Metrolist's ratio).
                coil.memory.MemoryCache.Builder(this)
                    .maxSizeBytes((Runtime.getRuntime().maxMemory() / 4L).toInt())
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()

    // Provide WorkManager configuration with Hilt's worker factory
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // ── MODULE 1: the continuous rotating logger — FIRST, so every later line
        // (including the crash interceptor below) lands in the log file.
        ContinuousLogger.init(this)
        ContinuousLogger.log(TAG, "Application started — packageName=$packageName SDK=${android.os.Build.VERSION.SDK_INT} device=${android.os.Build.MODEL}")
        installCrashInterceptor()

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

    /**
     * ── MODULE 2: GLOBAL CRASH INTERCEPTOR ─────────────────────────────────────
     *
     * A major reality check on crashes: you CANNOT reliably send a network request
     * (like TDLib) at the exact moment the app is crashing — the Android OS kills the
     * process far too quickly. The correct pattern (implemented here):
     *   catch the crash → save the logcat + StackTrace to a LOCAL file → send it via
     *   TDLib the NEXT time the app opens (Module 3 prompt + Module 4 sender).
     *
     * Safety rules honoured:
     *  - the whole handler is wrapped in try/catch and FAILS SILENTLY — a failing
     *    logger must never cause an infinite crash loop.
     *  - the exception is ALWAYS passed on to the default handler at the end, so the
     *    app closes properly and Android's own crash processing still runs.
     *
     * PROGUARD / R8 NOTE: release builds are minified — the [CRASH] stack traces in
     * the log files reference obfuscated names. Deobfuscate them with the mapping.txt
     * R8 emits next to every release APK (`retrace mapping.txt stacktrace.txt`).
     */
    private fun installCrashInterceptor() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                // 1. The exact StackTrace, written with the [CRASH] tag.
                val stackTrace = Log.getStackTraceString(throwable)
                ContinuousLogger.writeSync(
                    "[CRASH]",
                    "Uncaught exception on thread '${thread.name}': ${throwable.javaClass.name}: ${throwable.message}"
                )
                ContinuousLogger.writeSync("[CRASH]", "----- stack trace -----")
                stackTrace.lineSequence().filter { it.isNotBlank() }.forEach {
                    ContinuousLogger.writeSync("[CRASH]", it)
                }
                // 2. A tail of the logcat — the OS/system context around the crash.
                //    (Best effort — logcat read can fail on some devices; never fatal.)
                runCatching {
                    val logcat = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "200")).inputStream.bufferedReader().readText()
                    ContinuousLogger.writeSync("[CRASH]", "----- logcat tail -----")
                    logcat.lines().filter { it.isNotBlank() }.takeLast(120).forEach { line ->
                        ContinuousLogger.writeSync("[CRASH]", line.take(500))
                    }
                }
                // 3. Flag the crash for the startup prompt (Module 3).
                getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_HAS_PENDING_CRASH, true)
                    .commit() // synchronous — the process is about to die
                Log.e(TAG, "crash intercepted and persisted; handing over to default handler")
            } catch (t: Throwable) {
                // FAIL SILENTLY — never loop on a broken logger.
                Log.e(TAG, "crash interceptor itself failed (fail-silent): ${t.message}")
            } finally {
                // 4. Pass the exception to the default handler so the app closes properly.
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
        ContinuousLogger.log(TAG, "crash interceptor installed")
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
