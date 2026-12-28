package com.trixsearch.hasikit.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Log
import com.trixsearch.hasikit.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileInputStream

private const val TAG = "UpdateApkManager"

/**
 * v1.1.3 Metrolist-style in-app updater plumbing:
 *
 *  - APKs download into the PUBLIC Downloads folder
 *    (Environment.DIRECTORY_DOWNLOADS — visible to the user, not the hidden
 *    app-specific dir the old updater used, where the installer often failed
 *    and the file "vanished").
 *  - Once downloaded, the file is REUSED — pressing the button again installs
 *    instead of re-downloading ("if once downloaded, it will not download again").
 *  - Install runs through a PackageInstaller session, so failures surface the
 *    REAL reason ("if not installed show proper error why not installed") —
 *    including the "install unknown apps" permission case.
 *  - After a successful install (app replaced with the new version) the
 *    leftover APK is DELETED from Downloads ("if installed will be deleted
 *    from download place") — UpdateInstallReceiver listens for
 *    ACTION_MY_PACKAGE_REPLACED.
 */
object UpdateInstallBroker {
    /** sessionId → error message (null = success / pending-user-action handled). */
    private val _results = MutableStateFlow<Map<Int, String?>>(emptyMap())
    val results: StateFlow<Map<Int, String?>> = _results.asStateFlow()

    fun report(sessionId: Int, error: String?) {
        _results.value = _results.value + (sessionId to error)
    }

    fun consume(sessionId: Int): String? = _results.value[sessionId]
}

class UpdateApkManager(private val context: Context) {

    /** APK file name in the public Downloads folder. */
    fun apkFile(version: String): File =
        File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Hasikit-v$version.apk"
        )

    /** Already downloaded (and plausible size) — install instead of re-downloading. */
    fun isAlreadyDownloaded(version: String): Boolean {
        val f = apkFile(version)
        return f.exists() && f.length() > MIN_APK_BYTES
    }

    /**
     * Enqueues the APK into the system DownloadManager, saving to the PUBLIC
     * Downloads folder; polls progress while the caller keeps collecting.
     * Returns the download id.
     */
    fun startDownload(update: AppUpdate): Long {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(update.apkUrl))
            .setTitle("Hasikit ${update.versionName}")
            .setDescription("Hasikit update APK")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                "Hasikit-v${update.versionName}.apk"
            )
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        val id = manager.enqueue(request)
        Log.i(TAG, "download enqueued id=$id → Downloads/Hasikit-v${update.versionName}.apk")
        return id
    }

    /** Progress poll — returns (fraction, done, failed, reason). */
    fun pollDownload(id: Long): DownloadPoll {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val cursor: Cursor = manager.query(DownloadManager.Query().setFilterById(id))
        var result = DownloadPoll(0f, done = false, failed = false, reason = null)
        if (cursor.moveToFirst()) {
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            when (status) {
                DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> {
                    val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    if (total > 0) result = DownloadPoll(done.toFloat() / total, done = false, failed = false, reason = null)
                }
                DownloadManager.STATUS_SUCCESSFUL -> result = DownloadPoll(1f, done = true, failed = false, reason = null)
                DownloadManager.STATUS_FAILED -> {
                    val reasonCode = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    result = DownloadPoll(0f, done = true, failed = true, reason = "DownloadManager error #$reasonCode")
                }
                else -> Unit
            }
        }
        cursor.close()
        return result
    }

    /** True when Android lets this app request package installs at all. */
    fun canRequestInstalls(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Opens the "install unknown apps" settings page for THIS app. */
    fun openInstallPermissionSettings() {
        runCatching {
            context.startActivity(
                Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
    }

    /**
     * Installs the APK via a PackageInstaller session (Metrolist pattern).
     * STATUS_PENDING_USER_ACTION launches the system confirm prompt;
     * failures land in UpdateInstallBroker with the real message.
     * Returns the session id (or -1 on immediate failure).
     *
     * v1.1.18 (request: "when Metrolist app downloads it automatically installs,
     * rather than give a pop up to install"): on Android 12+ the session asks for
     * NO user action — a self-update signed with the SAME key installs silently
     * (Metrolist's exact approach). Older Androids keep the one-tap confirm.
     */
    fun installApk(file: File): Int {
        return try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Silent self-update: the OS skips the install prompt when the
                // new APK matches the installed signature (always true here —
                // every release is signed with the stable upload key).
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                FileInputStream(file).use { input ->
                    session.openWrite("hasikit-update", 0, file.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                val intent = Intent(ACTION_INSTALL_RESULT).setPackage(context.packageName)
                // FLAG_MUTABLE: the system installer fills in the status extras.
                val pending = android.app.PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
            }
            Log.i(TAG, "install session $sessionId committed for ${file.name}")
            sessionId
        } catch (e: Exception) {
            Log.e(TAG, "installApk failed", e)
            UpdateInstallBroker.report(-1, e.message ?: "PackageInstaller error")
            -1
        }
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.trixsearch.hasikit.UPDATE_INSTALL_RESULT"
        private const val MIN_APK_BYTES = 2_000_000L

        /**
         * Delete leftover update APKs whose version is NOT newer than the running
         * build — called on startup and after MY_PACKAGE_REPLACED
         * ("if installed, will be deleted from download place").
         */
        fun cleanupStaleApks(context: Context) {
            runCatching {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val current = AppUpdateChecker.normalizeVersion(BuildConfig.VERSION_NAME)
                dir.listFiles()?.filter { it.name.startsWith("Hasikit-v") && it.name.endsWith(".apk") }
                    ?.forEach { f ->
                        val version = f.name
                            .removePrefix("Hasikit-v")
                            .removeSuffix(".apk")
                        val v = AppUpdateChecker.normalizeVersion(version)
                        if (AppUpdateChecker.compareVersions(current, v) >= 0) {
                            if (f.delete()) Log.i(TAG, "cleanup: deleted ${f.name}")
                        }
                    }
            }
        }
    }
}

data class DownloadPoll(
    val fraction: Float,
    val done: Boolean,
    val failed: Boolean,
    val reason: String?
)

/**
 * Receives PackageInstaller session statuses (the real failure reasons) and the
 * MY_PACKAGE_REPLACED broadcast (install finished → delete the APK).
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Log.i(TAG, "app replaced — cleaning stale update APKs and relaunching")
            UpdateApkManager.cleanupStaleApks(context)
            relaunchApp(context)
            return
        }
        if (intent.action == UpdateApkManager.ACTION_INSTALL_RESULT) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    }
                    if (confirm != null) {
                        runCatching {
                            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(confirm)
                            Log.i(TAG, "install confirm prompt launched (session $sessionId)")
                        }
                        UpdateInstallBroker.report(sessionId, null)
                    } else {
                        UpdateInstallBroker.report(sessionId, "Installer did not provide a confirm prompt")
                    }
                }
                // v1.1.15 (Metrolist parity): relaunch the app right after a
                // successful in-app install — the user asked for "close and open
                // the updated app automatically".
                PackageInstaller.STATUS_SUCCESS -> {
                    UpdateInstallBroker.report(sessionId, null)
                    relaunchApp(context)
                }
                else -> UpdateInstallBroker.report(sessionId, message ?: "Install failed (status $status)")
            }
        }
    }

    /**
     * v1.1.15: relaunch the app on its new version — fires after
     * MY_PACKAGE_REPLACED and after a successful PackageInstaller session
     * ("close and open the updated app automatically").
     */
    private fun relaunchApp(context: Context) {
        runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            context.startActivity(launch)
            Log.i(TAG, "relaunching updated app")
        }.onFailure { Log.w(TAG, "relaunch failed: ${it.message}") }
    }
}
