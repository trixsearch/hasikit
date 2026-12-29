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
    // P2 ControlLayout: persisted player control layout (Advanced Settings editor)
    val context = androidx.compose.ui.platform.LocalContext.current
    val playerControlLayoutRaw by context.settingsDataStore.data
        .map { it[playerControlLayoutKey] }
        .collectAsState(initial = null)
    val playerControlLayout = com.trixsearch.hasikit.player.ControlLayout.parse(playerControlLayoutRaw)
    val editorScope = rememberCoroutineScope()

    // v1.1.15: the custom aspect ratio group + its dialog MOVED to Player
    // Settings (request) — state included; this screen no longer holds it.

    LaunchedEffect(Unit) { viewModel.refreshStorageStats() }

    Scaffold(
        topBar = {
            TopAppBar(
                // v1.1.14 (language gap): was a hardcoded English "Advanced Settings"
                // — the key exists in every dictionary, it was simply never used here.
                title = { Text(com.trixsearch.hasikit.util.t("settings_advanced"), fontWeight = FontWeight.Bold) },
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
            // v1.1.9: METROLIST STRUCTURE MOVES —
            //  - "Download Multiple Files at Once" now lives in Downloads settings
            //    (request: "Download multiple files at once should go from Advance
            //    settings to Download settings") — see ParallelDownloadsSection.
            //  - the Player Controls editor + Subtitle Appearance now live in Player
            //    settings (request: "all player controls settings goes from Advance
            //    settings to Player settings") — see PlayerControlsSection.
            // Advanced keeps only the genuinely advanced remainder: search history
            // size, Global Search (Beta) and custom aspect ratios.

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
                        headlineContent = { Text(com.trixsearch.hasikit.util.t("adv_recent_searches_shown"), fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(com.trixsearch.hasikit.util.t("adv_recent_searches_hint").replace("%1", "$limit"), style = MaterialTheme.typography.bodySmall)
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
                                    com.trixsearch.hasikit.util.Haptics.tap()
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

            // v1.1.15 समूह (Samuh — cluster): OFF by default, enabled here only.
            // v1.1.16 UPGRADE: movies with the same name & year collapse into ONE
            // folder (all quality variants inside), series into ONE folder with
            // season sub-folders (Special Season = season 0) — see MediaGrouping.
            item {
                var samuh by remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    context.settingsDataStore.data.collect { prefs ->
                        if (samuh == null) samuh = com.trixsearch.hasikit.util.SamuhStore.enabled(prefs)
                    }
                }
                val samuhEnabled = samuh ?: false
                SettingsGroup(t("samuh_title"), Icons.Default.Folder) {
                    ListItem(
                        headlineContent = { Text(t("samuh_title"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(t("samuh_hint_v2"), style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = {
                            Switch(
                                checked = samuhEnabled,
                                onCheckedChange = { on ->
                                    com.trixsearch.hasikit.util.Haptics.tap()
                                    samuh = on
                                    editorScope.launch {
                                        com.trixsearch.hasikit.util.SamuhStore.setEnabled(context, on)
                                    }
                                }
                            )
                        }
                    )
                }
            }

            // v1.1.16 नवीन प्रीव्यू (Naveen Preview — BETA): the Home big preview
            // becomes a smart carousel of 4-5 UNIQUE logical movies/series from
            // newly uploaded media ("Seen Newly Uploaded Things here"). OFF by
            // default; enabling it is reactive — no restart needed.
            item {
                var naveen by remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    context.settingsDataStore.data.collect { prefs ->
                        if (naveen == null) naveen = com.trixsearch.hasikit.util.NaveenStore.enabled(prefs)
                    }
                }
                val naveenEnabled = naveen ?: false
                SettingsGroup(t("naveen_title"), Icons.Default.NewReleases) {
                    ListItem(
                        headlineContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t("naveen_title"), fontWeight = FontWeight.Medium)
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
                            Text(t("naveen_hint"), style = MaterialTheme.typography.bodySmall)
                        },
                        leadingContent = { Icon(Icons.Default.NewReleases, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = {
                            Switch(
                                checked = naveenEnabled,
                                onCheckedChange = { on ->
                                    com.trixsearch.hasikit.util.Haptics.tap()
                                    naveen = on
                                    editorScope.launch {
                                        com.trixsearch.hasikit.util.NaveenStore.setEnabled(context, on)
                                    }
                                }
                            )
                        }
                    )
                }
            }

            // v1.1.12 (request: "Move touch vibration settings to Advanced settings"):
            // the whole-app haptics block — toggle + Sanskrit intensity levels
            // निम्न (nimna) / मध्यम (madhyam) / उच्च (uchcha) — lives HERE.
            item {
                HapticsSection()
            }

            // v1.1.12 (Metrolist log parity): in-app log viewer — browse / share /
            // send / clear the continuous log files.
            item {
                SettingsGroup(t("settings_logs"), Icons.Default.Description) {
                    ListItem(
                        // v1.1.20 (request: "there is a title Logs and inside it
                        // says logs again — only need the Logs title once"): the
                        // row says what it does, not the section name again.
                        headlineContent = { Text(t("logs_open"), fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                t("logs_size_row").replace("%1", com.trixsearch.hasikit.util.Formatters.formatBytes(com.trixsearch.hasikit.util.ContinuousLogger.logBytes())),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                        modifier = Modifier.clickable {
                            Haptics.tap()
                            navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.Logs.route)
                        }
                    )
                }
            }

            // v1.1.15: the custom aspect ratios group + input dialog MOVED to
            // Player Settings (request: "advance settings custom aspect ratio
            // settings should be moved to player settings") — see
            // CustomAspectRatiosSection in SettingsSubScreens.kt.

            // v1.1.9: the Player Controls editor MOVED to Player settings
            // (PlayerControlsSection) — request: "All player controls settings goes
            // from Advance settings to Player settings".

            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}