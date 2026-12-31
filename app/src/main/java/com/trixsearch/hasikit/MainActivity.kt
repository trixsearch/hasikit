package com.trixsearch.hasikit

import android.content.Intent
import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.scale
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.trixsearch.hasikit.player.HasikitPlayer
import com.trixsearch.hasikit.telegram.domain.repository.TelegramAuthRepository
import com.trixsearch.hasikit.ui.navigation.NavGraph
import com.trixsearch.hasikit.ui.navigation.Screen
import com.trixsearch.hasikit.ui.theme.AccentTint
import com.trixsearch.hasikit.ui.theme.AppTheme
import com.trixsearch.hasikit.ui.theme.HasikitTheme
import com.trixsearch.hasikit.ui.theme.ThemeStyle
import com.trixsearch.hasikit.util.APP_LANGUAGE_KEY
import com.trixsearch.hasikit.util.AppLanguage
import com.trixsearch.hasikit.util.appLanguageDataStore
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "MainActivity"
val Context.themeDataStore by preferencesDataStore(name = "hasikit_theme")
val THEME_KEY = stringPreferencesKey("app_theme")
// v1.1.3: accent tint (Settings → Appearance → Accent Color) — same DataStore as the theme
val ACCENT_KEY = stringPreferencesKey("accent_tint")
// v1.1.4: theme style — EXPRESSIVE (M3 spec, default) or GLASS (v1.1.3 look)
val THEME_STYLE_KEY = stringPreferencesKey("theme_style")
// v1.1.13 (Metrolist parity — "in the metrolist they have material you option, do the
// same for me too"): Material You dynamic color from the wallpaper (Android 12+).
val DYNAMIC_COLOR_KEY = booleanPreferencesKey("dynamic_color")
// v1.1.13 (Metrolist parity — "they have changing of font optons, so I want that
// too"): app-wide font family selection.
val APP_FONT_KEY = stringPreferencesKey("app_font")
// v1.1.14 ("put the option to apply fonts from local"): the app-relative path of
// the font file the user imported from device storage (Settings → Appearance →
// Font → Import from device). Backs the AppFont.LOCAL selection.
val LOCAL_FONT_PATH_KEY = stringPreferencesKey("local_font_path")

// ── v1.1.18 (Metrolist parity — the full Appearance option set) ──────────────
// Palette style (seed chroma tuning — see ThemePaletteStyle).
val PALETTE_STYLE_KEY = stringPreferencesKey("palette_style")
// Preferred refresh rate: "system" | "max" | "90" | "120" | "144" (Hz, as string).
val REFRESH_RATE_KEY = stringPreferencesKey("preferred_refresh_rate")
// Display density scale, stored as a string ("1.0", "0.95", "0.9", "0.85").
val DENSITY_SCALE_KEY = stringPreferencesKey("display_density_scale")
// Landscape scaling — extra density reduction in landscape (more content).
val LANDSCAPE_SCALING_KEY = booleanPreferencesKey("landscape_scaling")
// Multiline card titles (1 ↔ 2 lines).
val MULTILINE_TITLES_KEY = booleanPreferencesKey("multiline_titles")
// Bottom navigation: tab visibility + the tab the app opens on launch.
val SHOW_HOME_TAB_KEY = booleanPreferencesKey("show_home_tab")
val SHOW_LIBRARY_TAB_KEY = booleanPreferencesKey("show_library_tab")
val SHOW_SETTINGS_TAB_KEY = booleanPreferencesKey("show_settings_tab")
val DEFAULT_TAB_KEY = stringPreferencesKey("default_open_tab")

/** v1.1.18: video-card title lines (1 or 2) — provided app-wide via CompositionLocal. */
val LocalMultilineTitles = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * v1.1.18 (Metrolist's RefreshRatePreference port): apply the preferred refresh
 * rate to this window — "system" leaves it alone, "max" picks the highest
 * supported mode, a number picks that exact Hz (or the nearest below).
 */
@Suppress("DEPRECATION")
private fun android.app.Activity.applyRefreshRatePreference(mode: String) {
    if (mode == "system") return
    val display = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        display ?: return
    } else {
        @Suppress("DEPRECATION") windowManager.defaultDisplay ?: return
    }
    val modes = display.supportedModes
    val requested = when (mode) {
        "max" -> modes.maxOfOrNull { it.refreshRate } ?: return
        else -> mode.toFloatOrNull() ?: return
    }
    // Exact match wins; otherwise the highest mode that does not EXCEED it.
    val best = modes.filter { it.refreshRate <= requested + 1f }.maxByOrNull { it.refreshRate }
        ?: modes.maxByOrNull { it.refreshRate } ?: return
    runCatching {
        val attrs = window.attributes
        attrs.preferredDisplayModeId = best.modeId
        window.attributes = attrs
        Log.d(TAG, "refresh rate applied: ${best.refreshRate}Hz (mode ${best.modeId})")
    }
}

// Fix NavController crash: popBackStack with stale destination ID
// Use Screen.Home.route as the explicit popUpTo target instead of findStartDestination().id
// which resolves to a resource ID that may not exist in the back stack after navigation
private val HIDE_BOTTOM_NAV_ROUTES = setOf(
    Screen.Auth.route,
    Screen.Splash.route,
    Screen.Player.route,
    // v1.1.5: full-screen chat UIs hide the bottom bar — its ~80dp height was
    // the gap between the chat input bar and the keyboard (request: "message
    // typing area is too much above from real keyboard, make it stick to it").
    Screen.MaintainerChat.route,
    Screen.RequestContent.route
)

@AndroidEntryPoint
// v1.1.15 (Chromecast crash fix): androidx.mediarouter's route-chooser dialog
// requires the hosting activity to be a FragmentActivity — "The activity must
// be a subclass of FragmentActivity" crashed the app on every cast-button tap
// (user log, 16:22:28). FragmentActivity extends ComponentActivity, so the
// whole Compose/Hilt stack keeps working unchanged.
// v1.1.17: launchMode=singleTop so a stream of ACTION_VIEW / ACTION_SEND
// hand-offs (Files "open with", share sheet) reuses THIS activity through
// onNewIntent instead of stacking a fresh activity per video.
class MainActivity : androidx.fragment.app.FragmentActivity() {

    @Inject lateinit var player: HasikitPlayer
    @Inject lateinit var telegramAuthRepository: TelegramAuthRepository
    // v1.1.9: injected for the startup crash prompt (Module 3) — the TDLib Sender
    // (Module 4) needs the app-level client service.
    @Inject lateinit var telegramClientService: com.trixsearch.hasikit.telegram.service.TelegramClientService

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> Log.d(TAG, "POST_NOTIFICATIONS granted=$granted") }

    // v1.1.17: the external playback request from OTHER apps — ACTION_VIEW
    // ("open with", VLC-style) AND ACTION_SEND (share sheet). A mutable state
    // (not a val captured from onCreate) so onNewIntent can hand in a fresh URI
    // while the activity is already alive.
    private val externalVideoUri = androidx.compose.runtime.mutableStateOf<android.net.Uri?>(null)

    /**
     * v1.1.17: pull the shared/opened video URI out of an inbound intent.
     * ACTION_VIEW carries it in [Intent.getData]; ACTION_SEND carries it in the
     * EXTRA_STREAM extra (the share sheet contract).
     * v1.1.18: hasikit://watchparty/&lt;CODE&gt; deep links (issue #16) are routed to
     * the WatchPartyController instead.
     */
    private fun externalVideoFrom(intent: Intent?): android.net.Uri? {
        if (intent == null) return null
        if (intent.action == Intent.ACTION_VIEW) {
            val data = intent.data
            // v1.1.18: the Watch Party invite deep link — hasikit://watchparty/ABC123.
            if (data != null && data.scheme == "hasikit" && data.host == "watchparty") {
                data.lastPathSegment?.let { code ->
                    com.trixsearch.hasikit.party.WatchPartyController.offerDeepLinkCode(code)
                    Log.d(TAG, "watch-party deep link code=$code")
                }
                return null
            }
            return data
        }
        if (intent.action == Intent.ACTION_SEND) {
            return androidx.core.content.IntentCompat.getParcelableExtra(
                intent, Intent.EXTRA_STREAM, android.net.Uri::class.java
            )
        }
        return null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // v1.1.17: another app sent us a video while Hasikit was already running.
        // v1.1.18: watch-party deep links land here too (singleTop activity).
        externalVideoFrom(intent)?.let { uri ->
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            Log.d(TAG, "onNewIntent external video: $uri")
            externalVideoUri.value = uri
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "onCreate")
        requestNotificationPermissionIfNeeded()

        // Restore Telegram session before UI renders
        lifecycleScope.launch {
            Log.d(TAG, "restoreSession start")
            telegramAuthRepository.restoreSession()
            Log.d(TAG, "restoreSession complete")
        }

        enableEdgeToEdge()

        // Handle external video intent (ACTION_VIEW from other apps)
        externalVideoUri.value = externalVideoFrom(intent)
        // v1.1.15 (local-video fix): ACTION_VIEW grants are TRANSIENT — they die
        // with the activity, and replaying the same URI then failed with a Source
        // error (EACCES). Take the persistable grant when the sender offers one so
        // the URI survives recreation; when it doesn't, the player falls back to
        // the MediaStore twin (see LocalMedia).
        externalVideoUri.value?.let { uri ->
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }

        setContent {
            val themeString by themeDataStore.data
                .map { it[THEME_KEY] ?: AppTheme.DARK.name }
                .collectAsStateWithLifecycle(initialValue = AppTheme.DARK.name)

            val appTheme = remember(themeString) {
                runCatching { AppTheme.valueOf(themeString) }.getOrDefault(AppTheme.DARK)
            }

            // v1.1.3: selected accent tint — v1.1.13: RANDOM is the DEFAULT (the
            // request: "by default put Expressive M3 Random theme for anyone, than
            // he can change accordingly") — every video rolls a hash-stable palette
            // right out of the box; a stored explicit choice still wins.
            val accentString by themeDataStore.data
                .map { it[ACCENT_KEY] ?: AccentTint.RANDOM.key }
                .collectAsStateWithLifecycle(initialValue = AccentTint.RANDOM.key)
            val storedAccent = remember(accentString) { AccentTint.fromKey(accentString) }
            // v1.1.7 (issue #15 pt.18): RANDOM mode — the accent follows the
            // RandomThemeBus (rolled by every video that opens, hash-stable per
            // video, exactly like Metrolist's per-song dynamic theme). Any other
            // stored accent keeps working unchanged.
            val rolledAccent by com.trixsearch.hasikit.ui.theme.RandomThemeBus.accent
                .collectAsStateWithLifecycle()
            val accentTint = if (storedAccent == AccentTint.RANDOM) rolledAccent else storedAccent

            // v1.1.4: theme style — EXPRESSIVE (Material 3 spec look) is the default;
            // GLASS keeps the v1.1.3 glass morphism look available.
            val styleString by themeDataStore.data
                .map { it[THEME_STYLE_KEY] ?: ThemeStyle.EXPRESSIVE.key }
                .collectAsStateWithLifecycle(initialValue = ThemeStyle.EXPRESSIVE.key)
            val themeStyle = remember(styleString) { ThemeStyle.fromKey(styleString) }

            // v1.1.13: Material You (Android 12+ wallpaper colors) + app-wide font —
            // both live in the theme DataStore and are editable in Appearance.
            val dynamicColor by themeDataStore.data
                .map { it[DYNAMIC_COLOR_KEY] ?: false }
                .collectAsStateWithLifecycle(initialValue = false)
            val appFontName by themeDataStore.data
                .map { it[APP_FONT_KEY] ?: com.trixsearch.hasikit.ui.theme.AppFont.SYSTEM.key }
                .collectAsStateWithLifecycle(initialValue = com.trixsearch.hasikit.ui.theme.AppFont.SYSTEM.key)
            val appFont = remember(appFontName) { com.trixsearch.hasikit.ui.theme.AppFont.fromKey(appFontName) }
            // v1.1.14: the imported font file backing the LOCAL selection. Read as
            // an app-relative path so the file survives direct-boot/backup restores;
            // a missing file simply falls back to the system font (importedFontFamily
            // returns null).
            val localFontPath by themeDataStore.data
                .map { it[LOCAL_FONT_PATH_KEY] ?: "" }
                .collectAsStateWithLifecycle(initialValue = "")
            val localFontFile = remember(localFontPath) {
                localFontPath.takeIf { it.isNotBlank() }
                    ?.let { java.io.File(filesDir, it) }
            }

            // v1.1.2: live in-app language — collected from the same DataStore the
            // Language screen writes, provided via CompositionLocal so translated
            // chrome re-renders INSTANTLY (previously nothing changed because every
            // string is inline Kotlin and no localized resources exist).
            // v1.1.4: HINDI is the app's default language (request: "By default put
            // the whole App in Hindi language only") — a stored choice still wins.
            val appLanguageCode by appLanguageDataStore.data
                .map { it[APP_LANGUAGE_KEY] ?: AppLanguage.HINDI.code }
                .collectAsStateWithLifecycle(initialValue = AppLanguage.HINDI.code)
            val appLanguage = remember(appLanguageCode) { AppLanguage.fromCode(appLanguageCode) }

            // ── v1.1.18 (Metrolist parity): the new Appearance prefs ────────────
            val paletteStyleName by themeDataStore.data
                .map { it[PALETTE_STYLE_KEY] ?: com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.EXPRESSIVE.key }
                .collectAsStateWithLifecycle(initialValue = com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.EXPRESSIVE.key)
            val paletteStyle = remember(paletteStyleName) {
                com.trixsearch.hasikit.ui.theme.ThemePaletteStyle.fromKey(paletteStyleName)
            }
            val refreshRateMode by themeDataStore.data
                .map { it[REFRESH_RATE_KEY] ?: "system" }
                .collectAsStateWithLifecycle(initialValue = "system")
            val densityScale by themeDataStore.data
                .map { it[DENSITY_SCALE_KEY]?.toFloatOrNull() ?: 1f }
                .collectAsStateWithLifecycle(initialValue = 1f)
            val landscapeScaling by themeDataStore.data
                .map { it[LANDSCAPE_SCALING_KEY] ?: false }
                .collectAsStateWithLifecycle(initialValue = false)
            val multilineTitles by themeDataStore.data
                .map { it[MULTILINE_TITLES_KEY] ?: false }
                .collectAsStateWithLifecycle(initialValue = false)
            val showHomeTab by themeDataStore.data
                .map { it[SHOW_HOME_TAB_KEY] ?: true }
                .collectAsStateWithLifecycle(initialValue = true)
            val showLibraryTab by themeDataStore.data
                .map { it[SHOW_LIBRARY_TAB_KEY] ?: true }
                .collectAsStateWithLifecycle(initialValue = true)
            val showSettingsTab by themeDataStore.data
                .map { it[SHOW_SETTINGS_TAB_KEY] ?: true }
                .collectAsStateWithLifecycle(initialValue = true)
            val defaultTab by themeDataStore.data
                .map { it[DEFAULT_TAB_KEY] ?: Screen.Home.route }
                .collectAsStateWithLifecycle(initialValue = Screen.Home.route)

            // v1.1.18: the preferred refresh rate — Metrolist's
            // applyRefreshRatePreference, applied live on every change.
            LaunchedEffect(refreshRateMode) {
                applyRefreshRatePreference(refreshRateMode)
            }

            // v1.1.18: display density (+ landscape scaling) — Metrolist's
            // appearanceDensity: the user scale shrinks the UI, landscape scaling
            // adds a further 0.9× in landscape so more content fits.
            val systemDensity = androidx.compose.ui.platform.LocalDensity.current
            val isLandscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val effectiveDensity = remember(densityScale, landscapeScaling, isLandscape, systemDensity.density) {
                val landscapeFactor = if (landscapeScaling && isLandscape) 0.9f else 1f
                androidx.compose.ui.unit.Density(
                    systemDensity.density * densityScale * landscapeFactor,
                    systemDensity.fontScale
                )
            }

            HasikitTheme(appTheme = appTheme, accent = accentTint, style = themeStyle, dynamicColor = dynamicColor, appFont = appFont, localFontFile = localFontFile, paletteStyle = paletteStyle) {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.trixsearch.hasikit.util.LocalAppLanguage provides appLanguage,
                    LocalMultilineTitles provides multilineTitles,
                    androidx.compose.ui.platform.LocalDensity provides effectiveDensity
                ) {
                val navController = rememberNavController()
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route
                val showBottomBar = currentRoute !in HIDE_BOTTOM_NAV_ROUTES

                // v1.1.18 (Metrolist parity — "default open tab"): the app opens
                // on the tab chosen in Appearance → Navigation (one-shot, after
                // the graph settles; Home stays the graph's start destination).
                var defaultTabApplied by remember { androidx.compose.runtime.mutableStateOf(false) }
                LaunchedEffect(defaultTab) {
                    if (!defaultTabApplied && defaultTab != Screen.Home.route) {
                        defaultTabApplied = true
                        navController.navigate(defaultTab) {
                            popUpTo(Screen.Home.route) { inclusive = true }
                        }
                    } else if (!defaultTabApplied) {
                        defaultTabApplied = true
                    }
                }

                // v1.1.9 — MODULE 3: startup crash prompt. The interceptor in
                // HasikitApp persisted has_pending_crash on the previous run; ask the
                // user once, at the root of the app, whether to send the error logs
                // to the developer (consent-first — nothing leaves the device without
                // this "yes"). The flag is cleared after send success or dismissal.
                com.trixsearch.hasikit.util.CrashPromptDialog(
                    telegramClientService = telegramClientService
                )

                // v1.1.18 Watch Party (issue #16): my roster name follows the
                // logged-in Telegram user; a hasikit://watchparty/<CODE> deep link
                // connects and opens the room's video in the player.
                LaunchedEffect(Unit) {
                    telegramAuthRepository.authState.collect { state ->
                        val user = (state as? com.trixsearch.hasikit.telegram.domain.model.AuthState.Authenticated)?.user
                        if (!user?.firstName.isNullOrBlank()) {
                            com.trixsearch.hasikit.party.WatchPartyController.myDisplayName = user!!.firstName
                        }
                    }
                }
                // v1.1.21: Sangam Drishya settings (auto-approve / volume sync /
                // blocked users) flow from DataStore into the runtime mirror the
                // party controller reads on its network threads.
                LaunchedEffect(Unit) {
                    com.trixsearch.hasikit.party.SangamSettings.observe(this@MainActivity)
                        .collect { (autoApprove, syncVolume, blocked) ->
                            com.trixsearch.hasikit.party.SangamRuntime.autoApprove = autoApprove
                            com.trixsearch.hasikit.party.SangamRuntime.syncHostVolume = syncVolume
                            com.trixsearch.hasikit.party.SangamRuntime.blockedUsers = blocked
                        }
                }
                LaunchedEffect(Unit) {
                    com.trixsearch.hasikit.party.WatchPartyController.pendingJoinCode.collect { code ->
                        if (code != null) {
                            com.trixsearch.hasikit.party.WatchPartyController.consumeDeepLinkCode()
                            com.trixsearch.hasikit.party.WatchPartyController.joinParty(
                                code,
                                com.trixsearch.hasikit.party.WatchPartyController.myDisplayName
                            ) { ok, videoId, _ ->
                                if (ok && videoId.isNotBlank()) {
                                    runOnUiThread {
                                        navController.navigate(Screen.Player.createRoute(videoId))
                                    }
                                }
                            }
                        }
                    }
                }

                // Navigate to external video player if launched via ACTION_VIEW /
                // ACTION_SEND from another app (v1.1.17: SEND = share sheet too).
                val externalUri by externalVideoUri
                LaunchedEffect(externalUri) {
                    if (externalUri != null) {
                        // v1.1.6: the uri rides INSIDE the route (URL-encoded), so the
                        // PlayerScreen owns playback — the old pre-started playback died
                        // on the first recomposition of this effect.
                        val videoId = "external_${externalUri.toString()}"
                        navController.navigate(Screen.Player.createRoute(videoId)) {
                            popUpTo(Screen.Home.route)
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    // v1.1.3 FIX: the outer Scaffold used to leave the default
                    // contentWindowInsets (systemBars) in innerPadding — while every
                    // screen's top bar ALSO applied the status-bar inset, so titles
                    // sat double-inset deep below the status bar ("the Hasikit title is
                    // too much down from the top"). The screens own the inset now; the
                    // outer scaffold contributes ONLY the bottom bar height.
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        if (showBottomBar) {
                            // v1.1.3 glass morphism bottom bar (MovieDex reference):
                            // rounded top corners (24dp), translucent frosted surface,
                            // no pill indicator — the selected icon sits in a tinted circle.
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                            ) {
                            androidx.compose.material3.Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(
                                    topStart = 24.dp, topEnd = 24.dp
                                ),
                                shadowElevation = 12.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                            NavigationBar(
                                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                                tonalElevation = 0.dp,
                                windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
                            ) {
                                // v1.1.2: translated bottom navigation labels
                                // v1.1.18 (Metrolist parity — navigation settings):
                                // tabs are data-driven — each can be hidden from
                                // Appearance → Navigation (all three hidden keeps
                                // Home as an easter-egg fallback, like Metrolist).
                                val items = buildList {
                                    if (showHomeTab) add(Triple(Screen.Home, com.trixsearch.hasikit.util.t("nav_home"), Icons.Default.Home))
                                    if (showLibraryTab) add(Triple(Screen.Library, com.trixsearch.hasikit.util.t("nav_library"), Icons.Default.VideoLibrary))
                                    if (showSettingsTab) add(Triple(Screen.Settings, com.trixsearch.hasikit.util.t("nav_settings"), Icons.Default.Settings))
                                    if (isEmpty()) add(Triple(Screen.Home, com.trixsearch.hasikit.util.t("nav_home"), Icons.Default.Home))
                                }
                                items.forEach { (screen, label, icon) ->
                                    val selected = navBackStackEntry?.destination?.hierarchy
                                        ?.any { it.route == screen.route } == true
                                    // PDF: tap feedback — icon pops with a spring on selection
                                    val iconScale by animateFloatAsState(
                                        targetValue = if (selected) 1.15f else 1f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        ),
                                        label = "navIconScale"
                                    )
                                    NavigationBarItem(
                                        icon = {
                                            // MovieDex: selected icon sits in a tinted circle
                                            androidx.compose.foundation.layout.Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .scale(iconScale)
                                                    .background(
                                                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                                        else androidx.compose.ui.graphics.Color.Transparent,
                                                        androidx.compose.foundation.shape.CircleShape
                                                    ),
                                                contentAlignment = androidx.compose.ui.Alignment.Center
                                            ) {
                                                Icon(
                                                    icon,
                                                    contentDescription = label,
                                                    tint = if (selected) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        },
                                        label = {
                                            Text(
                                                label,
                                                color = if (selected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        selected = selected,
                                        onClick = {
                                            com.trixsearch.hasikit.util.Haptics.tap()
                                            navController.navigate(screen.route) {
                                                popUpTo(Screen.Home.route) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    )
                                }
                            }
                            }
                            }
                    }
                    } // end bottomBar
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        NavGraph(navController = navController, player = player)
                    }
                }
                } // end CompositionLocalProvider
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && player.isPlaying.value) {
            Log.d(TAG, "onUserLeaveHint — entering PiP")
            // PiP — use actual video dimensions so surface fills the PiP window with no empty regions
            val vw = player.getVideoWidth()
            val vh = player.getVideoHeight()
            val rational = if (vw > 0 && vh > 0) {
                val ratio = vw.toFloat() / vh
                val clamped = ratio.coerceIn(1f / 2.39f, 2.39f)
                if (clamped >= 1f) Rational((clamped * 100).toInt(), 100)
                else Rational(100, (100 / clamped).toInt().coerceAtLeast(1))
            } else Rational(16, 9)
            enterPictureInPictureMode(
                PictureInPictureParams.Builder()
                    .setAspectRatio(rational)
                    .build()
            )
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPiPMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPiPMode, newConfig)
        Log.d(TAG, "PiP mode changed: isInPiP=$isInPiPMode")
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(permission)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy")
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        // Read saved language synchronously before Hilt injection
        // v1.1.4: HINDI is the default (no stored choice yet) — request: "By default
        // put the whole App in Hindi language only".
        val code = newBase.getSharedPreferences("hasikit_lang_prefs", Context.MODE_PRIVATE)
            .getString("app_language_code", AppLanguage.HINDI.code) ?: AppLanguage.HINDI.code
        val language = AppLanguage.fromCode(code)
        val locale = if (language == AppLanguage.SYSTEM) null
        else java.util.Locale(language.code)
        if (locale != null) {
            java.util.Locale.setDefault(locale)
            val config = android.content.res.Configuration(newBase.resources.configuration)
            config.setLocale(locale)
            super.attachBaseContext(newBase.createConfigurationContext(config))
        } else {
            super.attachBaseContext(newBase)
        }
    }
}

@Preview(showBackground = true, showSystemUi = true, name = "Main Screen - Dark")
@Composable
private fun MainScreenPreview() {
    com.trixsearch.hasikit.ui.theme.HasikitTheme(appTheme = com.trixsearch.hasikit.ui.theme.AppTheme.DARK) {
        var selectedIndex by remember { mutableIntStateOf(0) }
        val items = listOf(
            Triple("Home", Icons.Default.Home, Screen.Home.route),
            Triple("Library", Icons.Default.VideoLibrary, Screen.Library.route),
            Triple("Settings", Icons.Default.Settings, Screen.Settings.route)
        )
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                NavigationBar {
                    items.forEachIndexed { index, (label, icon, _) ->
                        NavigationBarItem(
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) },
                            selected = selectedIndex == index,
                            onClick = { selectedIndex = index }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                Text(
                    text = items[selectedIndex].first,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}
