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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.scale
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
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
import com.trixsearch.hasikit.ui.theme.AppTheme
import com.trixsearch.hasikit.ui.theme.HasikitTheme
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

// Fix NavController crash: popBackStack with stale destination ID
// Use Screen.Home.route as the explicit popUpTo target instead of findStartDestination().id
// which resolves to a resource ID that may not exist in the back stack after navigation
private val HIDE_BOTTOM_NAV_ROUTES = setOf(
    Screen.Auth.route,
    Screen.Splash.route,
    Screen.Player.route
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var player: HasikitPlayer
    @Inject lateinit var telegramAuthRepository: TelegramAuthRepository

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> Log.d(TAG, "POST_NOTIFICATIONS granted=$granted") }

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
        val externalVideoUri = if (intent?.action == Intent.ACTION_VIEW) intent.data else null

        setContent {
            val themeString by themeDataStore.data
                .map { it[THEME_KEY] ?: AppTheme.DARK.name }
                .collectAsStateWithLifecycle(initialValue = AppTheme.DARK.name)

            val appTheme = remember(themeString) {
                runCatching { AppTheme.valueOf(themeString) }.getOrDefault(AppTheme.DARK)
            }

            // v1.1.2: live in-app language — collected from the same DataStore the
            // Language screen writes, provided via CompositionLocal so translated
            // chrome re-renders INSTANTLY (previously nothing changed because every
            // string is inline Kotlin and no localized resources exist).
            val appLanguageCode by appLanguageDataStore.data
                .map { it[APP_LANGUAGE_KEY] ?: "system" }
                .collectAsStateWithLifecycle(initialValue = "system")
            val appLanguage = remember(appLanguageCode) { AppLanguage.fromCode(appLanguageCode) }

            HasikitTheme(appTheme = appTheme) {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.trixsearch.hasikit.util.LocalAppLanguage provides appLanguage
                ) {
                val navController = rememberNavController()
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route
                val showBottomBar = currentRoute !in HIDE_BOTTOM_NAV_ROUTES

                // Navigate to external video player if launched via ACTION_VIEW
                LaunchedEffect(externalVideoUri) {
                    if (externalVideoUri != null) {
                        val videoId = "external_${System.currentTimeMillis()}"
                        // Store the URI in player directly and navigate
                        player.initialize()
                        player.playVideo(url = externalVideoUri.toString(), videoId = videoId, title = externalVideoUri.lastPathSegment ?: "Video")
                        navController.navigate(Screen.Player.createRoute(videoId)) {
                            popUpTo(Screen.Home.route)
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        if (showBottomBar) {
                            // v1.1.2 Pixel UI: translucent bottom bar over the feed
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                tonalElevation = 6.dp
                            ) {
                                // v1.1.2: translated bottom navigation labels
                                val items = listOf(
                                    Triple(Screen.Home, com.trixsearch.hasikit.util.t("nav_home"), Icons.Default.Home),
                                    Triple(Screen.Library, com.trixsearch.hasikit.util.t("nav_library"), Icons.Default.VideoLibrary),
                                    Triple(Screen.Settings, com.trixsearch.hasikit.util.t("nav_settings"), Icons.Default.Settings)
                                )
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
                                            Icon(
                                                icon,
                                                contentDescription = label,
                                                modifier = Modifier.scale(iconScale)
                                            )
                                        },
                                        label = { Text(label) },
                                        selected = selected,
                                        onClick = {
                                            navController.navigate(screen.route) {
                                                // Use Home route string directly — findStartDestination().id
                                                // returns a resource ID (0x78d52eb5) that is not always
                                                // present in the back stack, causing the NavController crash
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
        val code = newBase.getSharedPreferences("hasikit_lang_prefs", Context.MODE_PRIVATE)
            .getString("app_language_code", "system") ?: "system"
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
