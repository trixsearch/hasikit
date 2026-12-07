package com.trixsearch.hasikit.telegram.streaming

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.telegram.service.TdlibPriorities
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

private const val TAG = "TdlibStreamDS"

/** How long open()/read() may wait for TDLib to allocate the file / deliver bytes. */
private const val OPEN_TIMEOUT_MS = 25_000L
private const val READ_TIMEOUT_MS = 30_000L

/**
 * Media3 DataSource over TDLib offset downloads (Sprint item 1 — W1/W7 fix).
 *
 * MediaItem URI form: `tdlib-stream://<fileId>?ext=<extension>` (ext is optional,
 * used by HasikitPlayer only for MIME hints).
 *
 *  - open(DataSpec): GetFile for total size; if the file is already fully downloaded,
 *    plain reads; else DownloadFile(fileId, PLAYBACK priority, offset=position,
 *    limit=WINDOW) — a new request with different offset cancels the previous partial
 *    download, which makes seeks O(1) instead of "wait for linear download".
 *  - read(): serve bytes that are already on disk (decided by WindowMath); when the
 *    read head outruns the downloaded prefix, block on UpdateFile events until the
 *    window extends (or timeout → IOException → ExoPlayer retry/visibility).
 *  - close(): CancelDownloadFile so abandoned sessions stop consuming bandwidth.
 *
 * The growing-file/EOF failure mode of the old FileDataSource path is gone because
 * ExoPlayer no longer reads past the byte range TDLib has actually delivered.
 * Documents (MessageDocument) are streamable through the same path — TDLib serves
 * any offset of any file (W7 fix).
 */
@UnstableApi
class TdlibStreamDataSource(
    private val clientService: TelegramClientService
) : DataSource {

    companion object {
        const val SCHEME = "tdlib-stream"

        /** Builds the URI handed to ExoPlayer for a Telegram file. */
        fun uriFor(fileId: Long, extension: String?): String {
            val ext = extension?.trim()?.removePrefix(".")?.takeIf { it.isNotBlank() }
            return if (ext == null) "$SCHEME://$fileId" else "$SCHEME://$fileId?ext=$ext"
        }

        /** Extracts the TDLib fileId from a tdlib-stream:// URI. */
        fun fileIdFromUri(uri: Uri): Int? =
            uri.host?.toLongOrNull()?.toInt()
    }

    private var fileId: Int = 0
    private var fileSize: Long = C.LENGTH_UNSET.toLong()
    private var position: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var randomAccessFile: RandomAccessFile? = null
    private var currentLocalPath: String? = null
    private var opened = false

    // Transfer listener registry — DataSpec stats plumbing, no-op for our purposes.
    private val transferListeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners.add(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val parsedFileId = fileIdFromUri(uri)
            ?: throw IOException("TdlibStreamDataSource: cannot parse fileId from $uri")
        fileId = parsedFileId
        position = dataSpec.position
        opened = true
        Log.d(TAG, "open fileId=$fileId position=$position")

        // Current state — GetFile also seeds the service's fileStates cache.
        val file = runBlocking { clientService.getFile(fileId) }
            ?: throw IOException("TdlibStreamDataSource: GetFile failed / TDLib not ready for fileId=$fileId")
        fileSize = if (file.size > 0) file.size else file.expectedSize
        var local = WindowMath.LocalFileState.fromTdApi(file.local)

        if (!local.completed) {
            // Request the playback window at the read position. PLAYBACK priority (32)
            // preempts thumbnail/profile downloads (W2 fix).
            requestWindow(position)

            // Wait until at least one byte at `position` is on disk (path allocated
            // and prefix covers the position), or the file completes, or timeout.
            val ready = runBlocking {
                clientService.awaitFileState(fileId, OPEN_TIMEOUT_MS) { f ->
                    val l = f.local
                    l.isDownloadingCompleted ||
                        (l.path.isNotBlank() && WindowMath.servableBytes(
                            position, 1L, WindowMath.LocalFileState.fromTdApi(l)
                        ) > 0)
                }
            } ?: run {
                Log.w(TAG, "open timeout fileId=$fileId position=$position")
                throw IOException("TdlibStreamDataSource: timed out waiting for bytes at offset=$position fileId=$fileId")
            }
            local = WindowMath.LocalFileState.fromTdApi(ready.local)
        }

        currentLocalPath = local.path.takeIf { it.isNotBlank() }
        val pathFile = currentLocalPath?.let(::File)
        if (pathFile == null || !pathFile.exists()) {
            throw IOException("TdlibStreamDataSource: TDLib path missing/invalid: '${local.path}'")
        }
        randomAccessFile = RandomAccessFile(pathFile, "r").also { it.seek(position) }

        val remaining = WindowMath.bytesRemaining(position, fileSize)
        bytesRemaining = remaining ?: C.LENGTH_UNSET.toLong()
        Log.d(
            TAG, "open ok fileId=$fileId position=$position size=$fileSize " +
                "remaining=$remaining completed=${local.completed}"
        )
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val raf = randomAccessFile ?: throw IOException("TdlibStreamDataSource: not open")

        var toRead = length.toLong()
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            toRead = minOf(toRead, bytesRemaining)
        }
        if (toRead == 0L) return C.RESULT_END_OF_INPUT

        var local = currentState()

        // Ensure a window covers the read position; re-request when the read head
        // ran into the window edge (or seeked elsewhere / window was replaced).
        if (WindowMath.needsNewWindow(position, local)) {
            Log.d(TAG, "read — re-requesting window at=$position fileId=$fileId")
            requestWindow(position)
            local = runBlocking {
                clientService.awaitFileState(fileId, READ_TIMEOUT_MS) { f ->
                    WindowMath.servableBytes(
                        position, toRead, WindowMath.LocalFileState.fromTdApi(f.local)
                    ) > 0
                }?.let { WindowMath.LocalFileState.fromTdApi(it.local) }
            } ?: run {
                Log.w(TAG, "read window timeout position=$position fileId=$fileId")
                throw IOException("TdlibStreamDataSource: timed out waiting for bytes at=$position fileId=$fileId")
            }
        }

        // Serve whatever is available right now — partial bytes keep playback
        // progressive instead of stalling for the full requested length.
        var serve = WindowMath.servableBytes(position, toRead, local)
        if (serve <= 0L) {
            local = runBlocking {
                clientService.awaitFileState(fileId, READ_TIMEOUT_MS) { f ->
                    WindowMath.servableBytes(
                        position, toRead, WindowMath.LocalFileState.fromTdApi(f.local)
                    ) > 0
                }?.let { WindowMath.LocalFileState.fromTdApi(it.local) }
            } ?: run {
                Log.w(TAG, "read timeout position=$position fileId=$fileId wanted=$toRead")
                throw IOException("TdlibStreamDataSource: timed out waiting for $toRead bytes at=$position fileId=$fileId")
            }
            serve = WindowMath.servableBytes(position, toRead, local)
            if (serve <= 0L) {
                throw IOException("TdlibStreamDataSource: no bytes became available at=$position fileId=$fileId")
            }
        }

        // The TDLib local path can change (e.g. file replaced on completion) — reopen if so.
        if (local.path.isNotBlank() && currentLocalPath != null && local.path != currentLocalPath) {
            val newFile = File(local.path)
            if (newFile.exists()) {
                Log.d(TAG, "read — TDLib path changed ${currentLocalPath} → ${local.path}, reopening")
                try { raf.close() } catch (_: IOException) {}
                randomAccessFile = RandomAccessFile(newFile, "r").also { it.seek(position) }
                currentLocalPath = local.path
            }
        }

        val rafNow = randomAccessFile ?: throw IOException("TdlibStreamDataSource: not open")
        val readNow = serve.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val read = rafNow.read(buffer, offset, readNow)
        if (read < 0) return C.RESULT_END_OF_INPUT
        position += read
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read
            if (bytesRemaining <= 0L) return C.RESULT_END_OF_INPUT
        }
        return read
    }

    override fun getUri(): Uri? =
        if (opened) Uri.parse("$SCHEME://$fileId") else null

    override fun close() {
        val raf = randomAccessFile
        randomAccessFile = null
        currentLocalPath = null
        try {
            raf?.close()
        } catch (_: IOException) {
        }
        if (opened) {
            // Cache hygiene (W2): stop the partial download so an abandoned session
            // stops consuming bandwidth. Fully-completed files are left alone.
            val completed = clientService.getFileState(fileId)?.local?.isDownloadingCompleted == true
            if (!completed) {
                clientService.send(TdApi.CancelDownloadFile(fileId, false)) { }
            }
            Log.d(TAG, "close fileId=$fileId cancelledDownload=${!completed}")
        }
        opened = false
    }

    /** Issues a TDLib DownloadFile window request at [at] with PLAYBACK priority. */
    private fun requestWindow(at: Long) {
        val request = WindowMath.requestFor(at)
        runBlocking {
            clientService.send(TdApi.DownloadFile(
                fileId, TdlibPriorities.PLAYBACK, request.offset, request.limit, false
            )) { /* state arrives via UpdateFile events */ }
        }
    }

    private fun currentState(): WindowMath.LocalFileState {
        val f = clientService.getFileState(fileId)
        val local = f?.local ?: TdApi.LocalFile()
        return WindowMath.LocalFileState.fromTdApi(local)
    }
}
