package com.trixsearch.hasikit.player

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale

private const val TAG = "CastRelay"

/**
 * v1.1.13 — Chromecast relay (the VLC approach).
 *
 * A Chromecast receiver cannot open `file://` paths or `content://` SAF documents on
 * the phone — it can only fetch HTTP URLs. VLC solves exactly this with an embedded
 * local HTTP server ("LocalServerStreamer"): the app serves the local file over
 * HTTP on the Wi-Fi network and hands the Cast device that URL. Hasikit does the
 * same here — one tiny HTTP 1.1 server that:
 *
 *   - binds an ephemeral port on the phone's Wi-Fi address,
 *   - serves ONE registered media at a time (`/media.<ext>`),
 *   - supports Range requests (Chromecast seeks by asking for offsets),
 *   - serves plain files and content:// documents (a fresh ContentResolver stream
 *     per request — SAF streams are not seekable by themselves, so ranges are
 *     satisfied by skipping bytes).
 *
 * The server is started lazily and shut down when the last cast ends.
 */
class CastRelayServer(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var serveJob: Job? = null

    /** The single media served: either a plain file path or a content:// URI. */
    @Volatile private var mediaPath: String? = null
    @Volatile private var mediaExt: String = "mp4"
    @Volatile private var mediaMime: String = "video/mp4"

    val isServing: Boolean get() = serverSocket != null && mediaPath != null

    /** Bind + begin serving. Returns the LAN URL the Cast device should fetch. */
    fun start(path: String, ext: String): String? {
        val cleanPath = path.removePrefix("file://")
        val size = contentLength(cleanPath)
        if (size <= 0L) {
            Log.w(TAG, "relay start — media unreadable: $path")
            return null
        }
        mediaPath = cleanPath
        mediaExt = ext.ifBlank { "mp4" }
        mediaMime = mimeFor(mediaExt)
        stopServer()
        return try {
            val sock = ServerSocket(0, 4, InetAddress.getByName(lanAddress()))
            serverSocket = sock
            serveJob = scope.launch { serveLoop(sock) }
            val url = "http://${sock.inetAddress.hostAddress}:${sock.localPort}/media.$mediaExt"
            Log.d(TAG, "relay serving $url ← $cleanPath ($size bytes)")
            url
        } catch (e: Exception) {
            Log.e(TAG, "relay bind failed", e)
            null
        }
    }

    fun stop() {
        mediaPath = null
        stopServer()
    }

    private fun stopServer() {
        runCatching { serverSocket?.close() }
        serveJob?.cancel()
        serverSocket = null
    }

    // ── HTTP serving ─────────────────────────────────────────────────────────

    private suspend fun serveLoop(sock: ServerSocket) {
        while (!sock.isClosed) {
            val client = try { sock.accept() } catch (e: Exception) { break }
            scope.launch { handle(client) }
        }
    }

    private fun handle(client: Socket) {
        try {
            client.use { socket ->
                socket.soTimeout = 20_000
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                val request = readLine(input) ?: return
                if (!request.startsWith("GET ")) return
                // Drain headers (Range is the only one that matters).
                var rangeHeader: String? = null
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val lower = line.lowercase(Locale.US)
                    if (lower.startsWith("range:")) rangeHeader = line.substringAfter(':').trim()
                }
                val path = mediaPath ?: run { writeEmpty(output); return }
                val total = contentLength(path)
                if (total <= 0L) { writeEmpty(output); return }

                val range = parseRange(rangeHeader, total)
                val start = range?.first ?: 0L
                val end = (range?.second ?: (total - 1)).coerceAtMost(total - 1)
                val length = end - start + 1L

                val status = if (range != null) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                val headers = buildString {
                    append(status).append("\r\n")
                    append("Content-Type: $mediaMime\r\n")
                    append("Content-Length: $length\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    if (range != null) append("Content-Range: bytes $start-$end/$total\r\n")
                    append("Connection: close\r\n")
                    append("\r\n")
                }
                output.write(headers.toByteArray(Charsets.US_ASCII))
                if (request.contains("HEAD")) return
                streamRange(path, start, length, output)
                output.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "relay client failed: ${e.message}")
        } finally {
            runCatching { client.close() }
        }
    }

    private fun streamRange(path: String, start: Long, length: Long, output: OutputStream) {
        var remaining = length
        val buffer = ByteArray(64 * 1024)
        if (path.startsWith("content://")) {
            val uri = Uri.parse(path)
            val stream = context.contentResolver.openInputStream(uri) ?: return
            stream.use { input ->
                var toSkip = start
                while (toSkip > 0) {
                    val skipped = input.skip(toSkip)
                    if (skipped <= 0) break
                    toSkip -= skipped
                }
                while (remaining > 0) {
                    val want = buffer.size.toLong().coerceAtMost(remaining).toInt()
                    val read = input.read(buffer, 0, want)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    remaining -= read
                }
            }
        } else {
            File(path).inputStream().use { input ->
                input.skip(start)
                while (remaining > 0) {
                    val want = buffer.size.toLong().coerceAtMost(remaining).toInt()
                    val read = input.read(buffer, 0, want)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }
    }

    private fun contentLength(path: String): Long = runCatching {
        if (path.startsWith("content://")) {
            val uri = Uri.parse(path)
            // Fast path: SAF documents carry their size in OpenableColumns.SIZE.
            val quick = quickSizeOrNull(uri)
            if (quick != null && quick > 0L) return@runCatching quick
            // Slow fallback: count the bytes through the stream.
            var total = 0L
            context.contentResolver.openInputStream(uri)?.use { s ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val r = s.read(buf)
                    if (r <= 0) break
                    total += r
                }
            }
            total
        } else {
            val f = File(path)
            if (f.isFile) f.length() else 0L
        }
    }.getOrDefault(0L)

    private fun quickSizeOrNull(uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
            if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) cursor.getLong(idx) else null
        }
    }.getOrNull()

    private fun writeEmpty(output: OutputStream) {
        runCatching {
            output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
            output.flush()
        }
    }

    private fun readLine(input: InputStream): String? {
        val bytes = ArrayList<Byte>(64)
        while (true) {
            val b = input.read()
            if (b < 0) return if (bytes.isEmpty()) null else decode(bytes)
            if (b == '\n'.code) {
                if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.removeAt(bytes.size - 1)
                return decode(bytes)
            }
            bytes.add(b.toByte())
        }
    }

    private fun decode(bytes: List<Byte>): String = String(bytes.toByteArray(), Charsets.US_ASCII)

    /** "bytes=100-200" | "bytes=100-" | "bytes=-500" → (start, end). */
    private fun parseRange(header: String?, total: Long): Pair<Long, Long>? {
        if (header == null || !header.startsWith("bytes=")) return null
        val spec = header.removePrefix("bytes=")
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()
        return when {
            startStr.isEmpty() -> {
                // suffix range: last N bytes
                val suffix = endStr.toLongOrNull() ?: return null
                val start = (total - suffix).coerceAtLeast(0)
                start to total - 1
            }
            else -> {
                val start = startStr.toLongOrNull() ?: return null
                val end = if (endStr.isEmpty()) total - 1 else (endStr.toLongOrNull() ?: total - 1)
                start to end
            }
        }
    }

    private fun mimeFor(ext: String): String = when (ext.lowercase(Locale.US)) {
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "3gp" -> "video/3gpp"
        "avi" -> "video/x-msvideo"
        else -> "video/mp4"
    }

    /** The phone's Wi-Fi IPv4 — the address the Cast device can reach. */
    private fun lanAddress(): String {
        try {
            NetworkInterface.getNetworkInterfaces().toList().forEach { nic ->
                if (nic.isUp && !nic.isLoopback) {
                    nic.inetAddresses.toList().firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress }
                        ?.let { return it.hostAddress }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "lanAddress failed: ${e.message}")
        }
        return "0.0.0.0"
    }
}
