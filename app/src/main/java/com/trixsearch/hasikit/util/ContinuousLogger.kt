package com.trixsearch.hasikit.util

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val TAG = "ContinuousLogger"

/**
 * v1.1.9: MODULE 1 of the continuous logging + crash reporting system.
 *
 * A singleton rotating file logger:
 *  - writes to `filesDir/hasikit_logs/app_log_0.txt`
 *  - every write is dispatched to [Dispatchers.IO] (a single writer coroutine drains a
 *    Channel — ordering is preserved, callers never block, the main thread never touches disk)
 *  - rotation: when app_log_0.txt exceeds [MAX_FILE_BYTES] the files shift
 *    (0→1, 1→2, 2→3) and the oldest is deleted — max 3 files kept, newest content always
 *    in app_log_0.txt
 *  - every line carries a datetime stamp, so a crash report shows exactly WHEN each
 *    action/touch/function ran
 *
 * PROGUARD / R8 NOTE (important): release builds are minified. Stack traces captured in
 * these logs (including the [CRASH] ones written by the crash interceptor in HasikitApp)
 * refer to OBFUSCATED class names. To deobfuscate them, use the mapping.txt file that
 * R8 writes next to the release APK in every CI build
 * (app/build/outputs/mapping/release/mapping.txt) with
 * `retrace mapping.txt stacktrace.txt` (or the online retrace tool).
 */
object ContinuousLogger {

    /** Directory (inside filesDir) holding the rotating log files. */
    const val LOG_DIR_NAME = "hasikit_logs"
    /** Base names of the rotating files — app_log_0.txt is the newest. */
    const val FILE_BASE = "app_log_"
    const val FILE_EXT = ".txt"
    /** Rotation threshold — v1.1.9 spec: 2 MB per file. */
    const val MAX_FILE_BYTES = 2L * 1024 * 1024
    /** How many rotated files to keep (0 = active, 1..2 = older). */
    const val MAX_FILES = 3

    private const val LOG_CHANNEL_CAPACITY = 512

    @Volatile private var appContext: Context? = null
    private var initialized = false

    // Single writer — one coroutine on Dispatchers.IO drains this channel, so writes
    // are ordered and serialized (no interleaved half-lines), and callers never block.
    private val logQueue = Channel<String>(capacity = LOG_CHANNEL_CAPACITY)
    private val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Size-check throttle — stat()ing the file after EVERY line is wasteful. */
    private var linesSinceRotationCheck = 0

    /** Call once from Application.onCreate() before anything else. Idempotent. */
    fun init(context: Context) {
        if (initialized) {
            Log.d(TAG, "init skipped — already initialized")
            return
        }
        synchronized(this) {
            if (initialized) return
            initialized = true
            appContext = context.applicationContext
            runCatching { logDir(context).mkdirs() }
                .onFailure { Log.e(TAG, "could not create log dir: ${it.message}") }
            writerScope.launch {
                for (line in logQueue) {
                    runCatching { writeLine(line) }
                        .onFailure { Log.e(TAG, "write failed (fail-silent): ${it.message}") }
                }
            }
            Log.i(TAG, "ContinuousLogger initialized at ${logDir(context).absolutePath}")
            log(TAG, "─── ContinuousLogger started (app v${com.trixsearch.hasikit.BuildConfig.VERSION_NAME}) ───")
        }
    }

    /** True when [init] has run — guards callers that may run in unit tests. */
    val isInitialized: Boolean get() = initialized

    /**
     * Queue one log line. Cheap (a channel send) — safe to call from ANY thread,
     * including from inside the crash handler. Timestamped with wall-clock datetime.
     */
    fun log(tag: String, message: String) {
        val ctx = appContext
        if (!initialized || ctx == null) return
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$stamp $tag: $message"
        // trySend: if the queue is momentarily full the line is dropped (not worth
        // blocking any caller — the logger must never become the bottleneck).
        logQueue.trySend(line).isSuccess.also { /* fire and forget */ }
        // Also mirror to logcat so `adb logcat` still works during development.
        Log.d(tag.take(23), message.take(4000))
    }

    /** Direct synchronous write used ONLY by the crash interceptor (process is dying —
     *  waiting for the async writer is not guaranteed to flush in time). */
    fun writeSync(tag: String, message: String) {
        val ctx = appContext ?: return
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        runCatching { writeLine("$stamp $tag: $message") }
            .onFailure { Log.e(TAG, "sync write failed (fail-silent): ${it.message}") }
    }

    // ── File plumbing ──────────────────────────────────────────────────────────

    private fun logDir(context: Context): File =
        File(context.filesDir, LOG_DIR_NAME)

    private fun fileFor(context: Context, index: Int): File =
        File(logDir(context), "$FILE_BASE$index$FILE_EXT")

    /** The active log file — null before init. */
    fun activeFile(): File? = appContext?.let { fileFor(it, 0) }

    /** All existing log files (newest first), for zipping / size display. */
    fun logFiles(): List<File> {
        val ctx = appContext ?: return emptyList()
        return (0 until MAX_FILES).map { fileFor(ctx, it) }.filter { it.exists() }
    }

    /** Total bytes the logs currently occupy — shown in Storage Management. */
    fun logBytes(): Long = logFiles().sumOf { it.length() }

    private fun writeLine(line: String) {
        val ctx = appContext ?: return
        val file = fileFor(ctx, 0)
        // Append + flush on every line: crash-time writes must already be on disk.
        java.io.FileWriter(file, true).use { it.write(line + "\n") }

        // Rotation check (throttled — stat() once every ROTATION_CHECK_LINES lines).
        if (++linesSinceRotationCheck >= ROTATION_CHECK_LINES) {
            linesSinceRotationCheck = 0
            if (file.length() > MAX_FILE_BYTES) rotate(ctx)
        }
    }

    /**
     * Rotation — shift app_log_0.txt → app_log_1.txt → app_log_2.txt → (delete
     * app_log_3.txt), then a fresh empty app_log_0.txt starts. Max [MAX_FILES]
     * files survive; the oldest is dropped.
     */
    private fun rotate(context: Context) {
        // delete the oldest slot first (the one that would be shifted out)
        val oldest = fileFor(context, MAX_FILES - 1)
        if (oldest.exists()) {
            val deleted = oldest.delete()
            Log.i(TAG, "rotate: deleted oldest ${oldest.name} (ok=$deleted)")
        }
        // shift 1→2 then 0→1 (descending so we never overwrite before moving)
        for (i in MAX_FILES - 2 downTo 0) {
            val src = fileFor(context, i)
            if (src.exists()) {
                val dst = fileFor(context, i + 1)
                val moved = src.renameTo(dst)
                Log.i(TAG, "rotate: ${src.name} → ${dst.name} (ok=$moved)")
            }
        }
        // app_log_0 was renamed to app_log_1 — the next write recreates it.
    }

    /**
     * Zip every .txt in the log dir into a TIMESTAMPED archive in cacheDir — the
     * attachment the TDLib Sender (Module 4) ships to the developer.
     *
     * v1.1.12 (request: "on the time of generating logs its name should be with
     * timestamp so we know when a person sends the log and how much updated the
     * log is"): the name is `hasikitlogs<yyyyMMdd_HHmmss>.zip` (e.g.
     * hasikitlogs20261212_104230.zip) — the send time is now readable from the
     * filename itself, and two zips from the same second never collide.
     * Returns the zip file, or null when nothing to send / zipping failed.
     */
    fun zipLogs(): File? {
        val ctx = appContext ?: return null
        val files = logFiles()
        if (files.isEmpty()) {
            Log.w(TAG, "zipLogs: no log files exist")
            return null
        }
        return runCatching {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val zip = File(ctx.cacheDir, "hasikitlogs$stamp.zip")
            if (zip.exists()) zip.delete()
            ZipOutputStream(zip.outputStream().buffered()).use { out ->
                files.forEach { f ->
                    out.putNextEntry(ZipEntry(f.name))
                    f.inputStream().buffered().use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
            Log.i(TAG, "zipLogs: ${zip.name} (${zip.length()} bytes, ${files.size} files)")
            zip
        }.getOrNull()
    }

    /** Delete every log file + recreate the empty dir — the Storage Management button. */
    fun clearLogs() {
        val ctx = appContext ?: return
        runCatching {
            logDir(ctx).listFiles()?.forEach { it.delete() }
            logDir(ctx).mkdirs()
            Log.i(TAG, "logs cleared by user (Storage Management)")
        }.onFailure { Log.e(TAG, "clearLogs failed: ${it.message}") }
        log(TAG, "─── logs cleared by user ───")
    }

    private const val ROTATION_CHECK_LINES = 64
}
