package com.trixsearch.hasikit.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavController
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.util.ContinuousLogger
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.LogSender
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

private const val TAG = "LogsScreen"

/**
 * v1.1.12 (Metrolist log parity — request: "see how Metrolist is taking logs in
 * the app, and if we are lacking anyhow to take logs implement it properly"):
 * the in-app LOG VIEWER. Hasikit already HAD the 5-module logging system
 * (continuous rotating files + crash interception + startup prompt + bot sender);
 * what was missing was the on-device management surface Metrolist gives:
 *
 *   - browse every rotating log file with size + last-modified,
 *   - open any file IN THE APP (scrollable viewer, newest lines first),
 *   - share the timestamped zip anywhere (FileProvider),
 *   - send the zip to the maintainer bot (@hasikit_m_bot) from here,
 *   - clear the logs.
 *
 * Entry: Settings → Advanced → Logs.
 */
@HiltViewModel
class LogsViewModel @Inject constructor(
    // v1.1.12 (DRY): the SAME TelegramClientService the MaintainerChatScreen uses.
    private val telegramClientService: TelegramClientService
) : ViewModel() {
    /** Observe the shared sender state for toasts. */
    val sendState: StateFlow<LogSender.SendState> get() = LogSender.state

    fun sendToMaintainer(context: Context) =
        LogSender.sendLogsAsync(context, telegramClientService)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(
    navController: NavController,
    viewModel: LogsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    var logFiles by remember { mutableStateOf(ContinuousLogger.logFiles()) }
    var viewing by remember { mutableStateOf<File?>(null) }
    var viewContent by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val sendState by viewModel.sendState.collectAsState()
    val scope = rememberCoroutineScope()
    // Resolved in the composable body — t() cannot be called from the click lambda's
    // non-composable helper NOR from the LaunchedEffect coroutine body
    // (the MaintainerChatScreen pattern).
    val emptyText = t("logs_empty")
    val failText = t("logs_sent_failed")
    val sentOkText = t("logs_sent_ok")
    val clearedText = t("logs_cleared_toast")

    fun refresh() { logFiles = ContinuousLogger.logFiles() }

    // Toast feedback for the bot-send lifecycle (kept tiny — no dialogs).
    androidx.compose.runtime.LaunchedEffect(sendState) {
        when (val s = sendState) {
            is LogSender.SendState.Sent -> {
                Toast.makeText(context, sentOkText, Toast.LENGTH_SHORT).show()
                LogSender.resetState()
            }
            is LogSender.SendState.Failed -> {
                Toast.makeText(context, failText.replace("%1", s.reason), Toast.LENGTH_LONG).show()
                LogSender.resetState()
            }
            else -> Unit
        }
    }

    fun openViewer(file: File) {
        // v1.1.12 (best practice): the tail read runs on Dispatchers.IO — never on
        // the main thread (a 2 MB read would jank the tap).
        viewing = file
        viewContent = ""
        scope.launch {
            val tail = withContext(Dispatchers.IO) { fileTail(file) }
            if (viewing == file) viewContent = tail
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("settings_logs"), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── Overview + actions ─────────────────────────────────────────────
            // v1.1.20: the group under the "Logs" top bar no longer repeats
            // "Logs" — it manages them.
            item {
                SettingsGroup(t("logs_manage"), Icons.Default.Description) {
                    ListItem(
                        headlineContent = { Text(t("logs_total_row").replace(
                            "%1", logFiles.size.toString()
                        ).replace("%2", Formatters.formatBytes(ContinuousLogger.logBytes())), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(t("logs_rotation_hint"), style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    // Share the timestamped zip anywhere (apps/files/bluetooth…).
                    ListItem(
                        headlineContent = { Text(t("logs_share_zip"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(t("logs_share_zip_hint"), style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.IosShare, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable {
                            Haptics.tap()
                            // t() is composable-only — resolve the texts HERE, hand
                            // them to the non-composable share helper (the same
                            // pattern MaintainerChatScreen uses for its toasts).
                            shareLogZip(context, emptyText, failText) { err ->
                                Toast.makeText(context, failText.replace("%1", err), Toast.LENGTH_SHORT).show()
                            }
                            refresh()
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    // Send to the maintainer bot via TDLib (Module 4).
                    ListItem(
                        headlineContent = { Text(t("logs_send_bot"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(t("logs_send_bot_hint"), style = MaterialTheme.typography.bodySmall) },
                        leadingContent = {
                            if (sendState is LogSender.SendState.Sending) {
                                com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.AutoMirrored.Filled.Send, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        modifier = Modifier.clickable {
                            Haptics.tap()
                            viewModel.sendToMaintainer(context)
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = { Text(t("logs_clear"), fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.error) },
                        supportingContent = { Text(t("logs_clear_hint"), style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.clickable { Haptics.tap(); confirmClear = true }
                    )
                }
            }

            // ── The rotating log files ──────────────────────────────────────────
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t("log_files_header"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
            if (logFiles.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                        Text(t("logs_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                items(logFiles, key = { it.name }) { file ->
                    ListItem(
                        headlineContent = { Text(file.name, fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                "${Formatters.formatBytes(file.length())} · ${SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US).format(Date(file.lastModified()))}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.clickable { Haptics.tap(); openViewer(file) }
                    )
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    // ── In-app file viewer dialog (Metrolist parity: view logs in the app) ─────
    viewing?.let { file ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            icon = { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(file.name, fontSize = 16.sp) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        t("logs_viewer_newest_first"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        viewContent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
            },
            confirmButton = { TextButton(onClick = { viewing = null }) { Text(t("got_it")) } }
        )
    }

    // ── Clear confirmation ──────────────────────────────────────────────────────
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            icon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(t("logs_clear_confirm_title"), fontWeight = FontWeight.Bold) },
            text = { Text(t("logs_clear_confirm_body")) },
            confirmButton = {
                Button(onClick = {
                    ContinuousLogger.clearLogs()
                    refresh()
                    confirmClear = false
                    Toast.makeText(context, clearedText, Toast.LENGTH_SHORT).show()
                }) { Text(t("logs_clear")) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

/** Newest ~64 KB of a log file as text (newest lines at the TOP for fast triage). */
private fun fileTail(file: File): String {
    // Read fresh at each open; bounded so it stays light.
    return runCatching {
        val bytes = file.readBytes()
        val window = if (bytes.size > MAX_VIEW_BYTES) {
            bytes.copyOfRange(bytes.size - MAX_VIEW_BYTES, bytes.size)
        } else bytes
        val text = window.decodeToString()
        // Drop a possible half-line at the cut, then newest-first.
        val lines = text.split('\n').toMutableList()
        if (bytes.size > MAX_VIEW_BYTES && lines.isNotEmpty()) { lines.removeAt(0) }
        lines.filter { it.isNotBlank() }.asReversed().joinToString("\n")
    }.getOrDefault("")
}

private const val MAX_VIEW_BYTES = 64 * 1024

/** Share the timestamped log zip via the app FileProvider (ACTION_SEND).
 * Texts arrive as parameters — resolved in composable scope by the caller
 * (t() is composable-only; this helper is not).
 * [onError] receives the failure reason already caught here. */
private fun shareLogZip(
    context: Context,
    emptyText: String,
    failText: String,
    onError: (String) -> Unit
) {
    val zip = ContinuousLogger.zipLogs() ?: run {
        Toast.makeText(context, emptyText, Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zip)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, zip.name))
        ContinuousLogger.log(TAG, "log zip shared manually: ${zip.name}")
        // The shared copy lives in cacheDir until the system hands it over — clean it
        // up after a minute so cacheDir never accumulates old zips.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            runCatching { if (zip.exists()) zip.delete() }
        }, 60_000L)
    }.onFailure {
        ContinuousLogger.log(TAG, "log zip share failed: ${it.message}")
        onError(it.message ?: "share error")
    }
}
