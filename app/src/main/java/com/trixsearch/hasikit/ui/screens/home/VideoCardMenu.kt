package com.trixsearch.hasikit.ui.screens.home

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.trixsearch.hasikit.ui.components.CurvyLoader
import com.trixsearch.hasikit.domain.model.DownloadState
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.util.t
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import java.io.File

/**
 * Long-press video menu (PDF request: "make it better") — a smooth draggable
 * bottom sheet instead of the old dialog. Carries the video metadata header
 * (duration + size — the PDF noted duration was missing) and every action:
 * play, info, रक्षणम् (Save For Later), download, share, forward via
 * Telegram, copy link, save to gallery, open in another app.
 *
 * v1.1.6: "Add to Favorites" and "Add to Watch Later" both did the same thing
 * (put the video into the Library Saved tab) — they are now ONE single option
 * with the EXACT title "रक्षणम् (Save For Later)" (request: "they both are doing
 * same thing just putting the video into saved in library to just do one option
 * as ' रक्षणम् (Save For Later) ' put the exact same title"). The saved state is the
 * UNION of the old favorites + watch_later rows so nothing a user previously
 * saved is lost.
 *
 * v1.1.7 (issue #15 pt.7): the menu ends with "Open in" — if a video won't play
 * in the in-app player it can be handed to any installed video app (VLC, MX
 * Player…) with one tap instead of being stuck.
 */
const val SAVE_FOR_LATER_TITLE = "रक्षणम् (Save For Later)"

// v1.1.18: Speed Dial pin action titles (Metrolist parity).
const val PIN_SPEED_DIAL_TITLE = "स्पीड डायल में पिन करें (Pin)"
const val UNPIN_SPEED_DIAL_TITLE = "स्पीड डायल से हटाएँ (Unpin)"
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoActionsSheet(
    video: Video,
    isSaved: Boolean,
    downloadState: DownloadState?,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onInfo: () -> Unit,
    onToggleSaved: () -> Unit,
    onDownload: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    // v1.1.5: STOP — cancels an in-flight transfer without touching files
    onStopDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
    onForward: () -> Unit,
    onSaveToGallery: () -> Unit
) {
    val context = LocalContext.current
    // v1.1.18 (Metrolist Speed Dial parity): the pin state is SELF-CONTAINED —
    // the sheet reads the store directly, so every card that opens this sheet
    // (home, gallery, folder) gets the pin action without param threading (DRY).
    val pinScope = androidx.compose.runtime.rememberCoroutineScope()
    val pinnedIds by com.trixsearch.hasikit.util.SpeedDialStore.flow(context)
        .collectAsState(initial = emptySet())
    val isPinnedToSpeedDial = video.id in pinnedIds
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            // Title + metadata (duration + file size — PDF requested both in the menu)
            Text(
                video.title.ifBlank { video.fileName },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (video.duration > 0L) Text(
                    Formatters.formatTime(video.duration),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (video.size > 0L) Text(
                    Formatters.formatBytes(video.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (video.sourceLabel.isNotBlank()) Text(
                    video.sourceLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            SheetAction(Icons.Default.PlayCircle, "Play") { onDismiss(); onPlay() }
            SheetAction(Icons.Default.Info, "View Info (channel info above this file)") { onDismiss(); onInfo() }
            // v1.1.18 (Metrolist Speed Dial parity): pin to the Home quick row.
            SheetAction(
                if (isPinnedToSpeedDial) Icons.Default.PushPin else Icons.Outlined.PushPin,
                if (isPinnedToSpeedDial) UNPIN_SPEED_DIAL_TITLE else PIN_SPEED_DIAL_TITLE
            ) {
                onDismiss()
                pinScope.launch { com.trixsearch.hasikit.util.SpeedDialStore.toggle(context, video.id) }
            }
            // v1.1.6: ONE action — रक्षणम् (Save For Later). Same title in both states
            // (request: "put the exact same title"); only the bookmark icon flips filled/outline.
            SheetAction(
                if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                SAVE_FOR_LATER_TITLE
            ) { onDismiss(); onToggleSaved() }

            // Download state actions — v1.1.5: PAUSE/STOP while a transfer runs
            // (request: "the same pause and stop button should show in library too"),
            // DELETE only for completed downloads.
            when (downloadState) {
                DownloadState.DOWNLOADING -> {
                    SheetAction(Icons.Default.PauseCircle, "Pause Download") { onDismiss(); onPauseDownload() }
                    SheetAction(Icons.Default.Stop, "Stop Download") { onDismiss(); onStopDownload() }
                }
                DownloadState.PAUSED -> {
                    SheetAction(Icons.Default.PlayCircle, "Resume Download") { onDismiss(); onResumeDownload() }
                    SheetAction(Icons.Default.Stop, "Stop Download") { onDismiss(); onStopDownload() }
                }
                DownloadState.COMPLETED -> SheetAction(Icons.Default.Delete, "Delete Download", destructive = true) { onDismiss(); onDeleteDownload() }
                else -> if (!video.isDownloaded) SheetAction(Icons.Default.Download, "Download") { onDismiss(); onDownload() }
            }

            // Share / forward / save
            SheetAction(Icons.Default.Share, "Share Video / Link") { onDismiss(); shareVideo(context, video) }
            SheetAction(Icons.AutoMirrored.Filled.Send, "Forward via Telegram") { onDismiss(); onForward() }
            if (video.isDownloaded && !video.localPath.isNullOrBlank()) {
                SheetAction(Icons.Default.PhotoLibrary, "Save to Gallery") { onDismiss(); onSaveToGallery() }
            }
            if (!video.telegramLink.isNullOrBlank()) {
                SheetAction(Icons.Default.ContentCopy, "Copy Telegram Link") {
                    onDismiss()
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Telegram Link", video.telegramLink))
                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                }
            }
            // v1.1.7 (issue #15 pt.7): LAST action in the menu — "Open in": hand the
            // video to an external player app (VLC, MX Player…) when the in-app
            // player can't handle it. Uses the downloaded file if present, else the
            // Telegram message link.
            // v1.1.9: remembers the chosen app (tick in the Open-with dialog) —
            // remembered choice changeable in Player Settings.
            val openWith = rememberOpenWithFlow(context)
            SheetAction(Icons.Default.OpenInNew, "Open in (other app)") {
                onDismiss()
                openWith(video)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * v1.1.7 (issue #15 pt.7): ACTION_VIEW hand-off to another video app.
 *  - downloaded file → share-able FileProvider URI (any player can open it)
 *  - not downloaded  → the Telegram message link (browser / Telegram opens it)
 *  - neither         → a hint that the file must be downloaded first
 * v1.1.8 (issue #17): [packageName] pins the hand-off to ONE chosen player app
 * ("Use External Player" setting); null/blank keeps the chooser.
 *
 * v1.1.9: when [packageName] is pinned the intent targets that app DIRECTLY
 * (setPackage) so the remembered/selected player really opens the file — the old
 * chooser-every-time behaviour is what made it look like the setting was ignored.
 */
fun openInExternalPlayer(context: Context, video: Video, packageName: String? = null) {
    try {
        val intent = if (video.isDownloaded && !video.localPath.isNullOrBlank()) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(video.localPath))
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (!packageName.isNullOrBlank()) setPackage(packageName)
            }
        } else if (!video.telegramLink.isNullOrBlank()) {
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse(video.telegramLink))
        } else {
            Toast.makeText(context, "Download the video first to open it in another app", Toast.LENGTH_SHORT).show()
            return
        }
        if (!packageName.isNullOrBlank() && intent.`package` == packageName) {
            // Direct launch — the remembered/chosen player app, no chooser.
            context.startActivity(intent)
        } else {
            context.startActivity(Intent.createChooser(intent, "Open in"))
        }
        com.trixsearch.hasikit.util.ContinuousLogger.log(
            "ExternalPlayer",
            "ACTION_VIEW opened video=${video.id} pinned=${packageName ?: "chooser"} downloaded=${video.isDownloaded}"
        )
    } catch (e: Exception) {
        Toast.makeText(context, "No app can open this video: ${e.message}", Toast.LENGTH_SHORT).show()
        com.trixsearch.hasikit.util.ContinuousLogger.log(
            "ExternalPlayer",
            "ACTION_VIEW FAILED video=${video.id} error=${e.message}"
        )
    }
}

/**
 * v1.1.9: one entry point for the "Open in" flow with the remember-my-choice tick.
 *
 *  - a remembered player exists → it opens straight away (no questions asked)
 *  - nothing remembered → the Open-with DIALOG: EVERY video-capable app on the device
 *    (thanks to the manifest's new <queries> declaration) + a "Remember my choice"
 *    checkbox; when ticked the picked app is persisted to the same DataStore key the
 *    "Use External Player" setting uses, and the choice can be changed any time from
 *    Player Settings → "Open in other app (selection)".
 */
@Composable
fun rememberOpenWithFlow(context: Context): (Video) -> Unit {
    val remembered by context.settingsDataStore.data
        .map { com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.chosenPackage(it) }
        .collectAsState(initial = com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.ASK_EVERY_TIME)
    val scope = rememberCoroutineScope()
    var pendingVideo by remember { mutableStateOf<Video?>(null) }

    val launch: (Video) -> Unit = { video ->
        if (remembered.isNotBlank()) {
            openInExternalPlayer(context, video, remembered)
        } else {
            pendingVideo = video
        }
    }

    pendingVideo?.let { video ->
        OpenWithDialog(
            video = video,
            onPick = { pkg, remember ->
                scope.launch {
                    if (remember && pkg.isNotBlank()) {
                        context.settingsDataStore.edit {
                            it[com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.KEY_PACKAGE] = pkg
                        }
                    }
                }
                openInExternalPlayer(context, video, pkg.ifBlank { null })
                pendingVideo = null
            },
            onDismiss = { pendingVideo = null }
        )
    }

    return launch
}

/** v1.1.9: the Open-with dialog — every video-capable app + "Remember my choice". */
@Composable
private fun OpenWithDialog(
    video: Video,
    onPick: (packageName: String, remember: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var rememberChoice by remember { mutableStateOf(true) }
    val apps = remember { videoCapableApps(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.OpenInNew, null) },
        title = { Text(t("open_with")) },
        text = {
            Column {
                if (apps.isEmpty()) {
                    Text(t("external_player_none_found"), style = MaterialTheme.typography.bodySmall)
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        apps.forEach { (pkg, label) ->
                            ListItem(
                                headlineContent = { Text(label) },
                                leadingContent = { Icon(Icons.Default.PlayCircle, null) },
                                modifier = Modifier.clickable {
                                    Haptics.tap()
                                    onPick(pkg, rememberChoice)
                                }
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Checkbox(checked = rememberChoice, onCheckedChange = { rememberChoice = it })
                        Spacer(Modifier.width(4.dp))
                        Text(t("open_with_remember"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(t("cancel")) }
        }
    )
}

/** v1.1.9: ALL video-capable apps on this device (deduped per package, self excluded).
 *  The manifest's <queries> block makes these packages VISIBLE on Android 11+. */
fun videoCapableApps(context: Context): List<Pair<String, String>> =
    runCatching {
        val probe = Intent(Intent.ACTION_VIEW).apply { setDataAndType(android.net.Uri.parse("content://media/video.mp4"), "video/*") }
        context.packageManager.queryIntentActivities(probe, 0)
            .filter { it.activityInfo?.packageName != context.packageName }
            .sortedBy { it.loadLabel(context.packageManager).toString().lowercase() }
            .distinctBy { it.activityInfo?.packageName }
            .mapNotNull { ri ->
                ri.activityInfo?.packageName?.let { pkg ->
                    pkg to ri.loadLabel(context.packageManager).toString()
                }
            }
    }.getOrDefault(emptyList())

@Composable
private fun SheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = {
            Text(
                label,
                fontWeight = FontWeight.Medium,
                color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        },
        leadingContent = {
            Icon(icon, null, tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable { Haptics.tap(); onClick() }
    )
}

/**
 * Android share sheet — shares the actual downloaded file via FileProvider,
 * else the Telegram message link, else plain text (PDF: "if someone has
 * downloaded the video he can send it to another device too").
 */
fun shareVideo(context: Context, video: Video) {
    val intent = if (video.isDownloaded && !video.localPath.isNullOrBlank()) {
        try {
            val file = File(video.localPath)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = "video/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, video.title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (e: Exception) {
            fallbackTextIntent(video)
        }
    } else if (!video.telegramLink.isNullOrBlank()) {
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${video.title}\n${video.telegramLink}")
        }
    } else {
        fallbackTextIntent(video)
    }
    context.startActivity(Intent.createChooser(intent, "Share via"))
}

private fun fallbackTextIntent(video: Video): Intent = Intent(Intent.ACTION_SEND).apply {
    type = "text/plain"
    putExtra(Intent.EXTRA_TEXT, "${video.title} — ${video.sourceLabel} — shared from Hasikit")
}

/**
 * Copies a downloaded video into the app Movies dir and media-scans it so it
 * appears in Gallery apps (PDF: fallback when forwarding is not permitted).
 */
fun saveVideoToGallery(context: Context, video: Video): Boolean {
    val localPath = video.localPath ?: return false
    val src = File(localPath)
    if (!src.exists()) return false
    val movies = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return false
    val dest = File(movies, src.name)
    return try {
        if (!dest.exists()) src.copyTo(dest, overwrite = false)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), null, null)
        Toast.makeText(context, "Saved to Gallery: ${dest.name}", Toast.LENGTH_SHORT).show()
        true
    } catch (e: Exception) {
        Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
        false
    }
}

/**
 * Forward picker (PDF: forward a video to any Telegram chat with permission) —
 * lists the user's chats from TDLib; picking one forwards the original message.
 */
@Composable
fun ForwardPickerDialog(
    targets: List<com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository.ForwardTarget>?,
    onDismiss: () -> Unit,
    onPick: (com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository.ForwardTarget) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.AutoMirrored.Filled.Send, null) },
        title = { Text("Forward to chat", fontWeight = FontWeight.Bold) },
        text = {
            when {
                targets == null -> Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    CurvyLoader(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                }
                targets.isEmpty() -> Text("No chats found on this Telegram account.")
                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(targets, key = { it.chatId }) { target ->
                        ListItem(
                            headlineContent = { Text(target.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(if (target.isChannel) "Channel" else "Chat", style = MaterialTheme.typography.labelSmall)
                            },
                            leadingContent = { Icon(Icons.Default.ChatBubble, null) },
                            modifier = Modifier.clickable { onDismiss(); onPick(target) }
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
