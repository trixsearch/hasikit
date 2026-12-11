package com.trixsearch.hasikit.update

import android.content.Context
import android.os.Build
import android.util.Log
import com.trixsearch.hasikit.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "AppUpdateChecker"

/**
 * Available update from the public GitHub Releases feed (Metrolist-style versioning,
 * PDF request):
 *  - patch/minor bump within the same major (1.0 → 1.1) → SOFT prompt, dismissible
 *  - major bump (1.x → 2.x) → FORCED update, dialog cannot be dismissed
 */
data class AppUpdate(
    val versionName: String,
    val notes: String?,
    val apkUrl: String?,
    val isForce: Boolean
)

/**
 * Checks the latest GitHub Release of the public repo against BuildConfig.VERSION_NAME.
 * Uses the Android-provided org.json + HttpURLConnection — no extra dependency.
 */
class AppUpdateChecker(private val context: Context) {

    /** Cached "don't ask again for this version" flag (soft updates only). */
    private val prefs by lazy {
        context.getSharedPreferences("hasikit_update", Context.MODE_PRIVATE)
    }

    // ── v1.1.7: update-check THROTTLING (issue #15 pt.10) ───────────────────────
    // Request: "Updates should be checked about 12 times a day, and when clicked to
    // check for update" — the check runs every 2 hours (12/day) while the app is
    // open, immediately on a new calendar day, and ALWAYS on an explicit tap of
    // the Updates row in Settings. The LATEST-release feed is what is compared
    // against, so a user on 1.1.7 jumps straight to 1.1.9 when it exists — never
    // forced through intermediate versions (the update logic itself is unchanged).

    /** Marks that a check just ran (epoch millis + epoch day). */
    fun markCheckedNow() {
        prefs.edit()
            .putLong(KEY_LAST_CHECK_AT, System.currentTimeMillis())
            .putLong(KEY_LAST_CHECK_DAY, todayEpochDay())
            .apply()
    }

    /** The epoch day the last check ran on, or null if never. */
    fun lastCheckDay(): Long = prefs.getLong(KEY_LAST_CHECK_DAY, -1L)

    /**
     * v1.1.12 (Metrolist parity): the LAST SUCCESSFUL CHECK timestamp (epoch ms),
     * shown on the Updates screen as "Last checked: …". -1 = never checked.
     */
    fun lastCheckAt(): Long = prefs.getLong(KEY_LAST_CHECK_AT, -1L)

    /** True when the calendar day changed since the last check (day-change rule). */
    fun isDayChanged(): Boolean {
        val last = lastCheckDay()
        return last == -1L || last != todayEpochDay()
    }

    /**
     * v1.1.7: due when the 2-hour interval elapsed OR the calendar day changed
     * (whichever comes first) — ≈12 checks a day as requested.
     */
    fun isCheckDue(): Boolean {
        val lastAt = prefs.getLong(KEY_LAST_CHECK_AT, -1L)
        if (lastAt <= 0L) return true
        val intervalElapsed = System.currentTimeMillis() - lastAt >= CHECK_INTERVAL_MS
        return intervalElapsed || isDayChanged()
    }

    private fun todayEpochDay(): Long = System.currentTimeMillis() / 86_400_000L

    suspend fun checkForUpdate(): AppUpdate? = withContext(Dispatchers.IO) {
        try {
            val conn = URL(BuildConfig.UPDATE_FEED_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            if (code != 200) {
                Log.w(TAG, "update feed HTTP $code — treating as no update")
                return@withContext null
            }
            val body = conn.inputStream.use { input ->
                val buffer = ByteArrayOutputStream()
                input.copyTo(buffer)
                buffer.toString("UTF-8")
            }
            conn.disconnect()

            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "")
            if (tagName.isBlank()) return@withContext null
            val remoteVersion = normalizeVersion(tagName)

            val currentVersion = normalizeVersion(BuildConfig.VERSION_NAME)
            val cmp = compareVersions(currentVersion, remoteVersion)
            if (cmp >= 0) {
                Log.d(TAG, "up to date: current=${BuildConfig.VERSION_NAME} remote=$remoteVersion")
                return@withContext null
            }

            // Force update when the major version differs (1.x → 2.x per the request).
            val isForce = remoteVersion[0] > currentVersion[0]
            if (!isForce && isSkipped(remoteVersion.joinToString("."))) {
                Log.d(TAG, "update $remoteVersion was skipped by the user — staying quiet")
                return@withContext null
            }

            // Device-aware APK pick: this device's ABIs first (e.g. arm64-v8a →
            // the 27 MB APK), then any other asset, then universal as last resort.
            val apkUrl = json.optJSONArray("assets")?.let { assets ->
                val apks = (0 until assets.length()).mapNotNull { i ->
                    assets.optJSONObject(i)?.takeIf {
                        it.optString("name", "").endsWith(".apk", ignoreCase = true)
                    }
                }
                if (apks.isEmpty()) return@let null
                val deviceAbis = (Build.SUPPORTED_ABIS ?: emptyArray()).toList()
                val chosen = apks.firstOrNull { asset ->
                    val name = asset.optString("name")
                    deviceAbis.any { abi -> name.contains(abi) }
                } ?: apks.firstOrNull { it.optString("name").contains("universal") }
                    ?: apks.first()
                chosen.optString("browser_download_url")
            }

            AppUpdate(
                versionName = remoteVersion.joinToString("."),
                notes = json.optString("body", "").ifBlank { null },
                apkUrl = apkUrl,
                isForce = isForce
            )
        } catch (e: Exception) {
            Log.w(TAG, "update check failed: ${e.message}")
            null
        }
    }

    /**
     * v1.1.7 (issue #15 pt.20): latest-release info for the Settings → Updates
     * changelog row (Metrolist-style "What's new"). Returns (version, notes) of the
     * CURRENT latest release regardless of whether the app is up to date.
     */
    suspend fun fetchLatestReleaseInfo(): Pair<String, String>? = withContext(Dispatchers.IO) {
        try {
            val conn = URL(BuildConfig.UPDATE_FEED_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) return@withContext null
            val body = conn.inputStream.use { input ->
                val buffer = ByteArrayOutputStream()
                input.copyTo(buffer)
                buffer.toString("UTF-8")
            }
            conn.disconnect()
            val json = JSONObject(body)
            val version = json.optString("tag_name", "").removePrefix("v")
            val notes = json.optString("body", "")
            if (version.isBlank()) null else version to notes
        } catch (e: Exception) {
            Log.w(TAG, "fetchLatestReleaseInfo failed: ${e.message}")
            null
        }
    }

    /**
     * v1.1.8 (issue #17): the WHOLE release history for the Updates screen —
     * Metrolist's changelog "show changes over all the versions". Returns
     * (version, notes) for each published release, newest first. Public endpoint,
     * no auth, no rate-limit drama for a public repo.
     */
    suspend fun fetchAllReleases(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        try {
            val conn = URL(RELEASES_FEED_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) return@withContext emptyList()
            val body = conn.inputStream.use { input ->
                val buffer = ByteArrayOutputStream()
                input.copyTo(buffer)
                buffer.toString("UTF-8")
            }
            conn.disconnect()
            val arr = org.json.JSONArray(body)
            val out = ArrayList<Pair<String, String>>(arr.length())
            for (i in 0 until arr.length()) {
                val rel = arr.optJSONObject(i) ?: continue
                if (rel.optBoolean("draft", false) || rel.optBoolean("prerelease", false)) continue
                val version = rel.optString("tag_name", "").removePrefix("v")
                if (version.isBlank()) continue
                out.add(version to rel.optString("body", ""))
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "fetchAllReleases failed: ${e.message}")
            emptyList()
        }
    }

    fun markSkipped(version: String) {
        prefs.edit().putString(KEY_SKIPPED, version).apply()
    }

    private fun isSkipped(version: String): Boolean =
        prefs.getString(KEY_SKIPPED, null) == version

    companion object {
        private const val KEY_SKIPPED = "skipped_version"
        private const val KEY_LAST_CHECK_DAY = "last_check_day"
        // v1.1.7 (issue #15 pt.10): 2-hour interval → ~12 automatic checks a day
        private const val KEY_LAST_CHECK_AT = "last_check_at"
        private const val CHECK_INTERVAL_MS = 2L * 60 * 60 * 1000L
        // v1.1.8 (issue #17): the whole-release-history feed for the all-versions
        // changelog (Metrolist-style) in the dedicated Updates screen
        private const val RELEASES_FEED_URL =
            "https://api.github.com/repos/trixsearch/hasikit/releases?per_page=30"

        /** "v1.1.0" / "1.1" / "1.1-beta" → [1, 1, 0]. */
        fun normalizeVersion(raw: String): IntArray {
            val digits = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .split('.')
                .mapNotNull { it.toIntOrNull() }
            return intOf(digits.getOrNull(0), digits.getOrNull(1), digits.getOrNull(2))
        }

        private fun intOf(a: Int?, b: Int?, c: Int?): IntArray =
            intArrayOf(a ?: 0, b ?: 0, c ?: 0)

        /** Negative → left is older; zero → equal; positive → left is newer. */
        fun compareVersions(a: IntArray, b: IntArray): Int {
            for (i in 0 until 3) {
                if (a[i] != b[i]) return a[i] - b[i]
            }
            return 0
        }
    }
}
