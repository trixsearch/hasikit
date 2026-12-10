package com.trixsearch.hasikit.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.trixsearch.hasikit.ui.theme.AccentTint
import com.trixsearch.hasikit.ui.theme.AppTheme
import com.trixsearch.hasikit.ui.theme.ThemeStyle
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * v1.1.8 (issue #17 — Metrolist structure): the settings main screen is now a clean
 * LIST OF CATEGORY ROWS; every category opens its own dedicated sub-screen
 * ("I want all the Updates Settings under Updates named Setting, it will not show
 * directly in settings same as Metrolist … same goes for storage … and same with
 * all the settings"). Each sub-screen below reuses the section composables that
 * used to render inline in the main settings — one implementation, two layouts.
 */

/** One shared sub-screen scaffold (DRY): top bar + back + lazy content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubScreenScaffold(
    title: String,
    navController: NavController,
    content: @Composable () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { content() }
        }
    }
}

// ─── Account ──────────────────────────────────────────────────────────────────

@Composable
fun AccountSettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val currentUser by viewModel.currentUser.collectAsState()
    SubScreenScaffold(t("settings_account"), navController) {
        Column {
            AccountSection(currentUser)
            Spacer(Modifier.height(12.dp))
            SignOutSection(onLogout = {
                viewModel.logout()
                navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.Auth.route) {
                    popUpTo(0) { inclusive = true }
                }
            })
        }
    }
}

// ─── Sources ─────────────────────────────────────────────────────────────────

@Composable
fun SourcesSettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val userSources by viewModel.userSources.collectAsState()
    val joinedChats by viewModel.joinedChats.collectAsState()
    val isLoadingChats by viewModel.isLoadingChats.collectAsState()
    SubScreenScaffold(t("my_sources"), navController) {
        Column {
            TelegramSourcesSection(
                officialSources = viewModel.officialSources,
                userSources = userSources,
                onAddSource = viewModel::addUserSource,
                onRemoveSource = viewModel::removeUserSource,
                joinedChats = joinedChats,
                isLoadingChats = isLoadingChats,
                onFetchChats = viewModel::fetchJoinedChats,
                onAddFromChats = viewModel::addUserSourcesFromChats
            )
        }
    }
}

// ─── Player ──────────────────────────────────────────────────────────────────

@Composable
fun PlayerSettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val autoPlay by viewModel.autoPlay.collectAsState()
    val streamingQuality by viewModel.streamingQuality.collectAsState()
    val resumeAfterCall by viewModel.resumeAfterCall.collectAsState()
    val pauseOnHeadphoneRemoval by viewModel.pauseOnHeadphoneRemoval.collectAsState()
    val backgroundAudio by viewModel.backgroundAudio.collectAsState()
    val autoplayNext by viewModel.autoplayNext.collectAsState()

    SubScreenScaffold(t("settings_player"), navController) {
        Column {
            PlayerSection(
                autoPlay = autoPlay,
                quality = streamingQuality,
                onAutoPlay = viewModel::setAutoPlay,
                onQualityClick = {},
                resumeAfterCall = resumeAfterCall,
                onResumeAfterCall = viewModel::setResumeAfterCall,
                pauseOnHeadphoneRemoval = pauseOnHeadphoneRemoval,
                onPauseOnHeadphoneRemoval = viewModel::setPauseOnHeadphoneRemoval,
                backgroundAudio = backgroundAudio,
                onBackgroundAudio = viewModel::setBackgroundAudio,
                autoplayNext = autoplayNext,
                onAutoplayNext = viewModel::setAutoplayNext
            )
            Spacer(Modifier.height(12.dp))
            // v1.1.8 (issue #17): Use External Player — the Metrolist/VLC hand-off
            ExternalPlayerSection()
        }
    }
}

// ─── Haptics ──────────────────────────────────────────────────────────────────

@Composable
fun HapticsSettingsScreen(navController: NavController) {
    SubScreenScaffold(t("settings_haptics"), navController) {
        Column { HapticsSection() }
    }
}

// ─── Downloads ────────────────────────────────────────────────────────────────

@Composable
fun DownloadsSettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val wifiOnly by viewModel.wifiOnly.collectAsState()
    val downloadPath by viewModel.downloadPath.collectAsState()
    val deleteFilesOnDelete by viewModel.deleteFilesOnDelete.collectAsState()
    val galleryVisible by viewModel.galleryVisible.collectAsState()

    SubScreenScaffold(t("settings_downloads"), navController) {
        Column {
            DownloadsSection(
                wifiOnly = wifiOnly,
                onWifiOnly = viewModel::setWifiOnly,
                downloadPath = downloadPath,
                onPickFolder = viewModel::setDownloadPath,
                deleteFilesOnDelete = deleteFilesOnDelete,
                onDeleteFilesOnDelete = viewModel::setDeleteFilesOnDelete,
                galleryVisible = galleryVisible
            )
        }
    }
}

// ─── Appearance ───────────────────────────────────────────────────────────────

@Composable
fun AppearanceSettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val appTheme by viewModel.appTheme.collectAsState()
    var showThemeDialog by remember { mutableStateOf(false) }
    // open the picker straight away — the row on the main screen already tapped here
    LaunchedEffect(Unit) { showThemeDialog = true }

    SubScreenScaffold(t("settings_appearance"), navController) {
        Column {
            AppearanceSection(appTheme, onThemeClick = { showThemeDialog = true })
        }
    }
    if (showThemeDialog) {
        ThemePickerDialog(viewModel = viewModel, onDismiss = { showThemeDialog = false })
    }
}

/**
 * The theme dialog (mode + style + accent swatches) — moved here from the old main
 * settings body so the Appearance sub-screen owns it. ONE implementation.
 */
@Composable
internal fun ThemePickerDialog(
    viewModel: SettingsViewModel,
    onDismiss: () -> Unit
) {
    val appTheme by viewModel.appTheme.collectAsState()
    val accentTint by viewModel.accentTint.collectAsState()
    val themeStyle by viewModel.themeStyle.collectAsState()

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Palette, null) },
        title = { Text(t("app_theme")) },
        text = {
            Column {
                listOf(AppTheme.SYSTEM to t("theme_system"), AppTheme.LIGHT to t("theme_light"), AppTheme.DARK to t("theme_dark")).forEach { (theme, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { viewModel.setTheme(theme) }.padding(vertical = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        RadioButton(selected = appTheme == theme, onClick = { viewModel.setTheme(theme) })
                        Text(label, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Text(
                    t("theme_style"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                listOf(ThemeStyle.EXPRESSIVE to t("theme_style_expressive"), ThemeStyle.GLASS to t("theme_style_glass")).forEach { (style, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { viewModel.setThemeStyle(style) }.padding(vertical = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        RadioButton(selected = themeStyle == style, onClick = { viewModel.setThemeStyle(style) })
                        Text(label, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Text(
                    t("accent_color"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    t("accent_color_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentTint.entries.take(5).forEach { tint ->
                        AccentSwatch(tint = tint, selected = accentTint == tint, onClick = { viewModel.setAccentTint(tint) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentTint.entries.drop(5).filter { it != AccentTint.RANDOM }.forEach { tint ->
                        AccentSwatch(tint = tint, selected = accentTint == tint, onClick = { viewModel.setAccentTint(tint) })
                    }
                    AccentSwatch(
                        tint = AccentTint.RANDOM,
                        selected = accentTint == AccentTint.RANDOM,
                        onClick = { viewModel.setAccentTint(AccentTint.RANDOM) }
                    )
                }
                if (accentTint == AccentTint.RANDOM) {
                    Text(
                        t("theme_random"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("ok")) } }
    )
}

// ─── About ───────────────────────────────────────────────────────────────────

@Composable
fun AboutSettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    SubScreenScaffold(t("settings_about"), navController) {
        Column {
            AboutSection(onOpenChat = { navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.MaintainerChat.route) })
        }
    }
}

// ─── External player store + setting UI ───────────────────────────────────────

/**
 * v1.1.8 (issue #17): DataStore keys for "Use External player to play video".
 * Read by the Player nav gate (NavGraph) and written by the settings toggle.
 */
object ExternalPlayerStore {
    val KEY_USE = booleanPreferencesKey("use_external_player")
    val KEY_PACKAGE = stringPreferencesKey("external_player_package")

    const val ASK_EVERY_TIME = ""

    fun useExternal(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY_USE] ?: false

    fun chosenPackage(prefs: androidx.datastore.preferences.core.Preferences): String =
        prefs[KEY_PACKAGE] ?: ASK_EVERY_TIME
}

/** The external-player setting block shown inside the Player settings screen. */
@Composable
private fun ExternalPlayerSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val useExternal by context.settingsDataStore.data
        .map { ExternalPlayerStore.useExternal(it) }
        .collectAsState(initial = false)
    val chosenPackage by context.settingsDataStore.data
        .map { ExternalPlayerStore.chosenPackage(it) }
        .collectAsState(initial = ExternalPlayerStore.ASK_EVERY_TIME)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showPicker by remember { mutableStateOf(false) }

    val players = remember { installedVideoPlayers(context) }

    SettingsGroup(t("use_external_player"), Icons.Default.Audiotrack) {
        SettingsToggleRow(
            icon = Icons.Default.PlayCircle,
            title = t("use_external_player"),
            subtitle = t("use_external_player_hint"),
            checked = useExternal,
            onCheckedChange = { on ->
                scope.launch {
                    context.settingsDataStore.edit { it[ExternalPlayerStore.KEY_USE] = on }
                }
            }
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Which app opens each video — "Ask every time" (chooser) or a fixed player
        ListItem(
            headlineContent = { Text(t("external_player_app"), fontWeight = FontWeight.Medium) },
            supportingContent = {
                val chosen = players.firstOrNull { it.activityInfo.packageName == chosenPackage }
                Text(
                    if (chosen != null) chosen.loadLabel(context.packageManager).toString()
                    else t("external_player_ask"),
                    style = MaterialTheme.typography.bodySmall
                )
            },
            leadingContent = { Icon(Icons.Default.ChevronRight, null) },
            trailingContent = { Icon(Icons.Default.ChevronRight, null) },
            modifier = Modifier.clickable { Haptics.tap(); showPicker = true }
        )
    }

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            icon = { Icon(Icons.Default.Audiotrack, null) },
            title = { Text(t("external_player_app")) },
            text = {
                Column {
                    if (players.isEmpty()) {
                        Text(t("external_player_none_found"), style = MaterialTheme.typography.bodySmall)
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch { context.settingsDataStore.edit { it[ExternalPlayerStore.KEY_PACKAGE] = ExternalPlayerStore.ASK_EVERY_TIME } }
                                showPicker = false
                            }.padding(vertical = 6.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            RadioButton(selected = chosenPackage == ExternalPlayerStore.ASK_EVERY_TIME, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(t("external_player_ask"))
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        players.forEach { player ->
                            val pkg = player.activityInfo.packageName
                            val label = player.loadLabel(context.packageManager).toString()
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    scope.launch { context.settingsDataStore.edit { it[ExternalPlayerStore.KEY_PACKAGE] = pkg } }
                                    showPicker = false
                                }.padding(vertical = 6.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                RadioButton(selected = chosenPackage == pkg, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(label, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text(t("ok")) } }
        )
    }
}

/** Video players installed on this device (apps that resolve an ACTION_VIEW for video). */
private fun installedVideoPlayers(context: Context): List<ResolveInfo> =
    runCatching {
        val probe = Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.parse("content://media/video.mp4"), "video/*") }
        context.packageManager.queryIntentActivities(probe, 0)
            .filter { it.activityInfo?.packageName != context.packageName }
    }.getOrDefault(emptyList())
