package com.trixsearch.hasikit.ui.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import android.util.Log
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.trixsearch.hasikit.ui.components.CurvyLoader
import com.trixsearch.hasikit.player.HasikitPlayer
import com.trixsearch.hasikit.telegram.domain.model.AuthState
import com.trixsearch.hasikit.ui.screens.auth.AuthScreen
import com.trixsearch.hasikit.ui.screens.auth.AuthViewModel
import com.trixsearch.hasikit.ui.screens.home.HomeScreen
import com.trixsearch.hasikit.ui.screens.home.HomeViewModel
import com.trixsearch.hasikit.ui.screens.library.LibraryScreen
import com.trixsearch.hasikit.ui.screens.player.PlayerScreen
import com.trixsearch.hasikit.ui.screens.search.SearchScreen
import com.trixsearch.hasikit.ui.screens.request.RequestContentScreen
import com.trixsearch.hasikit.ui.screens.chat.MaintainerChatScreen
import com.trixsearch.hasikit.ui.screens.settings.AdvancedSettingsScreen
import com.trixsearch.hasikit.ui.screens.settings.LanguageScreen
import com.trixsearch.hasikit.ui.screens.settings.SettingsScreen
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import kotlinx.coroutines.flow.map
import com.trixsearch.hasikit.ui.screens.settings.StorageManagementScreen
import com.trixsearch.hasikit.ui.screens.settings.SubtitleAppearanceScreen

@Composable
fun NavGraph(
    navController: NavHostController,
    player: HasikitPlayer
) {
    val authViewModel: AuthViewModel = hiltViewModel()
    val authState by authViewModel.authState.collectAsState()

    // Single HomeViewModel instance scoped to the NavGraph so HomeScreen and SearchScreen share it
    val homeViewModel: HomeViewModel = hiltViewModel()

    // v1.1.7 (issue #15 pt.4): SearchViewModel ALSO lives at the NavGraph scope —
    // the same scoping as HomeViewModel above — so search results SURVIVE back
    // navigation from the player and tab switches ("the search results are not
    // gone … save those results"). It was per-destination before, which reset it.
    val searchViewModel: com.trixsearch.hasikit.ui.screens.search.SearchViewModel = hiltViewModel()

    // PDF fix (login flash): start on a dedicated splash destination. While the
    // session restore is in progress (AuthState.Loading) the user sees branded
    // splash — never the phone form — then lands directly on Home.
    NavHost(
        navController = navController,
        startDestination = Screen.Splash.route,
        enterTransition = { fadeIn(tween(220)) },
        exitTransition = { fadeOut(tween(180)) }
    ) {
        composable(Screen.Splash.route) {
            SplashGate(
                authState = authState,
                onAuthenticated = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                },
                onNeedsAuth = {
                    navController.navigate(Screen.Auth.route) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Auth.route) {
            // Login flash fix: only navigate to Home when Authenticated.
            // AuthScreen shows a spinner for AuthState.Loading so the login form
            // never flashes during session restoration.
            LaunchedEffect(authState) {
                if (authState is AuthState.Authenticated) {
                    Log.d("NavGraph", "[AUTH] Authenticated — navigating to Home")
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Auth.route) { inclusive = true }
                    }
                }
            }
            // AuthScreen handles Loading (spinner), CodeSent (OTP), and Unauthenticated (phone form).
            // It never shows the phone form while Loading, so no login flash occurs.
            AuthScreen(
                onAuthenticated = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Auth.route) { inclusive = true }
                    }
                },
                viewModel = authViewModel
            )
        }

        composable(Screen.Home.route) {
            // Reuse the NavGraph-scoped HomeViewModel — prevents double instantiation and double fetches
            HomeScreen(navController, homeViewModel)
        }
        composable(Screen.Search.route) {
            // Pass local video cache from the shared HomeViewModel so Stage 1 search works immediately
            val videos by homeViewModel.videos.collectAsState()
            LaunchedEffect(videos) { searchViewModel.setLocalVideos(videos) }
            SearchScreen(navController, searchViewModel, homeViewModel)
        }
        composable(Screen.Library.route) {
            LibraryScreen(navController)
        }
        composable(Screen.Settings.route) {
            SettingsScreen(navController)
        }
        composable(Screen.RequestContent.route) {
            RequestContentScreen(navController)
        }
        // v1.1.3: full in-app chat screen with @hasikit_m_bot (was a t.me link)
        composable(Screen.MaintainerChat.route) {
            MaintainerChatScreen(navController)
        }
        composable(Screen.Language.route) {
            LanguageScreen(navController)
        }
        // Advanced Settings sub-screen wired into nav graph
        composable(Screen.AdvancedSettings.route) {
            AdvancedSettingsScreen(navController)
        }
        // Storage Management sub-screen under Advanced Settings
        composable(Screen.StorageManagement.route) {
            StorageManagementScreen(navController)
        }
        // v1.1.6: subtitle appearance sub-screen (issue #12)
        composable(Screen.SubtitleAppearance.route) {
            SubtitleAppearanceScreen(navController)
        }
        // v1.1.8 (issue #17 — Metrolist structure): per-category settings sub-screens.
        // The main Settings screen is a clean list of rows; each category opens here.
        composable(Screen.AccountSettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.AccountSettingsScreen(navController)
        }
        composable(Screen.SourcesSettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.SourcesSettingsScreen(navController)
        }
        composable(Screen.PlayerSettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.PlayerSettingsScreen(navController)
        }
        composable(Screen.HapticsSettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.HapticsSettingsScreen(navController)
        }
        composable(Screen.DownloadsSettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.DownloadsSettingsScreen(navController)
        }
        composable(Screen.AppearanceSettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.AppearanceSettingsScreen(navController)
        }
        composable(Screen.AboutSettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.AboutSettingsScreen(navController)
        }
        // v1.1.8 (issue #17): the dedicated Updates screen — check-now, the
        // ALL-VERSIONS scrollable changelog and Share this APK (Metrolist).
        composable(Screen.UpdatesSettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.UpdatesSettingsScreen(navController)
        }
        composable(
            route = Screen.Player.route,
            arguments = listOf(navArgument("videoId") { type = NavType.StringType })
        ) { backStackEntry ->
            val rawId = backStackEntry.arguments?.getString("videoId") ?: ""
            val videoId = Screen.Player.decodeId(rawId)
            // v1.1.7 (issue #15 pt.7 + pt.9): context + external-player hand-off wiring
            val context = androidx.compose.ui.platform.LocalContext.current
            val openFeedback: () -> Unit = {
                navController.navigate(Screen.MaintainerChat.route)
            }

            if (videoId.startsWith("external_")) {
                // v1.1.6 (issue #12): "Allow app Player to play outside videos too, like a
                // video from a gallery can be played". The external path now carries the
                // FULL uri (content:// or file://) URL-encoded inside the videoId, so the
                // PlayerScreen gets a real play URL instead of relying on the MainActivity
                // pre-started playback (which died on any recomposition).
                val externalUri = videoId.removePrefix("external_")
                PlayerScreen(
                    videoId = "external_${System.currentTimeMillis()}",
                    title = externalUri.substringAfterLast('/').substringBeforeLast('.')
                        .ifBlank { "Video" },
                    player = player,
                    videoUrl = externalUri,
                    localPath = null,
                    telegramFileId = "",
                    fileName = "",
                    onOpenFeedback = openFeedback,
                    onOpenInExternal = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(externalUri)
                                ).apply { setDataAndType(android.net.Uri.parse(externalUri), "video/*") }
                            )
                        }
                    },
                    onBack = { navController.popBackStack() }
                )
                return@composable
            }

            // Read videos from the shared HomeViewModel — v1.1.7 (issue #15 pt.3):
            // the sessionCatalog (feed + cached search results) is what the player
            // resolves against, so Telegram-search-only videos now carry a REAL
            // telegramFileId instead of the old "Loading…" fallback that parsed the
            // MESSAGE id as a FILE id and never played.
            val videos by homeViewModel.sessionCatalog.collectAsState()
            val video = videos.find { it.id == videoId }

            // v1.1.8 (issue #17): "Use External Player" gate — when the setting is
            // ON, every video opens in the player app the user picked (or the
            // chooser when "Ask every time"); the internal player stays available
            // by switching the setting back off.
            val useExternalPlayer by context.settingsDataStore.data
                .map { com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.useExternal(it) }
                .collectAsState(initial = false)
            val externalPlayerPackage by context.settingsDataStore.data
                .map { com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.chosenPackage(it) }
                .collectAsState(initial = com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.ASK_EVERY_TIME)

            if (video != null && useExternalPlayer) {
                androidx.compose.runtime.LaunchedEffect(video.id) {
                    com.trixsearch.hasikit.ui.screens.home.openInExternalPlayer(
                        context = context,
                        video = video,
                        packageName = externalPlayerPackage.ifBlank { null }
                    )
                    navController.popBackStack()
                }
                return@composable
            }

            if (video != null) {
                // P1 Queue / Up Next — the rest of the current feed becomes the play queue;
                // auto-advance at 95% watched (maybeAdvanceQueue) drives onPlayVideo.
                val queue = videos.dropWhile { it.id != videoId }.drop(1).filter { it.telegramFileId.isNotBlank() }
                PlayerScreen(
                    videoId = videoId,
                    title = video.title,
                    player = player,
                    videoUrl = video.videoUrl,
                    localPath = video.localPath,
                    telegramFileId = video.telegramFileId,
                    fileName = video.fileName,
                    // v1.1.2: feed the History-tab row its display metadata
                    thumbnail = video.thumbnail,
                    sourceLabel = video.sourceLabel,
                    queue = queue,
                    onPlayVideo = { next ->
                        navController.navigate(Screen.Player.createRoute(next.id)) {
                            popUpTo(Screen.Player.route) { inclusive = true }
                        }
                    },
                    // v1.1.7 (issue #15 pt.9): feedback report → maintainer chat
                    onOpenFeedback = openFeedback,
                    // v1.1.7 (issue #15 pt.7): "Open in" — external player app
                    onOpenInExternal = {
                        com.trixsearch.hasikit.ui.screens.home.openInExternalPlayer(context, video)
                    },
                    onBack = { navController.popBackStack() }
                )
            } else {
                val parts = videoId.split("_")
                val telegramFileId = if (parts.size == 2) parts[1] else ""
                PlayerScreen(
                    videoId = videoId,
                    title = "Loading…",
                    player = player,
                    videoUrl = "",
                    localPath = null,
                    telegramFileId = telegramFileId,
                    onOpenFeedback = openFeedback,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}


// Splash gate — shows the Hasikit brand + spinner while the Telegram session is
// being restored. Never renders the login form during Loading, so the "login
// screen for a second" flash is gone (PDF request).
@Composable
private fun SplashGate(
    authState: AuthState,
    onAuthenticated: () -> Unit,
    onNeedsAuth: () -> Unit
) {
    LaunchedEffect(authState) {
        when (authState) {
            is AuthState.Authenticated -> onAuthenticated()
            is AuthState.Unauthenticated,
            is AuthState.CodeSent,
            is AuthState.Error -> onNeedsAuth()
            is AuthState.Loading -> Unit // stay on splash
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.PlayCircle,
                contentDescription = "Hasikit",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(72.dp)
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "Hasikit",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(18.dp))
            CurvyLoader(strokeWidth = 2.dp)
        }
    }
}
