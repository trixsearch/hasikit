package com.trixsearch.hasikit.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.ui.draw.clip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.trixsearch.hasikit.themeDataStore
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.flow.first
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

/**
 * One shared sub-screen scaffold (DRY): top bar + back + lazy content.
 * v1.1.15: optional [bottomContent] pinned BELOW the scrollable list (About
 * pins its slogan just above the bottom navigation bar there).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubScreenScaffold(
    title: String,
    navController: NavController,
    // v1.1.15: deliberately BEFORE content — every existing caller passes the
    // screen body as the TRAILING lambda, so content must stay the last param.
    bottomContent: (@Composable () -> Unit)? = null,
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
        Column(
            modifier = Modifier.padding(padding).fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { content() }
            }
            bottomContent?.invoke()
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
    // v1.1.9: the player-control toggles MOVED here from Advanced Settings (request:
    // "all player controls settings goes from Advance settings to Player settings").
    val playerControlLayoutRaw = rememberPlayerControlLayoutRaw()
    val playerControlLayout = com.trixsearch.hasikit.player.ControlLayout.parse(playerControlLayoutRaw)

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
            Spacer(Modifier.height(12.dp))
            // v1.1.9: which controls the player top bar shows — moved in from Advanced.
            PlayerControlsSection(navController, playerControlLayoutRaw, playerControlLayout)
            Spacer(Modifier.height(12.dp))
            // v1.1.15 (request: "advance settings custom aspect ratio settings
            // should be moved to player settings") — moved in from Advanced, and
            // now WIRED INTO the player's aspect cycle (previously configured but
            // never applied).
            CustomAspectRatiosSection(viewModel)
            Spacer(Modifier.height(12.dp))
            // v1.1.15 (request: "chromecast should not shown directly in the
            // player, it is in beta stage only shown when someone enables it from
            // player settings") — the beta opt-in toggle.
            ChromecastSection()
            // v1.1.18 (Metrolist parity, DEFAULT OFF): Android Auto — same
            // toggle pattern as the Chromecast beta gate.
            AndroidAutoSection()
        }
    }
}

/**
 * v1.1.15: Custom Aspect Ratios (moved from Advanced Settings) — user-defined
 * W:H ratios now genuinely join the player's aspect cycle.
 */
@Composable
private fun CustomAspectRatiosSection(viewModel: SettingsViewModel) {
    val customAspectRatios by viewModel.customAspectRatios.collectAsState()
    var showAddRatioDialog by remember { mutableStateOf(false) }
    var newRatioInput by remember { mutableStateOf("") }

    SettingsGroup(t("adv_custom_ratios_title"), Icons.Default.AspectRatio) {
        if (customAspectRatios.isEmpty()) {
            ListItem(
                headlineContent = { Text(t("adv_no_custom_ratios"), style = MaterialTheme.typography.bodyMedium) },
                supportingContent = { Text(t("adv_no_custom_ratios_hint"), style = MaterialTheme.typography.bodySmall) },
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
            headlineContent = { Text(t("adv_add_custom_ratio"), fontWeight = FontWeight.Medium) },
            supportingContent = { Text(t("adv_add_custom_ratio_hint"), style = MaterialTheme.typography.bodySmall) },
            leadingContent = { Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = { Icon(Icons.Default.ChevronRight, null) },
            modifier = Modifier.clickable { showAddRatioDialog = true }
        )
    }

    if (showAddRatioDialog) {
        AlertDialog(
            onDismissRequest = { showAddRatioDialog = false; newRatioInput = "" },
            icon = { Icon(Icons.Default.AspectRatio, null) },
            title = { Text(t("adv_add_ratio_dialog")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t("adv_add_ratio_format"), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = newRatioInput,
                        onValueChange = { newRatioInput = it },
                        label = { Text(t("adv_ratio_label")) },
                        placeholder = { Text(t("adv_ratio_example")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                    )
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
                ) { Text(t("action_add")) }
            },
            dismissButton = { TextButton(onClick = { showAddRatioDialog = false; newRatioInput = "" }) { Text(t("action_cancel")) } }
        )
    }
}

/**
 * v1.1.15: the Chromecast BETA opt-in — the cast button is hidden from the
 * player until this is ON (CastStore). Devices without Google Play services'
 * cast module never see the button at all.
 */
@Composable
private fun ChromecastSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled by context.settingsDataStore.data
        .map { CastStore.enabled(it) }
        .collectAsState(initial = false)
    val scope = rememberCoroutineScope()

    SettingsGroup(t("cast_beta_title"), Icons.Default.Cast) {
        SettingsToggleRow(
            icon = Icons.Default.Cast,
            title = t("cast_beta_title"),
            subtitle = t("cast_beta_hint"),
            checked = enabled,
            onCheckedChange = { on ->
                com.trixsearch.hasikit.util.Haptics.tap()
                scope.launch { context.settingsDataStore.edit { it[CastStore.KEY] = on } }
            }
        )
    }
}

/** v1.1.18 (Metrolist parity, DEFAULT OFF): the Android Auto gate. */
@Composable
private fun AndroidAutoSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled by context.settingsDataStore.data
        .map { AndroidAutoStore.enabled(it) }
        .collectAsState(initial = false)
    val scope = rememberCoroutineScope()

    SettingsGroup(t("android_auto_title"), Icons.Default.DirectionsCar) {
        SettingsToggleRow(
            icon = Icons.Default.DirectionsCar,
            title = t("android_auto_title"),
            subtitle = t("android_auto_hint"),
            checked = enabled,
            onCheckedChange = { on ->
                com.trixsearch.hasikit.util.Haptics.tap()
                scope.launch { context.settingsDataStore.edit { it[AndroidAutoStore.KEY] = on } }
            }
        )
    }
}

/** HapticsSection moved to Advanced Settings (v1.1.12 request:
 * "Move touch vibration settings to Advanced settings") — see
 * AdvancedSettingsScreen, which renders it directly. */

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
                galleryVisible = galleryVisible,
                // v1.1.9: "Show in Gallery" hyperlink — opens Storage Management
                // scrolled+highlighted on the toggle itself.
                onOpenStorageSettings = {
                    navController.navigate(
                        com.trixsearch.hasikit.ui.navigation.Screen.StorageManagement.highlightRoute()
                    )
                }
            )
            Spacer(Modifier.height(12.dp))
            // v1.1.9: MOVED from Advanced Settings (request: "Download multiple files
            // at once should go from Advance settings to Download settings").
            ParallelDownloadsSection()
        }
    }
}

// ─── Appearance ───────────────────────────────────────────────────────────────

/**
 * v1.1.17 REBUILD (request: "theme and appearance selector is not rendering
 * properly, learn it from Metrolist app properly and put the same in Hasikit"):
 * the old screen auto-popped a cramped AlertDialog on EVERY entry
 * (LaunchedEffect(Unit) { showThemeDialog = true }) and dismissing it left a
 * nearly empty page; the font chips sat in ONE non-wrapping Row that clipped
 * off-screen, and the selected accent flashed the wrong swatch (PURPLE initial
 * vs MainActivity's RANDOM default).
 *
 * The Metrolist pattern (their AppearanceSettingsRegistration + ThemeModePreview):
 *  - theme MODES as inline two-tone PREVIEW CARDS (System = half light/half dark)
 *  - a Material You switch that HIDES the accent picker while on (dynamic wins)
 *  - accent swatches in a wrapping FlowRow
 *  - everything rendered INLINE on the screen — no popup, nothing hidden.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AppearanceSettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val appTheme by viewModel.appTheme.collectAsState()
    val dynamicColor by viewModel.dynamicColor.collectAsState()
    val accentTint by viewModel.accentTint.collectAsState()
    // v1.1.18: DataStore writer scope for the Metrolist-parity appearance prefs.
    val editorScope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val themeStyle by viewModel.themeStyle.collectAsState()
    val appFont by viewModel.appFont.collectAsState()

    // v1.1.14 ("put the option to apply fonts from local"): the SAF picker that
    // imports a .ttf/.otf from device storage; the copy happens in the ViewModel
    // on Dispatchers.IO and the Imported font is selected automatically.
    val fontPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importLocalFont(uri)
    }
    // One-shot failure feedback — a failed import keeps the previous font.
    // (The message is resolved in composition — t() is composable — the
    // LaunchedEffect body itself is not a composable context.)
    val fontImportFailed by viewModel.fontImportFailed.collectAsState()
    val importFailedMessage = t("app_font_import_failed")
    val toastContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(fontImportFailed) {
        if (fontImportFailed) {
            android.widget.Toast.makeText(
                toastContext, importFailedMessage, android.widget.Toast.LENGTH_SHORT
            ).show()
            viewModel.consumeFontImportResult()
        }
    }

    SubScreenScaffold(t("settings_appearance"), navController) {
        Column {
            // ── 1. Theme mode — Metrolist-style preview cards ───────────────────
            Text(
                t("app_theme"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                listOf(
                    AppTheme.SYSTEM to t("theme_system"),
                    AppTheme.LIGHT to t("theme_light"),
                    AppTheme.DARK to t("theme_dark")
                ).forEach { (mode, label) ->
                    ThemeModeCard(
                        mode = mode,
                        label = label,
                        selected = appTheme == mode,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            Haptics.tap()
                            viewModel.setTheme(mode)
                        }
                    )
                }
            }

            // ── 2. Material You (Metrolist parity) ──────────────────────────────
            // The wallpaper-derived dynamic color toggle (Android 12+); while ON it
            // overrides the accent tints — so, exactly like Metrolist's "themeColor
            // shown only when Material You is off", the accent section hides.
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                ListItem(
                    headlineContent = { Text(t("material_you"), fontWeight = FontWeight.Medium) },
                    supportingContent = { Text(t("material_you_hint"), style = MaterialTheme.typography.bodySmall) },
                    leadingContent = {
                        Icon(Icons.Default.Palette, null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Switch(
                            checked = dynamicColor,
                            onCheckedChange = { on ->
                                Haptics.tap()
                                viewModel.setDynamicColor(on)
                            }
                        )
                    }
                )
            }

            // ── 3. Accent color + theme style — hidden while Material You is on ──
            if (!dynamicColor) {
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Text(
                    t("accent_color"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Text(
                    t("accent_color_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                androidx.compose.foundation.layout.FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
                ) {
                    AccentTint.entries.forEach { tint ->
                        AccentSwatch(
                            tint = tint,
                            selected = accentTint == tint,
                            onClick = {
                                Haptics.tap()
                                viewModel.setAccentTint(tint)
                            }
                        )
                    }
                }
                if (accentTint == AccentTint.RANDOM) {
                    Text(
                        t("theme_random"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                // Theme style — EXPRESSIVE (default) vs GLASS (v1.1.3 look)
                Text(
                    t("theme_style"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ThemeStyle.EXPRESSIVE to t("theme_style_expressive"),
                        ThemeStyle.GLASS to t("theme_style_glass")
                    ).forEach { (style, label) ->
                        androidx.compose.material3.FilterChip(
                            selected = themeStyle == style,
                            onClick = {
                                Haptics.tap()
                                viewModel.setThemeStyle(style)
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }

            // ── 4. v1.1.18 (Metrolist parity — the FULL option set): palette
            // style, refresh rate, display density, landscape scaling, multiline
            // titles, navigation ────────────────────────────────────────────────
            val paletteStyleName by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.PALETTE_STYLE_KEY] ?: com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.EXPRESSIVE.key }
                .collectAsState(initial = com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.EXPRESSIVE.key)
            val refreshRate by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.REFRESH_RATE_KEY] ?: "system" }
                .collectAsState(initial = "system")
            val densityScale by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.DENSITY_SCALE_KEY]?.toFloatOrNull() ?: 1f }
                .collectAsState(initial = 1f)
            val landscapeScaling by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.LANDSCAPE_SCALING_KEY] ?: false }
                .collectAsState(initial = false)
            val multilineTitles by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.MULTILINE_TITLES_KEY] ?: false }
                .collectAsState(initial = false)
            val showHomeTab by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.SHOW_HOME_TAB_KEY] ?: true }
                .collectAsState(initial = true)
            val showLibraryTab by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.SHOW_LIBRARY_TAB_KEY] ?: true }
                .collectAsState(initial = true)
            val showSettingsTab by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.SHOW_SETTINGS_TAB_KEY] ?: true }
                .collectAsState(initial = true)
            val defaultTab by context.themeDataStore.data
                .map { it[com.trixsearch.hasikit.DEFAULT_TAB_KEY] ?: com.trixsearch.hasikit.ui.navigation.Screen.Home.route }
                .collectAsState(initial = com.trixsearch.hasikit.ui.navigation.Screen.Home.route)

            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            Text(
                t("appearance_palette_style"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.TONAL_SPOT to t("palette_tonal_spot"),
                    com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.VIBRANT to t("palette_vibrant"),
                    com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.EXPRESSIVE to t("palette_expressive"),
                    com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.MONOCHROME to t("palette_monochrome"),
                    com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.NEUTRAL to t("palette_neutral")
                ).forEach { (style, label) ->
                    androidx.compose.material3.FilterChip(
                        selected = paletteStyleName == style.key,
                        onClick = {
                            Haptics.tap()
                            editorScope.launch {
                                context.themeDataStore.edit { it[com.trixsearch.hasikit.PALETTE_STYLE_KEY] = style.key }
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }

            Text(
                t("appearance_refresh_rate"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "system" to t("refresh_rate_system"),
                    "max" to t("refresh_rate_maximum"),
                    "90" to "90 Hz",
                    "120" to "120 Hz",
                    "144" to "144 Hz"
                ).forEach { (mode, label) ->
                    androidx.compose.material3.FilterChip(
                        selected = refreshRate == mode,
                        onClick = {
                            Haptics.tap()
                            editorScope.launch {
                                context.themeDataStore.edit { it[com.trixsearch.hasikit.REFRESH_RATE_KEY] = mode }
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }

            Text(
                t("appearance_density"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    1.0f to t("density_native"),
                    0.95f to t("density_slightly_compact"),
                    0.9f to t("density_compact"),
                    0.85f to t("density_very_compact")
                ).forEach { (scale, label) ->
                    androidx.compose.material3.FilterChip(
                        selected = kotlin.math.abs(densityScale - scale) < 0.01f,
                        onClick = {
                            Haptics.tap()
                            editorScope.launch {
                                context.themeDataStore.edit { it[com.trixsearch.hasikit.DENSITY_SCALE_KEY] = scale.toString() }
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }

            ListItem(
                headlineContent = { Text(t("appearance_landscape_scaling"), fontWeight = FontWeight.Medium) },
                supportingContent = { Text(t("appearance_landscape_scaling_hint"), style = MaterialTheme.typography.bodySmall) },
                leadingContent = {
                    Icon(
                        androidx.compose.material.icons.Icons.Default.ScreenRotation,
                        null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                trailingContent = {
                    Switch(
                        checked = landscapeScaling,
                        onCheckedChange = { on ->
                            Haptics.tap()
                            editorScope.launch {
                                context.themeDataStore.edit { it[com.trixsearch.hasikit.LANDSCAPE_SCALING_KEY] = on }
                            }
                        }
                    )
                }
            )
            ListItem(
                headlineContent = { Text(t("appearance_multiline_titles"), fontWeight = FontWeight.Medium) },
                supportingContent = { Text(t("appearance_multiline_titles_hint"), style = MaterialTheme.typography.bodySmall) },
                leadingContent = {
                    Icon(
                        androidx.compose.material.icons.Icons.Default.Notes,
                        null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                trailingContent = {
                    Switch(
                        checked = multilineTitles,
                        onCheckedChange = { on ->
                            Haptics.tap()
                            editorScope.launch {
                                context.themeDataStore.edit { it[com.trixsearch.hasikit.MULTILINE_TITLES_KEY] = on }
                            }
                        }
                    )
                }
            )

            // Navigation — tab visibility + default open tab (Metrolist parity).
            Text(
                t("appearance_navigation"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                data class TabChoice(val route: String, val label: String, val visible: Boolean, val set: (Boolean) -> Unit)
                val homeRoute = com.trixsearch.hasikit.ui.navigation.Screen.Home.route
                listOf(
                    TabChoice(homeRoute, t("appearance_show_home_tab"), showHomeTab) { on ->
                        editorScope.launch { context.themeDataStore.edit { it[com.trixsearch.hasikit.SHOW_HOME_TAB_KEY] = on } }
                    },
                    TabChoice(com.trixsearch.hasikit.ui.navigation.Screen.Library.route, t("appearance_show_library_tab"), showLibraryTab) { on ->
                        editorScope.launch { context.themeDataStore.edit { it[com.trixsearch.hasikit.SHOW_LIBRARY_TAB_KEY] = on } }
                    },
                    TabChoice(com.trixsearch.hasikit.ui.navigation.Screen.Settings.route, t("appearance_show_settings_tab"), showSettingsTab) { on ->
                        editorScope.launch { context.themeDataStore.edit { it[com.trixsearch.hasikit.SHOW_SETTINGS_TAB_KEY] = on } }
                    }
                ).forEach { tab ->
                    androidx.compose.material3.FilterChip(
                        selected = tab.visible,
                        onClick = { Haptics.tap(); tab.set(!tab.visible) },
                        label = { Text(tab.label) }
                    )
                }
            }
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    com.trixsearch.hasikit.ui.navigation.Screen.Home.route to t("nav_home"),
                    com.trixsearch.hasikit.ui.navigation.Screen.Library.route to t("nav_library"),
                    com.trixsearch.hasikit.ui.navigation.Screen.Settings.route to t("nav_settings")
                ).filter { (route, _) ->
                    // Only VISIBLE tabs can be the default (Home always can — the
                    // easter-egg fallback when everything is hidden).
                    route == com.trixsearch.hasikit.ui.navigation.Screen.Home.route ||
                        (route == com.trixsearch.hasikit.ui.navigation.Screen.Library.route && showLibraryTab) ||
                        (route == com.trixsearch.hasikit.ui.navigation.Screen.Settings.route && showSettingsTab)
                }.forEach { (route, label) ->
                    androidx.compose.material3.FilterChip(
                        selected = defaultTab == route,
                        onClick = {
                            Haptics.tap()
                            editorScope.launch {
                                context.themeDataStore.edit { it[com.trixsearch.hasikit.DEFAULT_TAB_KEY] = route }
                            }
                        },
                        label = { Text("${t("appearance_default_tab")}: $label") }
                    )
                }
            }

            // ── 4. Font family — wrapping FlowRow (v1.1.17 fix: the old single
            // Row clipped the last chips off-screen on narrow displays) ─────────
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            ListItem(
                headlineContent = { Text(t("app_font"), fontWeight = FontWeight.Medium) },
                supportingContent = {
                    Text(t("app_font_hint"), style = MaterialTheme.typography.bodySmall)
                },
                leadingContent = {
                    Icon(Icons.Default.FontDownload, null, tint = MaterialTheme.colorScheme.primary)
                }
            )
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // v1.1.14: every bundled face previews in its own font (Inter,
                // Poppins, Manrope, Nunito — the v1.1.13 generic Android families
                // looked identical to the system font, which is exactly why
                // "changing of fonts is not working" felt true).
                com.trixsearch.hasikit.ui.theme.AppFont.entries.forEach { font ->
                    androidx.compose.material3.FilterChip(
                        selected = appFont == font,
                        onClick = {
                            Haptics.tap()
                            viewModel.setAppFont(font)
                        },
                        label = { Text(font.label, fontFamily = font.family) }
                    )
                }
                // v1.1.14 ("put the option to apply fonts from local"): import a
                // .ttf/.otf from device storage — the file is copied into the app
                // and becomes the Imported font selection.
                androidx.compose.material3.FilterChip(
                    selected = false,
                    onClick = {
                        Haptics.tap()
                        fontPicker.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream"))
                    },
                    label = {
                        Text(
                            t("app_font_import"),
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.FileUpload,
                            null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
        }
    }
}

/**
 * v1.1.17 (Metrolist parity): the two-tone theme preview card, ported from
 * Metrolist's ThemeModePreview — System is literally half light / half dark so
 * the meaning of each mode is readable at a glance, the selected card gets a
 * primary border + a check next to its label.
 */
@Composable
private fun ThemeModeCard(
    mode: AppTheme,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // Metrolist's exact preview surfaces
    val light = androidx.compose.ui.graphics.Color(0xFFF4F1EC)
    val dark = androidx.compose.ui.graphics.Color(0xFF292725)
    // v1.1.20 (request: "all three rectangles and their borders are not
    // looking good — make them a little curve"): the previews are properly
    // rounded now — the CLIP makes the half-light/half-dark fills follow the
    // rounded shape, and the border ring matches it (the old square fills sat
    // inside a rounded border).
    Column(
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                )
        ) {
            when (mode) {
                AppTheme.SYSTEM -> {
                    Box(Modifier.weight(1f).fillMaxHeight().background(light))
                    Box(Modifier.weight(1f).fillMaxHeight().background(dark))
                }
                AppTheme.LIGHT -> Box(Modifier.fillMaxSize().background(light))
                AppTheme.DARK -> Box(Modifier.fillMaxSize().background(dark))
            }
        }
        Row(
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            modifier = Modifier.padding(top = 6.dp)
        ) {
            if (selected) {
                Icon(
                    Icons.Default.Check,
                    null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

// ─── About ───────────────────────────────────────────────────────────────────

@Composable
fun AboutSettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    // v1.1.15 (request): "the support thing should be in the last of the screen
    // just before nav bar" — the slogan is pinned at the BOTTOM of the About
    // screen via the scaffold's bottom slot, and tapping the version/release
    // badges navigates to the Updates settings ("if someone click in release
    // button, he will navigate to updates settings").
    SubScreenScaffold(
        title = t("settings_about"),
        navController = navController,
        bottomContent = { SanatanDharmaSlogan() }
    ) {
        Column {
            AboutSection(
                onOpenChat = { navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.MaintainerChat.route) },
                onOpenUpdates = {
                    com.trixsearch.hasikit.util.Haptics.tap()
                    navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.UpdatesSettings.route)
                }
            )
        }
    }
}

// ─── External player store + setting UI ───────────────────────────────────────

/**
 * v1.1.8 (issue #17): DataStore keys for "Use External player to play video".
 * Read by the Player nav gate (NavGraph) and written by the settings toggle.
 */
/**
 * v1.1.15: DataStore key for the Chromecast BETA toggle (Player Settings).
 * The cast button is HIDDEN from the player until the user opts in — the
 * crash log showed a FragmentActivity IllegalStateException on tap plus
 * "Failed to load module from Google Play services" noise on devices without
 * the cast module, so the whole feature ships behind an explicit opt-in.
 */
object CastStore {
    val KEY = booleanPreferencesKey("chromecast_beta")

    fun enabled(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY] ?: false
}

/**
 * v1.1.20 — संगम दृश्य (Sangam Drishya / Watch Together) settings. The master
 * toggle gates the player's party button (DEFAULT ON — the feature ships
 * visible; unlike the beta Cast/Auto toggles it is stable).
 */
object WatchPartyStore {
    val KEY = booleanPreferencesKey("watch_party_enabled")

    fun enabled(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY] ?: true
}

/**
 * v1.1.18: Android Auto toggle (Metrolist parity — DEFAULT OFF, like Chromecast).
 * When off, the AndroidAutoService hands out NO session, so head units see nothing.
 */
object AndroidAutoStore {
    val KEY = booleanPreferencesKey("android_auto_enabled")

    fun enabled(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY] ?: false

    /** One-shot blocking read for the service's onGetSession gate (binder thread). */
    fun blockingEnabled(context: android.content.Context): Boolean = runCatching {
        kotlinx.coroutines.runBlocking {
            enabled(context.settingsDataStore.data.first())
        }
    }.getOrDefault(false)
}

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

    // v1.1.9: videoCapableApps — EVERY installed video app (the manifest <queries>
    // declaration makes them visible; the old probe only saw a couple of packages,
    // which is why the picker listed only Photos).
    val players = remember { com.trixsearch.hasikit.ui.screens.home.videoCapableApps(context) }

    SettingsGroup(t("use_external_player"), Icons.Default.Audiotrack) {
        SettingsToggleRow(
            icon = Icons.Default.PlayCircle,
            title = t("use_external_player"),
            subtitle = t("use_external_player_hint"),
            checked = useExternal,
            onCheckedChange = { on ->
                com.trixsearch.hasikit.util.Haptics.tap()
                scope.launch {
                    context.settingsDataStore.edit { it[ExternalPlayerStore.KEY_USE] = on }
                    com.trixsearch.hasikit.util.ContinuousLogger.log(
                        "Settings", "user action: use external player → $on"
                    )
                }
            }
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // v1.1.9: relabelled to "Open in other app (selection)" — this is the row
        // where the remembered Open-in choice is changed (per the request).
        ListItem(
            headlineContent = { Text(t("open_in_other_app"), fontWeight = FontWeight.Medium) },
            supportingContent = {
                val chosen = players.firstOrNull { it.first == chosenPackage }
                Text(
                    if (chosen != null) chosen.second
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
            title = { Text(t("open_in_other_app")) },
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
                        players.forEach { (pkg, label) ->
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

// ── v1.1.9: moved sections (Downloads / Player) + shared DataStore reads ────────

/** v1.1.9: shared DataStore read of the persisted player-control layout (DRY — used
 *  by the Player settings screen). */
@Composable
fun rememberPlayerControlLayoutRaw(): String? {
    val context = androidx.compose.ui.platform.LocalContext.current
    var raw by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        context.settingsDataStore.data.collect { prefs ->
            raw = prefs[KEY_PLAYER_CONTROL_LAYOUT_SUB]
        }
    }
    return raw
}

/** v1.1.9: shared DataStore read of the parallel-downloads toggle (DRY). */
@Composable
private fun rememberParallelDownloads(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        context.settingsDataStore.data.collect { prefs ->
            enabled = prefs[com.trixsearch.hasikit.download.DownloadGate.KEY_PARALLEL_DOWNLOADS] ?: false
        }
    }
    return enabled
}

private val KEY_PLAYER_CONTROL_LAYOUT_SUB =
    androidx.datastore.preferences.core.stringPreferencesKey("player_control_layout")

/**
 * v1.1.9: "Download Multiple Files at Once" — MOVED here from Advanced Settings
 * (request: "Download multiple files at once should go from Advance settings to
 * Download settings"). One-by-one is the default; parallel shares the bandwidth.
 */
@Composable
fun ParallelDownloadsSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val parallel = rememberParallelDownloads()

    SettingsGroup(t("download_multiple_files"), Icons.Default.Downloading) {
        ListItem(
            headlineContent = { Text(t("download_multiple_files"), fontWeight = FontWeight.Medium) },
            supportingContent = {
                Text(
                    if (parallel) t("download_parallel_hint") else t("download_sequential_hint"),
                    style = MaterialTheme.typography.bodySmall
                )
            },
            leadingContent = { Icon(Icons.Default.Downloading, null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = {
                androidx.compose.material3.Switch(
                    checked = parallel,
                    onCheckedChange = { on ->
                        com.trixsearch.hasikit.util.Haptics.tap()
                        scope.launch {
                            context.settingsDataStore.edit {
                                it[com.trixsearch.hasikit.download.DownloadGate.KEY_PARALLEL_DOWNLOADS] = on
                            }
                            com.trixsearch.hasikit.util.ContinuousLogger.log(
                                "Settings", "user action: parallel downloads → $on"
                            )
                        }
                    }
                )
            }
        )
    }
}

/**
 * v1.1.9: the player top-bar CONTROL editor — MOVED here from Advanced Settings
 * (request: "all player controls settings goes from Advance settings to Player
 * settings"), including the Subtitle Appearance entry.
 */
@Composable
fun PlayerControlsSection(
    navController: NavController,
    playerControlLayoutRaw: String?,
    playerControlLayout: List<com.trixsearch.hasikit.player.PlayerControl>
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    SettingsGroup(
        "${t("player_controls")} (${playerControlLayout.size}/${com.trixsearch.hasikit.player.ControlLayout.MAX_TOP_CONTROLS})",
        Icons.Default.Tune
    ) {
        ListItem(
            headlineContent = { Text(t("subtitle_appearance"), fontWeight = FontWeight.Medium) },
            supportingContent = {
                Text(t("subtitle_appearance_hint"), style = MaterialTheme.typography.bodySmall)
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
                        if (enabled) t("player_control_shown") else t("player_control_hidden"),
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingContent = { Icon(Icons.Default.Tune, null, tint = MaterialTheme.colorScheme.primary) },
                trailingContent = {
                    androidx.compose.material3.Switch(
                        checked = enabled,
                        onCheckedChange = { on ->
                            com.trixsearch.hasikit.util.Haptics.tap()
                            scope.launch {
                                val updated = com.trixsearch.hasikit.player.ControlLayout.toggle(
                                    playerControlLayoutRaw, control
                                )
                                context.settingsDataStore.edit {
                                    it[KEY_PLAYER_CONTROL_LAYOUT_SUB] = updated
                                }
                            }
                        }
                    )
                }
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}

/**
 * v1.1.20 — संगम दृश्य (Sangam Drishya / Watch Together) SETTINGS.
 *
 * Request: "the Watch together settings should be in the settings panel too,
 * give settings related to watch together inside it, and since the app already
 * uses Telegram as its backend, give anybody the option to copy the codes it
 * generates and send them to someone in Telegram or another app."
 *
 *  - the master toggle gates the player's party button (WatchPartyStore);
 *  - the "how it works" rows explain HOST / CO-HOST / WATCHER roles;
 *  - the share row explains the invite: the host shares the 6-character code
 *    (or hasikit://watchparty/<code>) through ANY app — Telegram included.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchPartySettingsScreen(navController: NavController) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val enabled by context.settingsDataStore.data
        .map { WatchPartyStore.enabled(it) }
        .collectAsState(initial = true)
    // v1.1.21 (Metrolist Listen Together parity): approval / volume-sync /
    // blocked-users settings.
    val sangam by com.trixsearch.hasikit.party.SangamSettings.observe(context)
        .collectAsState(initial = Triple(
            com.trixsearch.hasikit.party.SangamSettings.DEFAULT_AUTO_APPROVE,
            com.trixsearch.hasikit.party.SangamSettings.DEFAULT_SYNC_VOLUME,
            emptySet()
        ))
    var showHowItWorks by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var showBlockedEditor by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val (autoApprove, syncVolume, blocked) = sangam

    SubScreenScaffold(title = com.trixsearch.hasikit.util.t("watch_party_settings_title"), navController = navController) {
        SettingsGroup(
            com.trixsearch.hasikit.util.t("watch_party_settings_title"),
            androidx.compose.material.icons.Icons.Default.Group
        ) {
            SettingsToggleRow(
                icon = androidx.compose.material.icons.Icons.Default.Group,
                title = com.trixsearch.hasikit.util.t("watch_party_toggle_title"),
                subtitle = com.trixsearch.hasikit.util.t("watch_party_toggle_hint"),
                checked = enabled,
                onCheckedChange = { on ->
                    com.trixsearch.hasikit.util.Haptics.tap()
                    scope.launch { context.settingsDataStore.edit { it[WatchPartyStore.KEY] = on } }
                }
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SettingsToggleRow(
                icon = androidx.compose.material.icons.Icons.Default.HowToReg,
                title = com.trixsearch.hasikit.util.t("watch_party_auto_approve_title"),
                subtitle = com.trixsearch.hasikit.util.t("watch_party_auto_approve_hint"),
                checked = autoApprove,
                onCheckedChange = { on ->
                    com.trixsearch.hasikit.util.Haptics.tap()
                    scope.launch { com.trixsearch.hasikit.party.SangamSettings.setAutoApprove(context, on) }
                }
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SettingsToggleRow(
                icon = androidx.compose.material.icons.Icons.Default.VolumeUp,
                title = com.trixsearch.hasikit.util.t("watch_party_sync_volume_title"),
                subtitle = com.trixsearch.hasikit.util.t("watch_party_sync_volume_hint"),
                checked = syncVolume,
                onCheckedChange = { on ->
                    com.trixsearch.hasikit.util.Haptics.tap()
                    scope.launch { com.trixsearch.hasikit.party.SangamSettings.setSyncVolume(context, on) }
                }
            )
        }
        SettingsGroup(
            com.trixsearch.hasikit.util.t("watch_party_moderation_title"),
            androidx.compose.material.icons.Icons.Default.Block
        ) {
            // Blocked users — tap to open the editor (add / unblock).
            ListItem(
                headlineContent = { Text(com.trixsearch.hasikit.util.t("watch_party_blocked_title"), fontWeight = FontWeight.Medium) },
                supportingContent = {
                    Text(
                        if (blocked.isEmpty()) com.trixsearch.hasikit.util.t("watch_party_blocked_empty")
                        else com.trixsearch.hasikit.util.t("watch_party_blocked_count").replace("%1", blocked.size.toString()),
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.Block, null, tint = MaterialTheme.colorScheme.error) },
                trailingContent = { Icon(androidx.compose.material.icons.Icons.Default.ChevronRight, null) },
                modifier = Modifier.clickable {
                    com.trixsearch.hasikit.util.Haptics.tap(); showBlockedEditor = true
                }
            )
        }
        SettingsGroup(
            com.trixsearch.hasikit.util.t("watch_party_how_title"),
            androidx.compose.material.icons.Icons.Default.Info
        ) {
            ListItem(
                headlineContent = { Text(com.trixsearch.hasikit.util.t("watch_party_role_host"), fontWeight = FontWeight.Medium) },
                supportingContent = { Text(com.trixsearch.hasikit.util.t("watch_party_role_host_hint"), style = MaterialTheme.typography.bodySmall) },
                leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.MilitaryTech, null, tint = MaterialTheme.colorScheme.primary) }
            )
            ListItem(
                headlineContent = { Text(com.trixsearch.hasikit.util.t("watch_party_role_watcher"), fontWeight = FontWeight.Medium) },
                supportingContent = { Text(com.trixsearch.hasikit.util.t("watch_party_role_watcher_hint"), style = MaterialTheme.typography.bodySmall) },
                leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.Person, null, tint = MaterialTheme.colorScheme.primary) }
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            ListItem(
                headlineContent = { Text(com.trixsearch.hasikit.util.t("watch_party_share_hint_title"), fontWeight = FontWeight.Medium) },
                supportingContent = { Text(com.trixsearch.hasikit.util.t("watch_party_share_hint_body"), style = MaterialTheme.typography.bodySmall) },
                leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.Share, null, tint = MaterialTheme.colorScheme.primary) }
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            // v1.1.21: the "How it works" manual (Metrolist parity).
            ListItem(
                headlineContent = { Text(com.trixsearch.hasikit.util.t("watch_party_manual_title"), fontWeight = FontWeight.Medium) },
                supportingContent = { Text(com.trixsearch.hasikit.util.t("watch_party_manual_hint"), style = MaterialTheme.typography.bodySmall) },
                leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.MenuBook, null, tint = MaterialTheme.colorScheme.primary) },
                trailingContent = { Icon(androidx.compose.material.icons.Icons.Default.ChevronRight, null) },
                modifier = Modifier.clickable {
                    com.trixsearch.hasikit.util.Haptics.tap(); showHowItWorks = true
                }
            )
        }
    }

    // ── the How-it-works manual ───────────────────────────────────────────────
    if (showHowItWorks) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showHowItWorks = false },
            icon = { Icon(androidx.compose.material.icons.Icons.Default.MenuBook, null) },
            title = { Text(com.trixsearch.hasikit.util.t("watch_party_manual_title"), fontWeight = FontWeight.Bold) },
            text = { Text(com.trixsearch.hasikit.util.t("watch_party_manual_body")) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showHowItWorks = false }) {
                    Text(com.trixsearch.hasikit.util.t("ok"))
                }
            }
        )
    }

    // ── the blocked-users editor ──────────────────────────────────────────────
    if (showBlockedEditor) {
        var newName by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showBlockedEditor = false },
            icon = { Icon(androidx.compose.material.icons.Icons.Default.Block, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(com.trixsearch.hasikit.util.t("watch_party_blocked_title"), fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    if (blocked.isEmpty()) {
                        Text(com.trixsearch.hasikit.util.t("watch_party_blocked_empty"), style = MaterialTheme.typography.bodySmall)
                    } else {
                        blocked.sorted().forEach { name ->
                            ListItem(
                                headlineContent = { Text(name) },
                                trailingContent = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        com.trixsearch.hasikit.util.Haptics.tap()
                                        scope.launch {
                                            com.trixsearch.hasikit.party.SangamSettings.setBlocked(
                                                context, blocked - name
                                            )
                                        }
                                    }) { Text(com.trixsearch.hasikit.util.t("watch_party_unblock")) }
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        label = { Text(com.trixsearch.hasikit.util.t("watch_party_block_add_hint")) },
                        trailingIcon = {
                            androidx.compose.material3.TextButton(onClick = {
                                if (newName.isNotBlank()) {
                                    com.trixsearch.hasikit.util.Haptics.tap()
                                    val add = newName.trim().lowercase()
                                    scope.launch {
                                        com.trixsearch.hasikit.party.SangamSettings.setBlocked(context, blocked + add)
                                    }
                                    newName = ""
                                }
                            }) { Text(com.trixsearch.hasikit.util.t("watch_party_block_add")) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showBlockedEditor = false }) {
                    Text(com.trixsearch.hasikit.util.t("ok"))
                }
            }
        )
    }
}
