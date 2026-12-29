package com.trixsearch.hasikit.ui.screens.settings

import android.util.Log
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.trixsearch.hasikit.util.ContinuousLogger
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.util.t

private const val TAG = "StorageManagement"

// Storage Management Screen — Settings → Storage (Metrolist structure)
// Provides granular cache clearing with an Apply button and hides Force Telegram Reset
// behind a More Options section to prevent accidental taps.
// v1.1.9: [highlightGallery] — the Downloads settings "Show in Gallery" hyperlink
// deep-links here with the toggle scrolled into view + highlighted 2 seconds; the
// rotating LOG files also got their own Clear row (continuous logging system).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageManagementScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel(),
    highlightGallery: Boolean = false
) {
    val cacheSize by viewModel.cacheSize.collectAsState()
    val storageUsed by viewModel.storageUsed.collectAsState()
    val downloadCount by viewModel.downloadCount.collectAsState()
    // v1.1.8 (issue #17): ALL storage things live here now — including the
    // Save-to-Gallery toggle ("put all storage things in storage management").
    val galleryVisible by viewModel.galleryVisible.collectAsState()

    // v1.1.9: rotating log files stats (shown + clearable here).
    var logBytes by remember { mutableStateOf(ContinuousLogger.logBytes()) }

    // Pending action flags — user selects what to clear, then taps Apply
    var clearCache by remember { mutableStateOf(false) }
    var clearDownloads by remember { mutableStateOf(false) }
    var clearThumbnails by remember { mutableStateOf(false) }
    var clearPlayerCache by remember { mutableStateOf(false) }

    // More Options section visibility — hides Force Telegram Reset by default
    var showMoreOptions by remember { mutableStateOf(false) }

    // Confirmation dialogs
    var showApplyDialog by remember { mutableStateOf(false) }
    var showForceResetDialog by remember { mutableStateOf(false) }

    // v1.1.9: the 2-second "Show in Gallery" highlight (deep-linked from the
    // Downloads settings hyperlink) — animates from the theme primary tint to a
    // transparent surface so the row visibly "blinks" where the toggle lives.
    var galleryHighlighted by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(highlightGallery) {
        if (highlightGallery) {
            kotlinx.coroutines.delay(400) // let the screen settle in first
            listState.scrollToItem(0)
            galleryHighlighted = true
            kotlinx.coroutines.delay(2_000L)
            galleryHighlighted = false
        }
    }
    val highlightBg by animateColorAsState(
        targetValue = if (galleryHighlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
        else Color.Transparent,
        animationSpec = tween(600), label = "galleryHighlight"
    )

    // Applied feedback
    var showAppliedSnackbar by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { viewModel.refreshStorageStats() }

    // Show snackbar after apply
    LaunchedEffect(showAppliedSnackbar) {
        if (showAppliedSnackbar) {
            snackbarHostState.showSnackbar("Storage cleared successfully")
            showAppliedSnackbar = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(com.trixsearch.hasikit.util.t("storage_management_title"), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Storage stats overview
            item {
                SettingsGroup(com.trixsearch.hasikit.util.t("storage_overview"), Icons.Default.Storage) {
                    ListItem(
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("storage_downloaded_videos"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text("$downloadCount file${if (downloadCount != 1) "s" else ""}") },
                        leadingContent = { Icon(Icons.Default.VideoFile, null) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("storage_downloads_used"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(formatStorageBytes(storageUsed)) },
                        leadingContent = { Icon(Icons.Default.Download, null) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("storage_cache_size"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(formatStorageBytes(cacheSize)) },
                        leadingContent = { Icon(Icons.Default.Cached, null) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    // v1.1.8 (issue #17): the Save-to-Gallery toggle moved IN — storage
                    // semantics + stats + clearing all in ONE screen (Metrolist).
                    // v1.1.9: the highlighted row when deep-linked from Downloads settings
                    // ("go to the show in gallery option and highlight it for 2 seconds")
                    // — the animated primary tint fades in/out around the row.
                    ListItem(
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("storage_show_in_gallery"), fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                "Save downloads into the shared media collection",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = {
                            androidx.compose.material3.Switch(
                                checked = galleryVisible,
                                onCheckedChange = { com.trixsearch.hasikit.util.Haptics.tap(); viewModel.setGalleryVisible(it) }
                            )
                        },
                        modifier = Modifier.background(highlightBg)
                    )
                }
            }

            // v1.1.16 — SAFETY: Undo Delete. OFF by default; enabled, every video
            // delete first shows a 3-second UNDO snackbar (Library downloads and
            // local-video removals) — the file is only removed after it expires.
            item {
                val undoCtx = androidx.compose.ui.platform.LocalContext.current
                val editorScope = androidx.compose.runtime.rememberCoroutineScope()
                var undoEnabled by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf<Boolean?>(null)
                }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    undoCtx.settingsDataStore.data.collect { prefs ->
                        if (undoEnabled == null) {
                            undoEnabled = com.trixsearch.hasikit.util.UndoDeleteStore.enabled(prefs)
                        }
                    }
                }
                SettingsGroup(t("storage_safety_group"), Icons.Default.HealthAndSafety) {
                    ListItem(
                        headlineContent = { Text(t("undo_delete_title"), fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(t("undo_delete_hint"), style = MaterialTheme.typography.bodySmall)
                        },
                        leadingContent = {
                            Icon(Icons.Default.HealthAndSafety, null, tint = MaterialTheme.colorScheme.primary)
                        },
                        trailingContent = {
                            androidx.compose.material3.Switch(
                                checked = undoEnabled ?: false,
                                onCheckedChange = { on ->
                                    com.trixsearch.hasikit.util.Haptics.tap()
                                    undoEnabled = on
                                    editorScope.launch {
                                        com.trixsearch.hasikit.util.UndoDeleteStore.setEnabled(undoCtx, on)
                                    }
                                }
                            )
                        }
                    )
                }
            }

            // v1.1.9: rotating LOG FILES — the continuous logging system's clear button
            // ("this log can be cleared or deleted using the Storage management — give a
            // button to clear log too").
            item {
                SettingsGroup(t("clear_log_files"), Icons.Default.Description) {
                    ListItem(
                        headlineContent = { Text(t("clear_log_files"), fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                "${t("log_files_size").replace("%1", formatStorageBytes(logBytes))} · ${t("clear_log_files_hint")}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        trailingContent = {
                            Button(
                                onClick = {
                                    ContinuousLogger.clearLogs()
                                    logBytes = ContinuousLogger.logBytes()
                                    Log.d(TAG, "[STORAGE] log files cleared by user")
                                },
                                enabled = logBytes > 0
                            ) { Text(t("clear")) }
                        }
                    )
                }
            }

            // Clear options — checkboxes so user can select multiple before applying
            item {
                SettingsGroup(com.trixsearch.hasikit.util.t("storage_clear_options"), Icons.Default.DeleteSweep) {
                    // Clear Cache option
                    ListItem(
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("storage_clear_cache"), fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                if (cacheSize > 0L) "Free up ${formatStorageBytes(cacheSize)}"
                                else "No cache to clear",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.DeleteSweep, null, tint = MaterialTheme.colorScheme.error) },
                        trailingContent = {
                            Checkbox(checked = clearCache, onCheckedChange = { com.trixsearch.hasikit.util.Haptics.tap(); clearCache = it })
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    // Clear Thumbnail Cache option
                    ListItem(
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("storage_clear_thumbnails"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text("Remove cached video thumbnails", style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.HideImage, null, tint = MaterialTheme.colorScheme.error) },
                        trailingContent = {
                            Checkbox(checked = clearThumbnails, onCheckedChange = { com.trixsearch.hasikit.util.Haptics.tap(); clearThumbnails = it })
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    // Clear Player Cache option
                    ListItem(
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("storage_clear_player_cache"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text("Remove TDLib streaming cache files", style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.VideocamOff, null, tint = MaterialTheme.colorScheme.error) },
                        trailingContent = {
                            Checkbox(checked = clearPlayerCache, onCheckedChange = { com.trixsearch.hasikit.util.Haptics.tap(); clearPlayerCache = it })
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    // Clear Downloads option
                    ListItem(
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("storage_clear_downloads"), fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.error) },
                        supportingContent = { Text("Delete all downloaded videos and metadata", style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
                        trailingContent = {
                            Checkbox(checked = clearDownloads, onCheckedChange = { com.trixsearch.hasikit.util.Haptics.tap(); clearDownloads = it })
                        }
                    )
                }
            }

            // Apply button — only enabled when at least one option is selected
            item {
                Button(
                    onClick = { showApplyDialog = true },
                    enabled = clearCache || clearThumbnails || clearPlayerCache || clearDownloads,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Default.DeleteSweep, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Apply", fontWeight = FontWeight.Bold)
                }
            }

            // More Options — Force Telegram Reset hidden here to prevent accidental taps
            item {
                TextButton(
                    onClick = { showMoreOptions = !showMoreOptions },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        if (showMoreOptions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (showMoreOptions) "Hide More Options" else "More Options")
                }
            }

            // Force Telegram Reset — only visible after tapping More Options
            if (showMoreOptions) {
                item {
                    SettingsGroup("Danger Zone", Icons.Default.Warning) {
                        ListItem(
                            headlineContent = {
                                Text("Force Telegram Reset", fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.error)
                            },
                            supportingContent = {
                                Text("Delete TDLib database and restart auth flow", style = MaterialTheme.typography.bodySmall)
                            },
                            leadingContent = {
                                Icon(Icons.Default.RestartAlt, null, tint = MaterialTheme.colorScheme.error)
                            },
                            trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                            modifier = Modifier.clickable { showForceResetDialog = true }
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    // Apply confirmation dialog — lists what will be cleared
    if (showApplyDialog) {
        val actions = buildList {
            if (clearCache) add("App cache")
            if (clearThumbnails) add("Thumbnail cache")
            if (clearPlayerCache) add("Player cache")
            if (clearDownloads) add("All downloaded videos")
        }
        AlertDialog(
            onDismissRequest = { showApplyDialog = false },
            icon = { Icon(Icons.Default.DeleteSweep, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Confirm Clear") },
            text = { Text("This will permanently delete:\n\n${actions.joinToString("\n") { "• $it" }}") },
            confirmButton = {
                Button(
                    onClick = {
                        Log.d(TAG, "[STORAGE] applying: cache=$clearCache thumbnails=$clearThumbnails player=$clearPlayerCache downloads=$clearDownloads")
                        if (clearCache) viewModel.clearCache()
                        if (clearThumbnails) viewModel.clearThumbnailCache()
                        if (clearPlayerCache) viewModel.clearPlayerCache()
                        if (clearDownloads) viewModel.clearAllStorage()
                        // Reset checkboxes after apply
                        clearCache = false; clearThumbnails = false
                        clearPlayerCache = false; clearDownloads = false
                        showApplyDialog = false
                        showAppliedSnackbar = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { showApplyDialog = false }) { Text("Cancel") } }
        )
    }

    // Force Telegram Reset confirmation dialog
    if (showForceResetDialog) {
        AlertDialog(
            onDismissRequest = { showForceResetDialog = false },
            icon = { Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Force Clear Session", color = MaterialTheme.colorScheme.error) },
            text = {
                Text("This will delete the TDLib database, all cached Telegram files, your saved session, AND every app-side trace: watch history, search history, saved lists and download records.\n\nAfter signing back in, the app starts completely clean.\n\nYou will need to log in again.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        Log.d(TAG, "[STORAGE] force Telegram reset triggered")
                        viewModel.forceDeleteSession()
                        showForceResetDialog = false
                        navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.Auth.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Force Clear") }
            },
            dismissButton = { TextButton(onClick = { showForceResetDialog = false }) { Text("Cancel") } }
        )
    }
}

private fun formatStorageBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
