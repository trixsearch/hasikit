package com.trixsearch.hasikit.update

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.trixsearch.hasikit.BuildConfig
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.delay

/**
 * v1.1.3 in-app update dialog (Metrolist reference):
 *  - downloads the APK to the PUBLIC Downloads folder via the system
 *    DownloadManager (visible in the Files/Downloads app — not the hidden
 *    app-specific dir where the old flow "vanished")
 *  - if the APK is already in Downloads for this version it will NOT
 *    re-download — the button becomes "Install"
 *  - install runs through a PackageInstaller session; failures show the REAL
 *    reason (including the "install unknown apps" permission case)
 *  - after a successful install the leftover APK is auto-deleted from the
 *    Downloads folder (UpdateInstallReceiver on MY_PACKAGE_REPLACED)
 *  - release notes render as clean text (raw markdown artifacts stripped)
 */
@Composable
fun UpdateDialog(
    update: AppUpdate,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val manager = remember { UpdateApkManager(context) }
    val checker = remember { AppUpdateChecker(context) }

    var downloadId by remember { mutableStateOf<Long?>(null) }
    var installSession by remember { mutableStateOf<Int?>(null) }
    var installError by remember { mutableStateOf<String?>(null) }
    var installing by remember { mutableStateOf(false) }
    var alreadyDownloaded by remember { mutableStateOf(manager.isAlreadyDownloaded(update.versionName)) }
    var status by remember { mutableStateOf<DownloadState>(DownloadState.Idle) }

    // Observe PackageInstaller session results (real failure reasons)
    val brokerResults by UpdateInstallBroker.results.collectAsState()
    LaunchedEffect(installSession, brokerResults) {
        val sid = installSession
        if (sid != null && brokerResults.containsKey(sid)) {
            val err = brokerResults[sid]
            installing = false
            installError = err
        }
    }

    // Poll the system DownloadManager for progress + completion
    LaunchedEffect(downloadId) {
        val id = downloadId ?: return@LaunchedEffect
        while (true) {
            val poll = manager.pollDownload(id)
            if (poll.done) {
                if (poll.failed) status = DownloadState.Failed(poll.reason ?: "network error")
                else {
                    status = DownloadState.Finished
                    alreadyDownloaded = manager.isAlreadyDownloaded(update.versionName)
                }
                break
            }
            status = DownloadState.Running(poll.fraction)
            delay(800)
        }
    }

    fun doInstall() {
        val file = manager.apkFile(update.versionName)
        if (!file.exists()) {
            alreadyDownloaded = false
            status = DownloadState.Idle
            return
        }
        if (!manager.canRequestInstalls()) {
            installError = "permission"
            return
        }
        installing = true
        installError = null
        installSession = manager.installApk(file)
        if (installSession == -1) installing = false
    }

    fun primaryAction() {
        when {
            installing -> Unit
            status is DownloadState.Running -> Unit
            status is DownloadState.Finished || alreadyDownloaded -> doInstall()
            status is DownloadState.Failed -> startDownload(update, context, manager) { downloadId = it; status = DownloadState.Running(0f) }
            else -> startDownload(update, context, manager) { downloadId = it; status = DownloadState.Running(0f) }
        }
    }

    // v1.1.15 (Metrolist one-tap — "just clicking in update will automatically
    // update the app and close and open the updated app automatically"): when the
    // download completes the install starts BY ITSELF; no second button press.
    // PackageInstaller replaces the package (the OS closes the app) and the
    // receiver relaunches the updated build — UpdateInstallReceiver.
    LaunchedEffect(status) {
        if (status is DownloadState.Finished && !installing) doInstall()
    }

    AlertDialog(
        onDismissRequest = { if (!update.isForce && !installing) onDismiss() },
        icon = { Icon(Icons.Default.Update, null, tint = MaterialTheme.colorScheme.primary) },
        title = {
            Text(
                if (update.isForce) t("update_required") else t("update_available"),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("update_released").replace("%1", update.versionName))
                if (update.isForce) {
                    Text(
                        t("update_force_reason"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (!update.notes.isNullOrBlank()) {
                    Text(
                        renderNotes(update.notes ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .heightIn(max = 160.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
                when (val st = status) {
                    is DownloadState.Running -> {
                        Spacer(Modifier.height(4.dp))
                        // v1.1.4: LinearWavy — the pixel wavy progress (request)
                        com.trixsearch.hasikit.ui.components.LinearWavyProgressIndicator(
                            progress = { st.fraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            t("downloading_percent").replace("%1", (st.fraction * 100).toInt().toString()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    is DownloadState.Failed -> {
                        Text(
                            t("download_failed"),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    is DownloadState.Finished, DownloadState.Idle -> {
                        if (alreadyDownloaded) {
                            Text(
                                t("already_downloaded_hint"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                // Install feedback
                if (installing) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        CurvyLoaderSmall()
                        Spacer(Modifier.width(8.dp))
                        Text(
                            t("installing"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                installError?.let { err ->
                    if (err == "permission") {
                        Text(
                            t("install_permission_needed"),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = { manager.openInstallPermissionSettings() }) {
                            Text(t("allow_installs"))
                        }
                    } else {
                        Text(
                            t("install_failed").replace("%1", err),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            // v1.1.15 (Metrolist one-tap): ONE "Update" button does everything —
            // download → auto-install → the app relaunches on the new version.
            // The old Download/Install two-step (the "update now or later" dance)
            // is gone.
            when {
                installing -> Text(t("installing"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                status is DownloadState.Running -> Text(
                    t("downloading_percent").replace("%1", ((status as DownloadState.Running).fraction * 100).toInt().toString()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                status is DownloadState.Failed -> Button(onClick = { primaryAction() }) { Text(t("retry")) }
                else -> Button(onClick = { primaryAction() }) { Text(t("update_action")) }
            }
        },
        dismissButton = {
            if (!update.isForce && status !is DownloadState.Running && !installing) {
                TextButton(onClick = {
                    checker.markSkipped(update.versionName)
                    onDismiss()
                }) { Text(t("later")) }
            }
        }
    )
}

/**
 * v1.1.5: M3-ANIMATED "already on the latest version" popup (request: "also if
 * there is no update, when the app is already updated … make some m3 animation
 * with a popup that you are already using the latest version"). Shown by the
 * Settings → About "Check for updates" row when the feed finds nothing newer:
 * a springy check badge + the wavy progress strip from the m3 loading-indicator
 * spec, all in the active theme colors.
 */
@Composable
fun UpToDateDialog(onDismiss: () -> Unit) {
    // Springy badge entrance — scale 0 → 1 with a bouncy overshoot (M3 expressive motion)
    val badgeScale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "uptodateBadgeScale"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .scale(badgeScale),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
            }
        },
        title = { Text(t("uptodate_title"), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                com.trixsearch.hasikit.ui.components.LinearWavyProgressIndicator(
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    t("uptodate_body").replace("%1", BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = { onDismiss() }) { Text(t("got_it")) }
        }
    )
}

/** Starts the public-Downloads download (shared helper). */
private fun startDownload(
    update: AppUpdate,
    context: android.content.Context,
    manager: UpdateApkManager,
    onStarted: (Long) -> Unit
) {
    if (update.apkUrl.isNullOrBlank()) {
        // No APK asset attached to the release — open the release page instead.
        val open = android.content.Intent(
            android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("https://github.com/trixsearch/hasikit/releases/latest")
        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(open) }
        return
    }
    onStarted(manager.startDownload(update))
}

@Composable
private fun CurvyLoaderSmall() {
    com.trixsearch.hasikit.ui.components.CurvyLoader(
        modifier = Modifier.size(18.dp),
        strokeWidth = 2.dp
    )
}

/** Renders release notes with markdown noise stripped (bold markers, asterisk bullets). */
private fun renderNotes(raw: String): String {
    val cleaned = raw
        .replace("**", "")
        .replace("\r", "")
        .split("\n")
        .map { line ->
            line.trim()
                .removePrefix("- ")
                .removePrefix("• ")
                .trim()
        }
        .filter { it.isNotBlank() }
        .map { "• $it" }
    return cleaned.take(24).joinToString("\n")
}

private sealed interface DownloadState {
    data object Idle : DownloadState
    data class Running(val fraction: Float) : DownloadState
    data object Finished : DownloadState
    data class Failed(val reason: String) : DownloadState
}
