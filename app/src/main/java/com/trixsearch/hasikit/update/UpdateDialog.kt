package com.trixsearch.hasikit.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay

/**
 * In-app update dialog (PDF request, Metrolist-style):
 *  - soft update (1.x → 1.y): "Version X is available — download now / later"
 *  - forced update (major bump 1.x → 2.x): the dialog cannot be dismissed
 *  - downloads the APK with the system DownloadManager and launches the
 *    installer intent (REQUEST_INSTALL_PACKAGES permission is declared).
 */
@Composable
fun UpdateDialog(
    update: AppUpdate,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val checker = remember { AppUpdateChecker(context) }
    var downloadId by remember { mutableStateOf<Long?>(null) }
    var downloadStatus by remember { mutableStateOf<DownloadStatus>(DownloadStatus.Idle) }
    var downloadManager by remember { mutableStateOf<DownloadManager?>(null) }

    // Poll the system DownloadManager for progress + completion while a download is active.
    LaunchedEffect(downloadId) {
        val id = downloadId ?: return@LaunchedEffect
        val manager = downloadManager ?: return@LaunchedEffect
        while (true) {
            val query = DownloadManager.Query().setFilterById(id)
            val cursor: Cursor = manager.query(query)
            if (cursor.moveToFirst()) {
                val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                when (status) {
                    DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> {
                        val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        val done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        if (total > 0) {
                            downloadStatus = DownloadStatus.Running(done.toFloat() / total)
                        }
                    }
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        downloadStatus = DownloadStatus.Finished
                        break
                    }
                    DownloadManager.STATUS_FAILED -> {
                        downloadStatus = DownloadStatus.Failed
                        break
                    }
                }
            }
            cursor.close()
            delay(1000)
        }
    }

    fun startDownload() {
        val url = update.apkUrl
        if (url.isNullOrBlank()) {
            // No APK asset attached to the release — open the release page instead.
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/trixsearch/hasikit/releases/latest")))
            return
        }
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        downloadManager = manager
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle("Hasikit ${update.versionName} update")
            .setDescription("Downloading update APK")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "hasikit-${update.versionName}.apk")
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        downloadId = manager.enqueue(request)
        downloadStatus = DownloadStatus.Running(0f)
    }

    // Install intent once the APK has landed.
    LaunchedEffect(downloadStatus) {
        if (downloadStatus is DownloadStatus.Finished) {
            val id = downloadId ?: return@LaunchedEffect
            val manager = downloadManager ?: return@LaunchedEffect
            val file = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?.let { java.io.File(it, "hasikit-${update.versionName}.apk") }
            if (file != null && file.exists()) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                    putExtra(Intent.EXTRA_RETURN_RESULT, true)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(install)
                // Keep the dialog: user may cancel the installer and retry.
                if (!update.isForce) onDismiss()
            } else {
                // DownloadManager reports success but file is gone — surface an error state.
                downloadStatus = DownloadStatus.Failed
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!update.isForce) onDismiss() },
        icon = { Icon(Icons.Default.Update, null, tint = MaterialTheme.colorScheme.primary) },
        title = {
            Text(
                if (update.isForce) "Update Required" else "Update Available",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Version ${update.versionName} of Hasikit has been released.")
                if (update.isForce) {
                    Text(
                        "This update replaces an older app generation (2.x). You need to download and install it to keep using the app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (!update.notes.isNullOrBlank()) {
                    Text(
                        update.notes.take(600),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .heightIn(max = 160.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
                when (val st = downloadStatus) {
                    is DownloadStatus.Running -> {
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { st.fraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Downloading… ${(st.fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    is DownloadStatus.Failed -> {
                        Text(
                            "Download failed — check your connection and try again.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (downloadStatus) {
                is DownloadStatus.Running -> {
                    // Download in flight — nothing to press.
                    Text("Downloading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is DownloadStatus.Finished -> {
                    Button(onClick = { startDownload() }) { Text("Download again") }
                }
                else -> Button(onClick = { startDownload() }) { Text(if (downloadStatus is DownloadStatus.Failed) "Retry" else "Download Now") }
            }
        },
        dismissButton = {
            if (!update.isForce && downloadStatus !is DownloadStatus.Running) {
                TextButton(onClick = {
                    checker.markSkipped(update.versionName)
                    onDismiss()
                }) { Text("Later") }
            }
        }
    )
}

private sealed interface DownloadStatus {
    data object Idle : DownloadStatus
    data class Running(val fraction: Float) : DownloadStatus
    data object Finished : DownloadStatus
    data object Failed : DownloadStatus
}
