package com.trixsearch.hasikit.util

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * v1.1.16 — IMDb poster art for movie/series folders.
 *
 * User spec: the collapsed folder for a movie (e.g. every "Pushpa 2019" variant)
 * shows the poster image taken from the IMDb link in the nearby channel info
 * text. This fetcher resolves an IMDb URL → the title page's og:image poster.
 *
 *  - memory-cached by IMDb id (never re-fetched in a session)
 *  - 6 s timeout, plain HTTP GET with a browser UA, no API keys
 *  - ANY failure returns null — callers fall back to the Telegram thumbnail,
 *    which is exactly the graceful degradation VLC-style imports use
 */
object ImdbPoster {
    private const val TAG = "ImdbPoster"
    private const val TIMEOUT_MS = 6_000L
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    // v1.1.17 CRITICAL FIX (log-proven crash-loop, 2026-12-28 16:56–16:57):
    // ConcurrentHashMap REJECTS null values — `cache[id] = poster` threw NPE the
    // first time IMDb had no poster (log: "poster for tt33044571 → null"), and
    // because the failure was never cached the app crash-looped on EVERY home
    // render. Optional wraps the null so misses are cached too (negative cache).
    private val cache = ConcurrentHashMap<String, Optional<String>>()
    private val OG_IMAGE = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""")
    private val IMDB_ID = Regex("""/(?:title|video)/?(tt\d{6,10})""", RegexOption.IGNORE_CASE)

    /** "https://www.imdb.com/title/tt9389990/" → "tt9389990"; null when not IMDb. */
    fun imdbId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return IMDB_ID.find(url)?.groupValues?.get(1)?.lowercase()
    }

    /**
     * Poster image URL for an IMDb page, or null (never throws). Cached per id.
     */
    suspend fun fetchPoster(imdbUrl: String?): String? = withContext(Dispatchers.IO) {
        val id = imdbId(imdbUrl) ?: return@withContext null
        cache[id]?.let { return@withContext it.orElse(null) }
        val poster = runCatching {
            withTimeout(TIMEOUT_MS) {
                val url = java.net.URL("https://www.imdb.com/title/$id/")
                val conn = url.openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = TIMEOUT_MS.toInt()
                conn.readTimeout = TIMEOUT_MS.toInt()
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", UA)
                conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                try {
                    if (conn.responseCode !in 200..299) return@withTimeout null
                    val html = conn.inputStream.bufferedReader().use { it.readText() }
                    OG_IMAGE.find(html)?.groupValues?.get(1)?.takeIf { it.startsWith("http") }
                } finally {
                    conn.disconnect()
                }
            }
        }.getOrNull()
        Log.d(TAG, "poster for $id → ${poster?.take(60)}")
        cache[id] = Optional.ofNullable(poster)
        poster
    }
}
