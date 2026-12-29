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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.flow.firstOrNull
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
        composable(
            Screen.RequestContent.route,
            arguments = listOf(navArgument("q") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            })
        ) { entry ->
            // v1.1.19: the ?q= prefill — a "no results → Request Content" hop
            // carries the search query into the content-name field.
            val prefill = entry.arguments?.getString("q")?.let {
                java.net.URLDecoder.decode(it, "UTF-8")
            }.orEmpty()
            RequestContentScreen(navController, prefillQuery = prefill)
        }
        // v1.1.3: full in-app chat screen with @hasikit_m_bot (was a t.me link)
        composable(Screen.MaintainerChat.route) {
            MaintainerChatScreen(navController)
        }
        composable(Screen.Language.route) {
            LanguageScreen(navController)
        }
        // Advanced Settings sub-screen wired into nav graph
        composable(com.trixsearch.hasikit.ui.navigation.Screen.Logs.route) {
            com.trixsearch.hasikit.ui.screens.settings.LogsScreen(navController)
        }
        composable(Screen.AdvancedSettings.route) {
            AdvancedSettingsScreen(navController)
        }
        // Storage Management sub-screen under Advanced Settings
        composable(Screen.StorageManagement.route, arguments = listOf(
            navArgument("highlight") { type = NavType.BoolType; defaultValue = false }
        )) { backStackEntry ->
            // v1.1.9: ?highlight=true (the Downloads "Show in Gallery" hyperlink) —
            // scroll straight to the gallery toggle and highlight it for 2 seconds.
            val highlightGallery = backStackEntry.arguments?.getBoolean("highlight") ?: false
            StorageManagementScreen(navController, highlightGallery = highlightGallery)
        }
        // v1.1.6: subtitle appearance sub-screen (issue #12)
        composable(Screen.SubtitleAppearance.route) {
            SubtitleAppearanceScreen(navController)
        }
        // v1.1.20: Sangam Drishya (Watch Together) settings.
        composable(Screen.WatchPartySettings.route) {
            com.trixsearch.hasikit.ui.screens.settings.WatchPartySettingsScreen(navController)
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
        // v1.1.16: the समूह folder screen — OVER the search/home screen (back
        // returns to it). The folder is re-derived from the same shared
        // ViewModels (deterministic keys), so the route carries only key+src.
        composable(
            route = Screen.SamuhFolder.route,
            arguments = listOf(
                androidx.navigation.navArgument("key") { type = NavType.StringType },
                androidx.navigation.navArgument("src") {
                    type = NavType.StringType; defaultValue = "home"
                }
            )
        ) { backStackEntry ->
            val rawKey = backStackEntry.arguments?.getString("key") ?: ""
            val src = backStackEntry.arguments?.getString("src") ?: "home"
            com.trixsearch.hasikit.ui.screens.samuh.SamuhFolderScreen(
                navController = navController,
                folderKey = Screen.SamuhFolder.decodeKey(rawKey),
                source = src,
                homeViewModel = homeViewModel,
                searchViewModel = searchViewModel
            )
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
                // v1.1.13 CRITICAL FIX (the "local videos never play" bug): the videoId
                // handed to PlayerScreen used System.currentTimeMillis() — a NEW value on
                // EVERY recomposition of this route — and PlayerScreen keys playback on
                // videoId, so playback restarted in a rapid loop (the user log showed 10+
                // [PLAY] entries within 200 ms), dying with Source error 2000. The id is
                // computed ONCE per backstack entry now and stays stable for the whole
                // player session.
                val externalUri = videoId.removePrefix("external_")
                val stableId = androidx.compose.runtime.remember(backStackEntry) {
                    "external_${System.currentTimeMillis()}"
                }
                // v1.1.15: content URIs end in "/document/msf:123" — query the real
                // display name ("Attack on titans S01E01.mkv") for the player title
                // instead of the raw document id.
                val externalTitle = androidx.compose.runtime.remember(externalUri) {
                    val uri = android.net.Uri.parse(externalUri)
                    val name = com.trixsearch.hasikit.util.LocalMedia.displayName(context, uri)
                    name?.substringBeforeLast('.')?.ifBlank { null }
                        ?: externalUri.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Video" }
                }
                PlayerScreen(
                    videoId = stableId,
                    title = externalTitle,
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
            // v1.1.11 PLAYER FIX (the "stuck at Loading… while the file IS downloaded"
            // bug from the user's screen recording): the catalog-only lookup starved
            // every play launched from LIBRARY / History / Saved — those videoIds are
            // not in the feed, the old fallback branch passed localPath=null and a
            // BOGUS telegramFileId (the MESSAGE id parsed as a FILE id), so a fully
            // downloaded 88 MB episode re-STREAMED from Telegram and never loaded.
            // The video row in Room has the REAL localPath — a DB fallback resolves
            // it asynchronously, and downloaded videos play the local file instantly.
            // v1.1.13 CRITICAL FIX (the "video is either deleted from the telegram or not
            // exist" toast on every Library/History tap): the DB fallback lookup is
            // ASYNCHRONOUS, but the old code rendered the unavailable-branch on the very
            // FIRST frame (video == null while the lookup was still in flight), toasted
            // "video no longer available" and popped back — before the row ever arrived.
            // A tiny loading state renders until the lookup settles; only THEN, if the
            // video truly can't be resolved, does the honest unavailable toast fire.
            var resolvedVideo by androidx.compose.runtime.remember(videoId) {
                androidx.compose.runtime.mutableStateOf(videos.find { it.id == videoId })
            }
            var lookupDone by androidx.compose.runtime.remember(videoId) { androidx.compose.runtime.mutableStateOf(resolvedVideo != null) }
            androidx.compose.runtime.LaunchedEffect(videoId) {
                if (resolvedVideo == null) {
                    resolvedVideo = homeViewModel.videoById(videoId)
                    lookupDone = true
                }
            }
            val video = resolvedVideo
            if (video == null && !lookupDone) {
                // Still resolving from Room — show the loader, do NOT toast/pop yet.
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(42.dp))
                }
                return@composable
            }

            // v1.1.8 (issue #17): "Use External Player" gate — when the setting is
            // ON, every video opens in the player app the user picked (or the
            // chooser when "Ask every time"); the internal player stays available
            // by switching the setting back off.
            // v1.1.9 FIX ("even after enabling it, the file still opens in Hasikit's
            // own player"): the old gate required the video to be in the session
            // catalog — videos opened from the LIBRARY (or search results outside
            // the catalog) fell through to the internal player. The gate now ALSO
            // resolves the video from the Room DB, and when the video is not yet
            // downloaded it downloads it FIRST and opens the external player on
            // completion (VLC etc. cannot stream from TDLib).
            val useExternalPlayer by context.settingsDataStore.data
                .map { com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.useExternal(it) }
                .collectAsState(initial = false)
            val externalPlayerPackage by context.settingsDataStore.data
                .map { com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.chosenPackage(it) }
                .collectAsState(initial = com.trixsearch.hasikit.ui.screens.settings.ExternalPlayerStore.ASK_EVERY_TIME)

            if (useExternalPlayer) {
                ExternalPlayerGate(
                    videoId = videoId,
                    catalogVideo = video,
                    homeViewModel = homeViewModel,
                    packageName = externalPlayerPackage.ifBlank { null },
                    onDone = { navController.popBackStack() }
                )
                return@composable
            }

            if (video != null) {
                // P1 Queue / Up Next — the rest of the current feed becomes the play queue;
                // auto-advance at 95% watched (maybeAdvanceQueue) drives onPlayVideo.
                // v1.1.20: a SERIES/FRANCHISE folder wins first — the rest of the
                // same folder (season → episode order) is the queue, so the next
                // episode auto-plays like VLC continuing a directory.
                val queue = com.trixsearch.hasikit.ui.screens.samuh.folderQueueFor(videoId, videos)
                    ?: videos.dropWhile { it.id != videoId }.drop(1).filter { it.telegramFileId.isNotBlank() }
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
                    // v1.1.17 SRT: the companion subtitle saved beside the video file
                    companionSubtitlePath = video.subtitlePath,
                    queue = queue,
                    onPlayVideo = { next ->
                        navController.navigate(Screen.Player.createRoute(next.id)) {
                            popUpTo(Screen.Player.route) { inclusive = true }
                        }
                    },
                    // v1.1.7 (issue #15 pt.9): feedback report → maintainer chat
                    onOpenFeedback = openFeedback,
                    // v1.1.7 (issue #15 pt.7): "Open in" — external player app.
                    // v1.1.9: through the remember-my-choice Open-with flow.
                    onOpenInExternal = {
                        com.trixsearch.hasikit.ui.screens.home.openInExternalPlayer(
                            context, video,
                            externalPlayerPackage.ifBlank { null }
                        )
                    },
                    // v1.1.18 Watch Party: the host switched the video — open it.
                    onOpenVideoId = { targetId ->
                        navController.navigate(Screen.Player.createRoute(targetId)) {
                            popUpTo(Screen.Player.route) { inclusive = true }
                        }
                    },
                    onBack = { navController.popBackStack() }
                )
            } else {
                // v1.1.11: unresolvable videoId (not in the catalog AND not in Room —
                // e.g. a stale deep link). The OLD branch parsed the MESSAGE id out of
                // the videoId and handed it to the player as a TDLib FILE id — a
                // guaranteed GetFile error, and the exact origin of the player's
                // "Loading… forever" screen. With nothing real to play, say so and
                // leave instead of faking a file id.
                androidx.compose.runtime.LaunchedEffect(videoId) {
                    android.widget.Toast.makeText(
                        context,
                        com.trixsearch.hasikit.util.tStatic(
                            com.trixsearch.hasikit.util.AppLanguage.HINDI,
                            "video_unavailable"
                        ),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    navController.popBackStack()
                }
            }
        }
    }
}


// Splash gate — shows the Hasikit brand + spinner while the Telegram session is
// being restored. Never renders the login form during Loading, so the "login
// screen for a second" flash is gone (PDF request).

/**
 * v1.1.9 — the "Use External Player" gate, fixed.
 *
 * Old behaviour: only videos found in the session catalog were handed out, and a
 * not-downloaded video just showed a toast and popped back — so the setting looked
 * ignored ("the file still opens in its own player").
 *
 * New behaviour:
 *  1. resolve the video from the catalog OR the Room DB (library/search entries too)
 *  2. downloaded + file present → ACTION_VIEW into the remembered app / chooser, done
 *  3. not downloaded → START THE DOWNLOAD and hand off the moment it completes
 *     (external players cannot stream from TDLib — a local file is their only door);
 *     a small status screen shows the progress while that happens
 *  4. unresolvable video → [onDone] without a hand-off (the internal player would
 *     also fail to resolve it)
 */
@Composable
private fun ExternalPlayerGate(
    videoId: String,
    catalogVideo: com.trixsearch.hasikit.domain.model.Video?,
    homeViewModel: com.trixsearch.hasikit.ui.screens.home.HomeViewModel,
    packageName: String?,
    onDone: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var preparing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(videoId) {
        val video = catalogVideo ?: homeViewModel.videoById(videoId)
        if (video == null) {
            Log.w("NavGraph", "external gate — cannot resolve videoId=$videoId; falling back")
            onDone()
            return@LaunchedEffect
        }
        val fileReady = video.isDownloaded && !video.localPath.isNullOrBlank() &&
            java.io.File(video.localPath).exists()
        if (fileReady) {
            com.trixsearch.hasikit.ui.screens.home.openInExternalPlayer(
                context, video, packageName
            )
            onDone()
        } else if (video.telegramFileId.isNotBlank()) {
            // Not downloaded — external players need a LOCAL file, so pull it first and
            // hand off the moment the queue finishes it.
            preparing = true
            android.widget.Toast.makeText(
                context,
                com.trixsearch.hasikit.util.tStatic(
                    com.trixsearch.hasikit.util.AppLanguage.HINDI,
                    "download_then_open_external"
                ),
                android.widget.Toast.LENGTH_LONG
            ).show()
            com.trixsearch.hasikit.util.ContinuousLogger.log(
                "NavGraph",
                "external gate — videoId=$videoId not downloaded; starting download, opens externally on completion"
            )
            homeViewModel.startDownload(video)
            // Wait for the download to reach a terminal state (COMPLETED / FAILED).
            homeViewModel.downloadTaskFlow(video.id).firstOrNull { task ->
                task != null && (
                    task.state == com.trixsearch.hasikit.domain.model.DownloadState.COMPLETED ||
                    task.state == com.trixsearch.hasikit.domain.model.DownloadState.FAILED
                )
            }
            val fresh = homeViewModel.videoById(video.id)
            if (fresh?.isDownloaded == true && !fresh.localPath.isNullOrBlank()) {
                com.trixsearch.hasikit.ui.screens.home.openInExternalPlayer(context, fresh, packageName)
            } else {
                android.widget.Toast.makeText(
                    context,
                    com.trixsearch.hasikit.util.tStatic(
                        com.trixsearch.hasikit.util.AppLanguage.HINDI,
                        "external_open_failed"
                    ),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
            onDone()
        } else {
            // No file id at all — hand the Telegram link out instead.
            com.trixsearch.hasikit.ui.screens.home.openInExternalPlayer(context, video, packageName)
            onDone()
        }
    }

    if (preparing) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                com.trixsearch.hasikit.ui.components.CurvyLoader(
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    com.trixsearch.hasikit.util.t("download_then_open_external"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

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
