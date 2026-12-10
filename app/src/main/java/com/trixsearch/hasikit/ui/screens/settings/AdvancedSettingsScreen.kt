package com.trixsearch.hasikit.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.trixsearch.hasikit.download.DownloadGate
import com.trixsearch.hasikit.ui.components.WavySlider
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t

// P2 ControlLayout persistence key — shared with PlayerScreen
val playerControlLayoutKey = androidx.datastore.preferences.core.stringPreferencesKey("player_control_layout")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedSettingsScreen(
    navController: NavController,
    // Reuse SettingsViewModel since it already owns all cache/session/aspect ratio logic
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val cacheSize by viewModel.cacheSize.collectAsState()
    val customAspectRatios by viewModel.customAspectRatios.collectAsState()
    // P2 ControlLayout: persisted player control layout (Advanced Settings editor)
    val context = androidx.compose.ui.platform.LocalContext.current
    val playerControlLayoutRaw by context.settingsDataStore.data
        .map { it[playerControlLayoutKey] }
        .collectAsState(initial = null)
    val playerControlLayout = com.trixsearch.hasikit.player.ControlLayout.parse(playerControlLayoutRaw)
    val editorScope = rememberCoroutineScope()

    // PDF merge: all clear/confirm dialogs now live ONLY on the Storage Management screen.
    // Added custom aspect ratio dialog state
    var showAddRatioDialog by remember { mutableStateOf(false) }
    var newRatioInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { viewModel.refreshStorageStats() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Advanced Settings", fontWeight = FontWeight.Bold) },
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
            // PDF fix (duplicated settings): Advanced Settings > Cache AND its
            // Storage Management sub-screen had the same clear-actions. They are
            // merged into ONE place — the Storage Management screen (stats,
            // checkboxes, Apply, and the hidden Force Telegram Reset danger zone).
            item {
                SettingsGroup("Storage & Cache", Icons.Default.Storage) {
                    ListItem(
                        headlineContent = { Text("Storage Management", fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                if (cacheSize > 0L) "Cache ${formatAdvBytes(cacheSize)} — clear cache, downloads, thumbnails, player cache"
                                else "Clear cache, downloads, thumbnails, player cache",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.Storage, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                        modifier = Modifier.clickable {
                            navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.StorageManagement.route)
                        }
                    )
                }
            }

            // v1.1.2: download scheduling — sequential by default ("first a file will
            // download then only second starts"), parallel via this switch; the active
            // file gets the whole bandwidth so downloads run at maximum speed.
            item {
                var parallelDownloads by remember {
                    androidx.compose.runtime.mutableStateOf<Boolean?>(null)
                }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    context.settingsDataStore.data.collect { prefs ->
                        if (parallelDownloads == null) {
                            parallelDownloads = prefs[DownloadGate.KEY_PARALLEL_DOWNLOADS] ?: false
                        }
                    }
                }
                val checked = parallelDownloads ?: false
                SettingsGroup("Downloads", Icons.Default.Downloading) {
                    ListItem(
                        headlineContent = { Text("Download Multiple Files at Once", fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                if (checked) "Parallel — all queued files download simultaneously (bandwidth is shared)"
                                else "One by one (default) — each file gets the full connection speed",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.Downloading, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = {
                            Switch(
                                checked = checked,
                                onCheckedChange = { on ->
                                    parallelDownloads = on
                                    editorScope.launch {
                                        context.settingsDataStore.edit { it[DownloadGate.KEY_PARALLEL_DOWNLOADS] = on }
                                    }
                                }
                            )
                        }
                    )
                }
            }

            // v1.1.2: search history size — default 3, adjustable up to 25
            item {
                var historyLimit by remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    context.settingsDataStore.data.collect { prefs ->
                        val stored = prefs[com.trixsearch.hasikit.search.SearchHistoryManager.limitKey]
                        if (historyLimit == null) {
                            historyLimit = stored ?: com.trixsearch.hasikit.search.SearchHistoryManager.DEFAULT_LIMIT
                        }
                    }
                }
                val limit = historyLimit ?: com.trixsearch.hasikit.search.SearchHistoryManager.DEFAULT_LIMIT
                SettingsGroup("Search History", Icons.Default.History) {
                    ListItem(
                        headlineContent = { Text("Recent Searches Shown", fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text("$limit entries (3 to 25) — shown under the Home search bar", style = MaterialTheme.typography.bodySmall)
                        },
                        leadingContent = { Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Text("$limit", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
                    )
                    // v1.1.5: M3 Expressive WAVY slider (request: "use the
                    // expressive things only … change all the components of this
                    // from app bar, slider") — the recent-searches count picker.
                    WavySlider(
                        value = limit.toFloat(),
                        onValueChange = { v ->
                            val snapped = v.toInt().coerceIn(
                                com.trixsearch.hasikit.search.SearchHistoryManager.MIN_LIMIT,
                                com.trixsearch.hasikit.search.SearchHistoryManager.MAX_STORED
                            )
                            historyLimit = snapped
                        },
                        onValueChangeFinished = {
                            Haptics.tap()
                            editorScope.launch {
                                context.settingsDataStore.edit {
                                    it[com.trixsearch.hasikit.search.SearchHistoryManager.limitKey] = limit
                                }
                            }
                        },
                        valueRange = com.trixsearch.hasikit.search.SearchHistoryManager.MIN_LIMIT.toFloat()..
                            com.trixsearch.hasikit.search.SearchHistoryManager.MAX_STORED.toFloat(),
                        steps = com.trixsearch.hasikit.search.SearchHistoryManager.MAX_STORED -
                            com.trixsearch.hasikit.search.SearchHistoryManager.MIN_LIMIT - 1,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            // v1.1.3: GLOBAL SEARCH (Beta) — searches the same video name / string
            // across ALL of Telegram (TDLib SearchMessages over every chat the
            // account can see), not only the selected channels. Videos found this way
            // download into the Library like any other result.
            item {
                var globalSearch by remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    context.settingsDataStore.data.collect { prefs ->
                        if (globalSearch == null) {
                            globalSearch = prefs[com.trixsearch.hasikit.util.GlobalSearchPrefs.KEY] ?: false
                        }
                    }
                }
                val globalEnabled = globalSearch ?: false
                SettingsGroup("Search", Icons.Default.Public) {
                    ListItem(
                        headlineContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t("global_search_beta"), fontWeight = FontWeight.Medium)
                                Spacer(Modifier.width(8.dp))
                                androidx.compose.material3.Surface(
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        "BETA",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        },
                        supportingContent = {
                            Text(t("global_search_hint"), style = MaterialTheme.typography.bodySmall)
                        },
                        leadingContent = { Icon(Icons.Default.Public, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = {
                            Switch(
                                checked = globalEnabled,
                                onCheckedChange = { on ->
                                    globalSearch = on
                                    editorScope.launch {
                                        context.settingsDataStore.edit {
                                            it[com.trixsearch.hasikit.util.GlobalSearchPrefs.KEY] = on
                                        }
                                    }
                                }
                            )
                        }
                    )
                }
            }

            // Added custom aspect ratios group — user-defined ratios included in player cycling
            item {
                SettingsGroup("Custom Aspect Ratios", Icons.Default.AspectRatio) {
                    if (customAspectRatios.isEmpty()) {
                        ListItem(
                            headlineContent = { Text("No custom ratios added", style = MaterialTheme.typography.bodyMedium) },
                            supportingContent = { Text("Add ratios like 16:10, 18:9, 2.20:1", style = MaterialTheme.typography.bodySmall) },
                            leadingContent = { Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    } else {
                        customAspectRatios.forEach { ratio ->
                            ListItem(
                                headlineContent = { Text(ratio, fontWeight = FontWeight.Medium) },
                                leadingContent = { Icon(Icons.Default.AspectRatio, null, tint = MaterialTheme.colorScheme.primary) },
                                trailingContent = {
                                    IconButton(onClick = { viewModel.removeCustomAspectRatio(ratio) }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.Delete, "Remove", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                    }
                                }
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                    // Add custom ratio button
                    ListItem(
                        headlineContent = { Text("Add Custom Ratio", fontWeight = FontWeight.Medium) },
                        supportingContent = { Text("e.g. 16:10, 18:9, 2.20:1", style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                        modifier = Modifier.clickable { showAddRatioDialog = true }
                    )
                }
            }

            // P2: Player Control editor (vega PlayerControlEditor pattern) — toggle which
            // top-bar controls the player shows; capped at 5 by ControlLayout.
            item {
                SettingsGroup("Player Controls (${playerControlLayout.size}/${com.trixsearch.hasikit.player.ControlLayout.MAX_TOP_CONTROLS})", Icons.Default.Tune) {
                    // v1.1.6 (issue #12): "I want subtitles opacity to be managed from
                    // advance settings with how I want to customise Subs" — the subtitle
                    // appearance editor (background/opacity/radius/border/shadow/text
                    // color/font size) with a REAL-TIME sample preview popup.
                    ListItem(
                        headlineContent = { Text("Subtitle Appearance", fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                "Background, opacity, radius, border, shadow, text color, font size — live preview",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.ClosedCaption, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                        modifier = Modifier.clickable {
                            navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.SubtitleAppearance.route)
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    com.trixsearch.hasikit.player.PlayerControl.entries.forEach { control ->
                        val enabled = control in playerControlLayout
                        ListItem(
                            headlineContent = { Text(control.label, fontWeight = FontWeight.Medium) },
                            supportingContent = {
                                Text(
                                    if (enabled) "Shown in player top bar" else "Hidden",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            leadingContent = { Icon(Icons.Default.Tune, null, tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = {
                                androidx.compose.material3.Switch(
                                    checked = enabled,
                                    onCheckedChange = { on ->
                                        editorScope.launch {
                                            val raw = context.settingsDataStore
                                            val updated = com.trixsearch.hasikit.player.ControlLayout.toggle(
                                                playerControlLayoutRaw, control
                                            )
                                            raw.edit { it[playerControlLayoutKey] = updated }
                                        }
                                    }
                                )
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }

            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    // Added custom aspect ratio input dialog
    if (showAddRatioDialog) {
        AlertDialog(
            onDismissRequest = { showAddRatioDialog = false; newRatioInput = "" },
            icon = { Icon(Icons.Default.AspectRatio, null) },
            title = { Text("Add Custom Aspect Ratio") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter a ratio in W:H format.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = newRatioInput,
                        onValueChange = { newRatioInput = it },
                        label = { Text("Ratio") },
                        placeholder = { Text("e.g. 16:10") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )
                    // Show preset suggestions
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("16:10", "18:9", "2.20:1", "21:9").forEach { preset ->
                            SuggestionChip(onClick = { newRatioInput = preset }, label = { Text(preset, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newRatioInput.isNotBlank()) {
                            viewModel.addCustomAspectRatio(newRatioInput)
                            showAddRatioDialog = false
                            newRatioInput = ""
                        }
                    },
                    enabled = newRatioInput.isNotBlank()
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddRatioDialog = false; newRatioInput = "" }) { Text("Cancel") } }
        )
    }
}

private fun formatAdvBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
