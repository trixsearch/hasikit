package com.trixsearch.hasikit.ui.screens.home

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.trixsearch.hasikit.util.t
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.trixsearch.hasikit.ui.components.PixelSearchBar
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.navigation.NavController
import coil.compose.SubcomposeAsyncImage
import com.trixsearch.hasikit.ui.components.CurvyLoader
import com.trixsearch.hasikit.ui.components.LinearWavyProgressIndicator
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.domain.model.DownloadState
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.domain.model.WatchProgress
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository
import com.trixsearch.hasikit.update.UpdateDialog
import com.trixsearch.hasikit.ui.components.FastScrollerBox
import com.trixsearch.hasikit.ui.components.SamuhFolderRow
import com.trixsearch.hasikit.util.SamuhStore
import com.trixsearch.hasikit.util.MediaGrouping
import com.trixsearch.hasikit.util.NaveenStore
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.ui.screens.samuh.groupVideos
import com.trixsearch.hasikit.ui.screens.samuh.SamuhFolderMenu
import com.trixsearch.hasikit.ui.components.FeedSkeletonLoader
import com.trixsearch.hasikit.ui.components.ShimmerBox
import com.trixsearch.hasikit.ui.navigation.Screen
import com.trixsearch.hasikit.ui.theme.HasikitTheme

@Composable
private fun LazyListState.OnNearBottom(threshold: Int, onNearBottom: () -> Unit) {
    // v1.1.17 FIX ("when I scroll to the last of the list it is not fetching more
    // items"): the old `LaunchedEffect(shouldLoad.value)` only fired when the
    // boolean CHANGED — if one loadMore added ≤ threshold items the condition
    // stayed true, the key never flipped, and no further page ever loaded until
    // the user scrolled far enough up to flip it false and back.
    // snapshotFlow over (lastVisibleIndex, totalItemsCount) re-emits on EVERY
    // scroll frame AND whenever a finished loadMore changes the item count, so
    // the check re-runs exactly when it matters.
    LaunchedEffect(Unit) {
        snapshotFlow {
            (layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to layoutInfo.totalItemsCount
        }.collect { (lastVisible, total) ->
            if (lastVisible >= 0 && total > 0 && lastVisible >= total - threshold) {
                onNearBottom()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
/** v1.1.16: the title every card shows — file name when the title text is blank. */
private fun Video.displayTitle(): String = title.ifBlank { fileName }

@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val videos by viewModel.videos.collectAsState()
    val continueWatching by viewModel.continueWatching.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    // v1.1.17: manual (pull-to-refresh) reload — drives the Chromium-style spinner
    val manualRefreshing by viewModel.isRefreshing.collectAsState()
    val error by viewModel.error.collectAsState()
    val noAccessMessage by viewModel.noAccessMessage.collectAsState()
    val availableSources by viewModel.availableSources.collectAsState()
    val selectedSourceFilter by viewModel.selectedSourceFilter.collectAsState()
    // Smart Search V4: collect parsed intent to show chips (year, language, quality)
    val searchIntent by viewModel.searchIntent.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val isSearching by viewModel.isSearching.collectAsState()
    // v1.1.9: the search query LIVES IN THE VIEWMODEL now (it used to be a
    // composable-local `remember` that died on every tab switch — the "search
    // results are gone when I go to Library/Settings" bug). Because the NavGraph-
    // scoped ViewModel outlives every tab switch, the query text AND results are
    // exactly where the user left them when they come back to Home.
    val searchQuery by viewModel.searchQuery.collectAsState()
    // v1.1.2: list ↔ gallery view toggle for the All Videos section (persisted)
    var galleryView by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // Collect the unified रक्षणम् (Save For Later) set for long-press menu state
    // (v1.1.6: favorites ∪ watch_later — one toggle for both legacy tables)
    val savedIds by viewModel.savedIds.collectAsState()
    val favoriteIds = savedIds
    val watchLaterIds = savedIds

    // ── PDF-requested features ─────────────────────────────────────────────
    val availableUpdate by viewModel.availableUpdate.collectAsState()
    val mainChannelGate by viewModel.mainChannelGate.collectAsState()
    // v1.1.4: in-app TDLib join state for the gate popup
    val joinState by viewModel.joinState.collectAsState()
    val forwardTargets by viewModel.forwardTargets.collectAsState()
    val forwardResult by viewModel.forwardResult.collectAsState()
    var showForwardPickerFor by remember { mutableStateOf<Video?>(null) }
    var updateDismissed by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    // ── v1.1.2: channel info-above-file ("View Info") ──────────────────────
    val videoInfo by viewModel.videoInfo.collectAsState()
    val videoInfoLoading by viewModel.videoInfoLoading.collectAsState()
    var infoVideo by remember { mutableStateOf<Video?>(null) }

    // ── v1.1.2: search history + channel-scoped search ─────────────────────
    val searchHistory by viewModel.searchHistory.collectAsState()
    val searchSourceFilter by viewModel.searchSourceFilter.collectAsState()

    // Forward result feedback
    val toastHostState = remember { androidx.compose.material3.SnackbarHostState() }
    LaunchedEffect(forwardResult) {
        if (forwardResult != null) {
            android.widget.Toast.makeText(context, forwardResult, android.widget.Toast.LENGTH_LONG).show()
            viewModel.clearForwardResult()
        }
    }

    // Search isolation: suppress infinite-scroll prefetch while a search query is active.
    // loadMore() appends to _sourcePages which would bleed feed content into search results.
    listState.OnNearBottom(threshold = viewModel.prefetchThreshold) {
        if (searchQuery.isBlank()) viewModel.loadMore()
    }

    // v1.1.9: typing goes through viewModel.setSearchQuery — the query, the debounce
    // and the results all live in the (session-scoped) ViewModel now, so switching to
    // the Library/Settings tab and back KEEPS the search exactly as it was. The old
    // composable-local LaunchedEffect re-fired (and lost) the search on every return.

    // Bug fix #9/#10: use Telegram search results when query is active, else show full feed
    val displayVideos = if (searchQuery.isBlank()) videos else searchResults
    val downloadedVideos = remember(videos) { videos.filter { it.isDownloaded } }
    // P1 fix: "Recently Added" was just videos.take(5) — the first five feed items, not
    // recency. Now sorted by actual Telegram uploadDate (fallback: feed order).
    val recentlyAdded = remember(videos) {
        if (videos.any { it.uploadDate > 0 }) videos.sortedByDescending { it.uploadDate }.take(10)
        else videos.take(5)
    }
    // P1 visual: hero/featured rail — top feed item as a full-width 16:9 banner
    val heroVideo = remember(videos) { videos.firstOrNull() }

    // ── v1.1.16 समूह (Samuh v2 — logical folders) ──────────────────────────────
    // OFF by default; enabled per-user from Advanced Settings → Samuh. v1.1.16
    // replaces the flat strict-episode rule with the LOGICAL model (one engine,
    // MediaGrouping, shared with नवीन प्रीव्यू): movies fold by name+year, series
    // fold by show with season sub-folders, franchises nest. Tapping a folder
    // OPENS THE FOLDER SCREEN over this one (back returns); long-press shows
    // Download-all + every file name + the total size.
    val samuhEnabled by SamuhStore.flow(context).collectAsState(initial = false)
    fun samuhEntries(list: List<Video>): List<MediaGrouping.Entry<Video>> =
        if (samuhEnabled) groupVideos(list)
        else list.map { MediaGrouping.Entry.Single(it) }
    val searchEntries = remember(displayVideos, samuhEnabled) { samuhEntries(displayVideos) }
    val allEntries = remember(videos, samuhEnabled) { samuhEntries(videos) }
    // long-press popup state for folder rows
    var samuhMenuFolder by remember { mutableStateOf<MediaGrouping.Entry.Folder<Video>?>(null) }
    fun openFolder(folder: MediaGrouping.Entry.Folder<Video>, src: String) {
        navController.navigate(Screen.SamuhFolder.createRoute(folder.key, src))
    }

    // ── v1.1.16 नवीन प्रीव्यू (Naveen Preview — BETA) ───────────────────────────
    // OFF by default (Advanced Settings → Naveen Preview). When ON, the Home
    // big preview becomes a carousel of 4-5 UNIQUE logical movies/series from
    // the newest uploads — every Pushpa variant is ONE Pushpa card. Reactive:
    // the DataStore flow shows/hides it without a restart.
    // v1.1.18 FIX ("Naveen preview is showing me the same movies with different
    // qualities, it should only show DIFFERENT movies"): folders are now deduped
    // by their normalized title (displayTitle is already stopword-stripped, so
    // "pushpa" 2020 and "pushpa" 2021 — the same movie with mismatched year tags
    // — collapse into ONE card, while "pushpa 2" stays its own movie). The
    // v1.1.18 MediaParse glued-year fix merges the quality variants at the root;
    // this pass guarantees the carousel never repeats a movie either way.
    val naveenEnabled by NaveenStore.flow(context).collectAsState(initial = false)
    val naveenFolders = remember(videos, naveenEnabled) {
        if (!naveenEnabled) emptyList()
        else {
            val seen = LinkedHashMap<String, MediaGrouping.Entry.Folder<Video>>()
            groupVideos(videos)
                .filterIsInstance<MediaGrouping.Entry.Folder<Video>>()
                .sortedByDescending { it.latestUpload }
                .forEach { folder ->
                    val identity = folder.displayTitle.trim().lowercase()
                    val existing = seen[identity]
                    if (existing == null ||
                        // Same identity but this folder is richer → it wins.
                        folder.items.size > existing.items.size
                    ) seen[identity] = folder
                }
            seen.values.take(5)
        }
    }

    // DRY (v1.1.15): the ONE full-card renderer for this screen — search results,
    // v1.1.20 (request: "clicking a poster of a video that is not downloaded
    // directly starts playing it, but it cannot play — don't play videos that
    // are not streamable in Telegram, start downloading them instead"): ONE
    // gate for every card on this screen. Streamable/downloaded → the player;
    // otherwise the download starts and a toast explains why.
    val notStreamableMsg = t("download_started_not_streamable")
    fun openVideo(video: Video) {
        Haptics.tap()
        if (video.isStreamable || video.isDownloaded) {
            navController.navigate(Screen.Player.createRoute(video.id))
        } else {
            viewModel.startDownload(video)
            android.widget.Toast.makeText(
                context, notStreamableMsg, android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    // the All-Videos list and expanded Samuh folder members all used to copy-paste
    // the same HorizontalVideoCard wiring (three places to forget a callback).
    val renderVideoRow: @Composable (Video) -> Unit = { video ->
        val dlTask by viewModel.downloadTaskFlow(video.id).collectAsState(initial = null)
        HorizontalVideoCard(
            video = video,
            onClick = { openVideo(video) },
            onDownloadClick = { if (!video.isDownloaded) viewModel.startDownload(video) },
            onPauseDownload = { viewModel.pauseDownload(video.id) },
            onResumeDownload = { viewModel.resumeDownload(video.id) },
            onDeleteDownload = { viewModel.deleteDownload(video.id) },
            onStopDownload = { viewModel.stopDownload(video.id) },
            downloadState = dlTask?.state,
            // v1.1.6: रक्षणम् (Save For Later) — one toggle
            isSaved = video.id in savedIds,
            onToggleSaved = { viewModel.toggleSaveForLater(video) },
            // v1.1.2: info-above-file dialog, forward, save-to-gallery
            onInfo = { infoVideo = video; viewModel.loadVideoInfo(video) },
            onForward = { viewModel.loadForwardTargets(); showForwardPickerFor = video },
            onSaveToGallery = { saveVideoToGallery(context, video) }
        )
    }

    Scaffold(
        topBar = {
            // v1.1.3 glass header (MovieDex reference): HasikitTopBar gives Home the
            // SAME top spacing as Library and Settings (status bar + 8dp top, 12dp
            // bottom) — titles now sit equally close to the top on all three screens.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                MaterialTheme.colorScheme.background.copy(alpha = 0.0f)
                            )
                        )
                    )
                    // v1.1.3: identical inset + paddings on all three main screens
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PlayCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Hasikit", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, letterSpacing = 0.5.sp)
                    Spacer(Modifier.weight(1f))
                    // v1.1.7 (issue #15 pt.26): the old FolderOpen "play video from
                    // device" icon is REMOVED from Home ("there is some unwanted folder
                    // icon, I think it is for open videos from local device, but no
                    // that's not the way to open it in the player"). Local device
                    // videos are now imported from Library → Local (files / folder /
                    // whole phone) — the VLC-style import — and played from there.
                }
                Spacer(Modifier.height(10.dp))
                PixelSearchBar(
                    value = searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    hint = t("search_hint"),
                    // v1.1.18: the IME search key SUBMITS — the only moment a
                    // recent-search entry is recorded (Metrolist parity).
                    onSubmit = { viewModel.submitSearchQuery(it) }
                )
                // v1.1.2: recent searches — tap to replay, long-press to remove one,
                // "Clear" wipes them. Shown while the search bar is empty.
                if (searchQuery.isBlank() && searchHistory.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        androidx.compose.material3.AssistChip(
                            onClick = { viewModel.clearSearchHistory() },
                            label = { Text(t("recent_searches_clear"), style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.Default.DeleteSweep, null, Modifier.size(14.dp)) }
                        )
                        searchHistory.forEach { recent ->
                            androidx.compose.material3.InputChip(
                                selected = false,
                                onClick = { viewModel.submitSearchQuery(recent) },
                                label = { Text(recent, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp)) },
                                leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(14.dp)) }
                            )
                        }
                    }
                }
                // Search intent chips — shown when query is active and intent has structured fields
                if (searchQuery.isNotBlank() && searchIntent != null) {
                    val intent = searchIntent!!
                    val chips = buildList {
                        intent.year?.let { add("\uD83D\uDCC5 $it") }
                        intent.audioLanguage?.let { add("\uD83D\uDD0A $it") }
                        intent.subtitleLanguage?.let { add("\uD83D\uDCAC Sub: $it") }
                        intent.audioType?.let { add("\uD83C\uDFB5 $it") }
                        intent.quality?.let { add("\uD83C\uDFAC $it") }
                    }
                    if (chips.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            chips.forEach { label ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    tonalElevation = 2.dp
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                // v1.1.2: channel-scoped SEARCH — while a query is active, tapping a
                // channel chip here re-runs the search against THAT channel only
                // (Stage 2 hits one chat instead of all of them — fewer API calls).
                if (searchQuery.isNotBlank() && availableSources.size > 1) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = searchSourceFilter == null,
                            onClick = { viewModel.setSearchSourceFilter(null) },
                            label = { Text(t("all_channels"), style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = if (searchSourceFilter == null) {
                                { Icon(Icons.Default.AllInclusive, null, Modifier.size(14.dp)) }
                            } else null
                        )
                        availableSources.forEach { source ->
                            FilterChip(
                                selected = searchSourceFilter == source.chatId,
                                onClick = { viewModel.setSearchSourceFilter(source.chatId) },
                                label = { Text(source.title, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
                // v1.1.2 home chips: channels with NO content vanish; a single content
                // channel shows ONLY its own chip (no "All Sources" button); multiple
                // channels get All Sources + per-channel chips.
                // v1.1.19 FIX ("I am seeing two 'All channels, Hasikit, The backup
                // channel' lines while searching"): the FEED chips used to render
                // alongside the SEARCH-scoped chips above — two identical rows.
                // The feed row hides while a search query is active.
                if (searchQuery.isBlank() && availableSources.size == 1) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val only = availableSources.first()
                        FilterChip(
                            selected = true,
                            onClick = { viewModel.setSourceFilter(null) },
                            label = { Text(only.title, style = MaterialTheme.typography.labelMedium) },
                            leadingIcon = { Icon(Icons.Default.PlayCircle, null, Modifier.size(14.dp)) }
                        )
                    }
                } else if (searchQuery.isBlank() && availableSources.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedSourceFilter == null,
                            onClick = { viewModel.setSourceFilter(null) },
                            label = { Text("All Sources", style = MaterialTheme.typography.labelMedium) }
                        )
                        // PDF fix: chips show the resolved Telegram channel title
                        availableSources.forEach { source ->
                            FilterChip(
                                selected = selectedSourceFilter == source.chatId,
                                onClick = { viewModel.setSourceFilter(source.chatId) },
                                label = { Text(source.title, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        // In-app update dialog (soft = dismissible "Later"; major bump = forced)
        val update = availableUpdate
        if (update != null && !(updateDismissed && !update.isForce)) {
            UpdateDialog(update = update, onDismiss = { updateDismissed = true })
        }

        // Main channel gate (PDF): join popup for logged-in non-members
        val gate = mainChannelGate
        if (gate != null) {
            AlertDialog(
                onDismissRequest = { viewModel.dismissMainChannelGate() },
                icon = { Icon(Icons.Default.Campaign, null, tint = MaterialTheme.colorScheme.primary) },
                title = { Text("Join ${gate.channelTitle}", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text("You are not a member of the Hasikit main channel yet.\n\nJoin to keep receiving new releases inside the app.")
                        // v1.1.4: real failure reasons from TDLib (revoked link,
                        // FLOOD_WAIT, no connection) shown inline
                        val js = joinState
                        if (js is HomeViewModel.JoinState.Failed) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "${t("join_failed")}: ${js.reason}",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {
                    // v1.1.4: join IN-APP via TDLib — no Chrome, the app is the
                    // Telegram client (request: "the link is opening in chrome, i
                    // want it inside the app").
                    Button(
                        onClick = { viewModel.joinMainChannel() },
                        enabled = joinState !is HomeViewModel.JoinState.Joining
                    ) {
                        if (joinState is HomeViewModel.JoinState.Joining) {
                            CurvyLoader(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(t("joining"))
                        } else {
                            Text(t("join_channel"))
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissMainChannelGate() }) { Text(t("not_now")) }
                }
            )
        }

        // Forward-to-Telegram picker
        if (showForwardPickerFor != null) {
            ForwardPickerDialog(
                targets = forwardTargets,
                onDismiss = { showForwardPickerFor = null },
                onPick = { target ->
                    showForwardPickerFor?.let { viewModel.forwardVideo(it, target) }
                    showForwardPickerFor = null
                }
            )
        }

        // v1.1.2: channel info-above-file dialog ("View Info" on a video card)
        // v1.1.16: the Samuh folder long-press popup (Download all + file list + size).
        samuhMenuFolder?.let { sf ->
            SamuhFolderMenu(
                folder = sf,
                onDownloadAll = { toDownload ->
                    toDownload.forEach { v -> viewModel.startDownload(v) }
                },
                onDismiss = { samuhMenuFolder = null }
            )
        }
        infoVideo?.let { iv ->
            VideoInfoDialog(
                video = iv,
                info = videoInfo,
                loading = videoInfoLoading,
                onDismiss = { infoVideo = null; viewModel.clearVideoInfo() },
                onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                    }
                }
            )
        }

        PullToRefreshBox(
            // v1.1.17 FIX ("pull-to-refresh shows no refreshing animation, want it
            // like Chromium reloading a page"): the old condition
            // `isLoading && videos.isNotEmpty()` could NEVER be true — refresh()
            // empties the feed before isLoading flips, so the wavy spinner never
            // showed. The ViewModel's dedicated isRefreshing now drives the
            // indicator for the whole manual reload, exactly like a browser page
            // reload spinner.
            isRefreshing = manualRefreshing || (isLoading && videos.isNotEmpty()),
            onRefresh = { Haptics.tap(); viewModel.refresh() },
            modifier = Modifier.padding(padding).fillMaxSize(),
            // v1.1.5: M3 EXPRESSIVE pull-to-refresh indicator (request: "When I pull
            // down on home screen for refresh it is still showing some simple loader,
            // use https://m3.material.io … use this loading indicator") — the plain
            // Material spinner is replaced by the wavy circular indicator.
            indicator = {
                if (manualRefreshing || (isLoading && videos.isNotEmpty())) {
                    com.trixsearch.hasikit.ui.components.CircularWavyProgressIndicator(
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                    )
                }
            }
        ) {
            // Skeleton loader — shown on first open until the first full page of videos is ready
            // Prevents single-item startup state and blank screen flash
            if (isLoading && videos.isEmpty()) {
                FeedSkeletonLoader()
                return@PullToRefreshBox
            }

            // Fast scroller wraps the LazyColumn so the thumb overlays on the right side
            FastScrollerBox(listState = listState) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                // Initial loading — replaced by skeleton above, this branch is now unreachable
                // but kept as safety fallback
                if (isLoading && videos.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CurvyLoader()
                                Spacer(Modifier.height(12.dp))
                                Text("Loading content…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    return@LazyColumn
                }

                // No access state — v1.1.2: actionable buttons (join the channel with the
                // invite link configured via secrets; talk directly to the maintainer bot)
                if (noAccessMessage != null && videos.isEmpty() && !isLoading) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(noAccessMessage!!, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                Spacer(Modifier.height(16.dp))
                                Button(onClick = {
                                    // v1.1.4: join IN-APP via TDLib (no browser)
                                    val urls = com.trixsearch.hasikit.BuildConfig.TELEGRAM_MAIN_CHANNEL_URL.split(',')
                                        .map { it.trim() }.filter { it.isNotBlank() }
                                    val invite = urls.firstOrNull { it.contains("+") } ?: urls.firstOrNull()
                                    invite?.let { viewModel.joinInviteLinkInApp(it) }
                                }) {
                                    Icon(Icons.Default.GroupAdd, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(t("join_channels"))
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = {
                                    // Open a direct chat with the maintainer bot
                                    runCatching {
                                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("tg://resolve?domain=hasikit_m_bot")))
                                    }.onFailure {
                                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/hasikit_m_bot")))
                                    }
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(t("talk_to_maintainer"))
                                }
                            }
                        }
                    }
                    return@LazyColumn
                }

                // Error state
                if (error != null && videos.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
                                Spacer(Modifier.height(8.dp))
                                Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { viewModel.refresh() }) { Text("Retry") }
                            }
                        }
                    }
                    return@LazyColumn
                }

                // Search results — uses Telegram search (bug fix #9/#10)
                if (searchQuery.isNotBlank()) {
                    item { SectionHeader(t("results_for").replace("%1", searchQuery)) }
                    if (isSearching) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CurvyLoader(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.height(8.dp))
                                    Text(t("searching"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    } else if (displayVideos.isEmpty()) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.SearchOff, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(t("no_videos_found").replace("%1", searchQuery), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        "Try checking spelling, changing filters, or different keywords",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 32.dp)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    // v1.1.19: the failed query pre-fills the request
                                    // form's content name.
                                    Button(onClick = { navController.navigate(Screen.RequestContent.prefillRoute(searchQuery)) }) {
                                        Icon(Icons.Default.MovieFilter, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(t("request_content"))
                                    }
                                }
                            }
                        }
                    } else {
                        // v1.1.16 (Samuh v2): logical folders — tap opens the FOLDER
                        // SCREEN over this one, long-press shows the Download-all popup.
                        // v1.1.18 FIX (the "jinn wedding folder shows no files" bug):
                        // these folders were grouped from the HOME SEARCH RESULTS
                        // (displayVideos), so they must open with src="home-search" —
                        // the folder screen used to re-derive them from the FEED,
                        // which never contains deep-history search hits, and came
                        // up EMPTY.
                        items(searchEntries.size, key = { i ->
                            when (val e = searchEntries[i]) {
                                is MediaGrouping.Entry.Single -> "search_${e.item.id}"
                                is MediaGrouping.Entry.Folder -> "samuh_search_${e.key}"
                            }
                        }) { i ->
                            when (val e = searchEntries[i]) {
                                is MediaGrouping.Entry.Single -> renderVideoRow(e.item)
                                is MediaGrouping.Entry.Folder -> FolderRowWithMenu(
                                    folder = e,
                                    onOpen = { openFolder(e, if (searchQuery.isBlank()) "home" else "home-search") },
                                    onLongPress = { samuhMenuFolder = e }
                                )
                            }
                        }
                    }
                    return@LazyColumn
                }

                // P1 visual: hero/featured rail with gradient scrim (top feed item).
                // v1.1.16 नवीन प्रीव्यू (Naveen Preview — BETA): when enabled, the
                // single hero becomes a smart carousel of 4-5 UNIQUE logical
                // movies/series from the newest uploads (every Pushpa variant =
                // ONE Pushpa card). Home order per spec: Naveen Preview →
                // Continue Watching → Recently Added.
                if (searchQuery.isBlank() && naveenEnabled && naveenFolders.isNotEmpty()) {
                    item { SectionHeader(t("section_naveen")) }
                    // v1.1.21 (request: "Naveen Drishya — 3x2 six in one screen,
                    // then 3x2 in the next, then a third, and then it comes back
                    // to the first slide — 3 slides total"): a Metrolist-Speed-
                    // Dial-style PAGED grid — 3 columns x 2 rows per page, up to
                    // 3 pages (18 folders), and the pager wraps around forever
                    // (swiping forward past the last page lands back on page 1).
                    item {
                        NaveenPagedGrid(
                            folders = naveenFolders.take(18),
                            onOpen = { folder -> openFolder(folder, "home") }
                        )
                    }
                } else if (searchQuery.isBlank() && heroVideo != null) {
                    item { HeroCard(heroVideo) { openVideo(heroVideo) } }
                }

                // Continue Watching
                if (continueWatching.isNotEmpty()) {
                    item { SectionHeader(t("section_continue")) }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(continueWatching, key = { "cw_${it.first.id}" }) { (video, progress) ->
                                ContinueWatchingCard(video, progress) { openVideo(video) }
                            }
                        }
                    }
                }

                // Recently Added
                if (recentlyAdded.isNotEmpty()) {
                    item { SectionHeader(t("section_recent")) }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(recentlyAdded, key = { "recent_${it.id}" }) { video ->
                                RecentCard(video) { openVideo(video) }
                            }
                        }
                    }
                }

                // Downloads
                if (downloadedVideos.isNotEmpty()) {
                    item { SectionHeader(t("section_downloads")) }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(downloadedVideos, key = { "dl_${it.id}" }) { video ->
                                DownloadedCard(video) { openVideo(video) }
                            }
                        }
                    }
                }

                // All Videos — v1.1.2: List ↔ Gallery view toggle (default list)
                item {
                    SectionHeader(
                        title = "All Videos",
                        actionText = if (galleryView) t("list_view") else t("gallery_view"),
                        onAction = { galleryView = !galleryView }
                    )
                }
                if (galleryView) {
                    // Gallery: rows of two compact poster cards; long-press opens the
                    // same action sheet, tap plays, download icon downloads.
                    // v1.1.16 (Samuh in GALLERY VIEW — request): the grid groups
                    // through the same logical engine; folders render as poster
                    // cards with the file count, opening the folder screen on tap.
                    val galleryEntries = allEntries
                    items(galleryEntries.chunked(2), key = { row ->
                        "g_" + row.joinToString("_") { e ->
                            when (e) {
                                is MediaGrouping.Entry.Single -> e.item.id
                                is MediaGrouping.Entry.Folder -> "f_${e.key}"
                            }
                        }
                    }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            row.forEach { entry ->
                                when (entry) {
                                    is MediaGrouping.Entry.Single -> {
                                        val video = entry.item
                                        val dlTask by viewModel.downloadTaskFlow(video.id).collectAsState(initial = null)
                                        GalleryVideoCard(
                                            video = video,
                                            downloadState = dlTask?.state,
                                            isSaved = video.id in savedIds,
                                            onClick = { openVideo(video) },
                                            onDownloadClick = { if (!video.isDownloaded) viewModel.startDownload(video) },
                                            onPauseDownload = { viewModel.pauseDownload(video.id) },
                                            onResumeDownload = { viewModel.resumeDownload(video.id) },
                                            onStopDownload = { viewModel.stopDownload(video.id) },
                                            onDeleteDownload = { viewModel.deleteDownload(video.id) },
                                            onInfo = { infoVideo = video; viewModel.loadVideoInfo(video) },
                                            onForward = { viewModel.loadForwardTargets(); showForwardPickerFor = video },
                                            onSaveToGallery = { saveVideoToGallery(context, video) },
                                            onToggleSaved = { viewModel.toggleSaveForLater(video) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    is MediaGrouping.Entry.Folder -> FolderGalleryCard(
                                        folder = entry,
                                        onClick = { openFolder(entry, "home") },
                                        onLongPress = { samuhMenuFolder = entry },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            // odd count: pad the last row so the single card keeps half width
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    // v1.1.16 (Samuh v2): logical folders in the list view.
                    items(allEntries.size, key = { i ->
                        when (val e = allEntries[i]) {
                            is MediaGrouping.Entry.Single -> "all_${e.item.id}"
                            is MediaGrouping.Entry.Folder -> "samuh_all_${e.key}"
                        }
                    }) { i ->
                        when (val e = allEntries[i]) {
                            is MediaGrouping.Entry.Single -> renderVideoRow(e.item)
                            is MediaGrouping.Entry.Folder -> FolderRowWithMenu(
                                folder = e,
                                onOpen = { openFolder(e, "home") },
                                onLongPress = { samuhMenuFolder = e }
                            )
                        }
                    }
                }

                // Bottom loader — shown while fetching next page, removed when complete
                if (isLoadingMore) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CurvyLoader(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(t("loading_more"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                } // end LazyColumn
            } // end FastScrollerBox
        }
    }
}

@Composable
private fun SectionHeader(title: String, actionText: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        if (actionText != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/**
 * v1.1.2: compact gallery card (poster-style) for the Gallery View of All Videos.
 * Tap plays, long-press opens the same action sheet, the download pill in the corner
 * starts a download (or manages an active one).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun GalleryVideoCard(
    video: Video,
    downloadState: DownloadState? = null,
    isSaved: Boolean = false,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onInfo: () -> Unit,
    onForward: () -> Unit,
    onSaveToGallery: () -> Unit,
    onToggleSaved: () -> Unit,
    // v1.1.9: the gallery view's cards get the SAME live download controls the list
    // view has — these were missing (no-ops) so pause/stop did nothing here.
    onPauseDownload: (() -> Unit)? = null,
    onResumeDownload: (() -> Unit)? = null,
    onStopDownload: (() -> Unit)? = null,
    onDeleteDownload: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showContextMenu by remember { mutableStateOf(false) }
    Card(
        modifier = modifier
            .padding(vertical = 6.dp)
            .combinedClickable(onClick = onClick, onLongClick = { showContextMenu = true }),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Column {
            Box {
                VideoThumbnail(url = video.thumbnail, localVideoPath = video.localPath, modifier = Modifier.fillMaxWidth().height(104.dp))
                Box(modifier = Modifier.fillMaxWidth().height(104.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
                VideoMetaBadge(duration = video.duration, size = video.size, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp))
                // Download affordance — v1.1.9: RUNNING transfers show pause + stop
                // right on the gallery card (same as the list view); the single icon
                // remains for idle/completed states.
                when (downloadState) {
                    DownloadState.DOWNLOADING, DownloadState.QUEUED -> Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.55f)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Pause, "Pause",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp).padding(2.dp).clickable { Haptics.tap(); onPauseDownload?.invoke() }
                        )
                        Icon(
                            Icons.Default.Stop, "Stop",
                            tint = androidx.compose.ui.graphics.Color(0xFFFF6B6B),
                            modifier = Modifier.size(16.dp).padding(2.dp).clickable { Haptics.tap(); onStopDownload?.invoke() }
                        )
                    }
                    DownloadState.PAUSED -> Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.55f)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.PlayArrow, "Resume",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp).padding(2.dp).clickable { Haptics.tap(); onResumeDownload?.invoke() }
                        )
                        Icon(
                            Icons.Default.Stop, "Stop",
                            tint = androidx.compose.ui.graphics.Color(0xFFFF6B6B),
                            modifier = Modifier.size(16.dp).padding(2.dp).clickable { Haptics.tap(); onStopDownload?.invoke() }
                        )
                    }
                    else -> Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(28.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            when {
                                video.isDownloaded -> Icons.Default.DownloadDone
                                downloadState == DownloadState.DOWNLOADING -> Icons.Default.Downloading
                                else -> Icons.Default.Download
                            },
                            "Download",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp).clickable {
                                Haptics.tap()
                                if (!video.isDownloaded && downloadState == null) onDownloadClick()
                            }
                        )
                    }
                }
                if (video.duration <= 0L) {
                    // small progress line while downloading — v1.1.4: LinearWavy
                    // v1.1.15: "make the curves little smaller" — amplitude 0.35.
                    if (downloadState == DownloadState.DOWNLOADING && video.downloadProgress > 0f) {
                        LinearWavyProgressIndicator(
                            progress = { video.downloadProgress },
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                            stroke = 3.dp,
                            amplitude = 0.35f
                        )
                    }
                }
            }
            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(
                    video.displayTitle(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (video.sourceLabel.isNotBlank()) {
                    Text(
                        video.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
    if (showContextMenu) {
        VideoActionsSheet(
            video = video,
            isSaved = isSaved,
            downloadState = downloadState,
            onDismiss = { showContextMenu = false },
            onPlay = onClick,
            onInfo = onInfo,
            onToggleSaved = onToggleSaved,
            onDownload = onDownloadClick,
            onPauseDownload = { onPauseDownload?.invoke() },
            onResumeDownload = { onResumeDownload?.invoke() },
            onStopDownload = { onStopDownload?.invoke() },
            onDeleteDownload = { onDeleteDownload?.invoke() },
            onForward = onForward,
            onSaveToGallery = onSaveToGallery
        )
    }
}

/**
 * v1.1.21: the View-Info label/value row, hoisted to top level — a LOCAL
 * @Composable fun breaks kapt's Java stub generation ("Composable is not a
 * repeatable annotation").
 */
@Composable
private fun InfoRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    if (value.isBlank()) return
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(100.dp))
        if (onClick != null) {
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                modifier = Modifier.weight(1f).clickable { Haptics.tap(); onClick() }
            )
        } else {
            Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * v1.1.2: "View Info" dialog — the channel's info message ABOVE the file
 * (description / director / IMDb link) + the usual file metadata + open-link button.
 */
@Composable
fun VideoInfoDialog(
    video: Video,
    info: HomeViewModel.ChannelInfo?,
    loading: Boolean,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val context = LocalContext.current
    // v1.1.20: the uploader's structured details from the title message
    // (director / writers / stars / language / release date).
    val titleMessage = remember(video.id) {
        com.trixsearch.hasikit.util.TitleMessage.parse(info?.text ?: video.infoText)
    }
    val details = titleMessage?.details
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Info, null) },
        title = {
            // v1.1.20 (request: "the imdb hyperlink over his name — only in view
            // info"): when an IMDb link exists the NAME itself is the link.
            val link = info?.url ?: video.infoUrl
            if (link != null) {
                Text(
                    video.displayTitle(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { Haptics.tap(); onOpenUrl(link) }
                )
            } else {
                Text(video.displayTitle(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // v1.1.18 (request: "if IMDB link is present and someone clicks View
                // Info, also try to load the poster of that movie"): the poster from
                // the IMDb link rides at the TOP of the dialog — the same fetcher the
                // folder posters use (ImdbPoster, negative-cached, never throws).
                val imdbUrl = info?.url ?: video.infoUrl
                var posterUrl by remember(imdbUrl) { mutableStateOf<String?>(null) }
                LaunchedEffect(imdbUrl) {
                    posterUrl = com.trixsearch.hasikit.util.ImdbPoster.fetchPoster(imdbUrl)
                }
                if (posterUrl != null) {
                    coil.compose.SubcomposeAsyncImage(
                        model = posterUrl,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                }
                // Channel info above the file
                when {
                    loading -> Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CurvyLoader(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(t("info_fetching"), style = MaterialTheme.typography.bodySmall)
                    }
                    info != null -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ) {
                            Text(
                                info.text,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        if (info.url != null) {
                            OutlinedButton(onClick = { onOpenUrl(info.url!!) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.OpenInNew, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(t("info_open_link"), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    else -> {}
                }
                // v1.1.20: the uploader's details (निर्देशक / स्टार्स / Language…).
                if (details != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        InfoRow(t("info_director"), details.director ?: "")
                        InfoRow(t("info_writers"), details.writers ?: "")
                        InfoRow(t("info_stars"), details.stars ?: "")
                        InfoRow(t("info_language"), details.language ?: "")
                        InfoRow(t("info_release"), details.releaseDate ?: "")
                    }
                }
                InfoRow(t("info_channel"), video.sourceLabel)
                InfoRow(t("info_size"), if (video.size > 0) formatBytes(video.size) else "—")
                InfoRow(t("info_duration"), if (video.duration > 0) formatTime(video.duration) else "—")
                // v1.1.20 (request: "press and hold → view info must show the
                // caption as well as the title message"): the caption ALWAYS
                // shows, alongside the info text above.
                if (!video.caption.isNullOrBlank()) InfoRow(t("info_caption"), video.caption)
                if (!video.localPath.isNullOrBlank()) InfoRow(t("info_local_path"), video.localPath)
                if (!video.telegramLink.isNullOrBlank()) {
                    // capture the non-null link — property smart-casts don't survive into lambdas
                    val tgLink = video.telegramLink
                    InfoRow(t("info_telegram"), tgLink, onClick = { onOpenUrl(tgLink) })
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

// P1 visual: 16:9 card system (160x90) — W11 fix: infinite marquee dropped (truncate
// with ellipsis instead; only the full-screen player title keeps a marquee).
@Composable
fun RecentCard(video: Video, onClick: () -> Unit) {
    Card(modifier = Modifier.width(160.dp).clickable { onClick() }, shape = RoundedCornerShape(12.dp), elevation = CardDefaults.cardElevation(3.dp)) {
        Box {
            // Pass localPath for video frame fallback when Telegram thumbnail is absent
            VideoThumbnail(url = video.thumbnail, localVideoPath = video.localPath, modifier = Modifier.fillMaxWidth().height(90.dp))
            Box(modifier = Modifier.fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            // v1.1.17 FIX ("title, length and size are overlapping in Recently
            // Added / Downloads"): title + meta chip share ONE bottom Row now.
            CardBottomOverlayRow(
                title = video.displayTitle(),
                duration = video.duration,
                size = video.size,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

/**
 * v1.1.16 — the Samuh folder as a GALLERY card (Home gallery view — request:
 * "Samuh feature should work in gallery view also"): poster art with a file
 * count chip, tap opens the folder screen, long-press the popup.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FolderGalleryCard(
    folder: MediaGrouping.Entry.Folder<Video>,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { Haptics.tap(); onClick() }, onLongClick = { Haptics.tap(); onLongPress() }),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Column {
            Box(modifier = Modifier.fillMaxWidth().height(140.dp)) {
                com.trixsearch.hasikit.ui.components.FolderPoster(
                    imdbUrl = folder.imdbUrl,
                    thumbnailUrl = (folder.posterItem as? Video)?.thumbnail,
                    kind = folder.kind,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                ) {
                    Text(
                        t("samuh_files_count").replace("%1", folder.fileCount.toString()),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    folder.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (folder.totalSize > 0) {
                    Text(
                        Formatters.formatBytes(folder.totalSize),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * v1.1.19: ONE Naveen grid tile — the Metrolist Speed-Dial look for the
 * "Newly Uploaded" section: a rounded poster tile (fillMaxWidth × 150dp),
 * artwork crop, bottom scrim with the folder title + file count, and a quality
 * badge when present. Replaces the old horizontal carousel card.
 */
/**
 * v1.1.21 — the Naveen Drishya PAGED grid (Metrolist Speed-Dial look): 3x2
 * tiles per page. WRAP-AROUND: the pager is virtually infinite — the visible
 * page is `pageIndex % realPageCount` and it starts in the middle, so swiping
 * forward past the LAST page lands back on the FIRST (and backward from the
 * first wraps to the last) with no rubber-band dead end. One Canvas draws the
 * worm-style dots (Metrolist's own indicator look).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NaveenPagedGrid(
    folders: List<MediaGrouping.Entry.Folder<Video>>,
    onOpen: (MediaGrouping.Entry.Folder<Video>) -> Unit
) {
    if (folders.isEmpty()) return
    val perPage = 6
    val pages = (folders.size + perPage - 1) / perPage
    // The infinite-wrap trick: 200*pages virtual pages, start aligned in the
    // middle; every render maps back with modulo. Swiping past either end
    // never hits a wall.
    val virtualPages = if (pages > 1) pages * 200 else 1
    val startPage = if (pages > 1) pages * 100 else 0
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = startPage,
        pageCount = { virtualPages }
    )

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth()
        ) { vPage ->
            val page = ((vPage % pages) + pages) % pages
            val pageItems = folders.drop(page * perPage).take(perPage)
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pageItems.chunked(3).forEach { rowFolders ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowFolders.forEach { folder ->
                            Box(modifier = Modifier.weight(1f)) {
                                NaveenGridTile(folder) { onOpen(folder) }
                            }
                        }
                        // pad the last row so tiles keep equal width
                        repeat(3 - rowFolders.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (pages > 1) {
            Spacer(Modifier.height(10.dp))
            // Metrolist's worm indicator — one Canvas, no per-dot composables.
            val active = MaterialTheme.colorScheme.primary
            val inactive = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            androidx.compose.foundation.Canvas(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = (12.dp * pages - 6.dp), height = 6.dp)
            ) {
                val dot = size.height
                val pitch = dot * 2
                val radius = androidx.compose.ui.geometry.CornerRadius(dot / 2, dot / 2)
                repeat(pages) {
                    drawRoundRect(
                        inactive,
                        topLeft = androidx.compose.ui.geometry.Offset(it * pitch, 0f),
                        size = androidx.compose.ui.geometry.Size(dot, dot),
                        cornerRadius = radius
                    )
                }
                // The visible position inside the REAL pages, wrap-safe.
                val raw = pagerState.currentPage - startPage
                val position = (raw.toFloat() % pages + pages) % pages +
                    pagerState.currentPageOffsetFraction
                val bounded = position.coerceIn(0f, (pages - 1).toFloat())
                val pageF = kotlin.math.floor(bounded)
                val fraction = bounded - pageF
                val left = (pageF + (fraction * 2 - 1).coerceAtLeast(0f)) * pitch
                val right = (pageF + (fraction * 2).coerceAtMost(1f)) * pitch + dot
                drawRoundRect(
                    active,
                    topLeft = androidx.compose.ui.geometry.Offset(left, 0f),
                    size = androidx.compose.ui.geometry.Size(right - left, dot),
                    cornerRadius = radius
                )
            }
        }
    }
}

@Composable
private fun NaveenGridTile(
    folder: MediaGrouping.Entry.Folder<Video>,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clickable { Haptics.tap(); onClick() },
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Box {
            // Poster: any member's Telegram thumbnail (posterItem carries the best).
            folder.posterItem?.thumbnail?.let { raw ->
                val model = when {
                    raw.startsWith("file://") || raw.startsWith("content://") || raw.startsWith("http") -> raw
                    raw.startsWith("/") -> "file://$raw"
                    else -> raw
                }
                coil.compose.SubcomposeAsyncImage(
                    model = model,
                    contentDescription = folder.displayTitle,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } ?: Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.PlayCircle, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(34.dp)
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.8f)
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
            ) {
                Text(
                    folder.displayTitle,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        t("samuh_files_count").replace("%1", folder.fileCount.toString()),
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                    folder.year?.let {
                        Text(
                            "· $it",
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

/**
 * v1.1.17 FIX + DRY: the ONE bottom-overlay row for the home cards — title left
 * (weight), duration/size chip right. The old layout placed the title and the
 * badge as independent Box children, both bottom-anchored with no width
 * coordination, so a long title ran straight under the meta chip. A single Row
 * with weight(1f) keeps them apart on every card width.
 */
@Composable
private fun CardBottomOverlayRow(
    title: String,
    duration: Long,
    size: Long,
    modifier: Modifier = Modifier
) {
    // v1.1.18 (Metrolist parity — "multiline song titles"): titles wrap to a
    // second line when enabled in Appearance.
    val multiline = com.trixsearch.hasikit.LocalMultilineTitles.current
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            title,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = if (multiline) 2 else 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        VideoMetaBadge(duration = duration, size = size)
    }
}

/** Small translucent chip with duration + file size (PDF metadata request). */
@Composable
fun VideoMetaBadge(duration: Long, size: Long, modifier: Modifier = Modifier) {
    if (duration <= 0L && size <= 0L) return
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (duration > 0L) Text(formatTime(duration), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        if (size > 0L) Text(formatBytes(size), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ContinueWatchingCard(video: Video, progress: WatchProgress, onClick: () -> Unit) {
    val percent = if (progress.duration > 0) progress.lastPosition.toFloat() / progress.duration else 0f
    Card(modifier = Modifier.width(190.dp).clickable { onClick() }, shape = RoundedCornerShape(12.dp), elevation = CardDefaults.cardElevation(4.dp)) {
        Box {
            // Pass localPath for video frame fallback when Telegram thumbnail is absent
            VideoThumbnail(url = video.thumbnail, localVideoPath = video.localPath, modifier = Modifier.fillMaxWidth().height(107.dp))
            Box(modifier = Modifier.fillMaxWidth().height(107.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            Icon(Icons.Default.PlayCircle, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.align(Alignment.Center).size(36.dp))
            // v1.1.17 FIX: title and minutes-left shared ONE bottom Row — the old
            // two independent bottom-anchored Texts overlapped on long titles.
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    video.displayTitle(),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    // v1.1.18 (Metrolist parity): multiline titles.
                    maxLines = if (com.trixsearch.hasikit.LocalMultilineTitles.current) 2 else 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                // P2 Continue Watching enrichment: minutes-left label
                Text(
                    com.trixsearch.hasikit.util.Formatters.formatTimeRemaining(progress.lastPosition, progress.duration),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 11.sp
                )
            }
            // W12 fix: theme color instead of hardcoded Color.Red
            // v1.1.15 (request: "the video I have watched… should be shown as
            // line progress bar only, it is looking annoying"): amplitude 0 = a
            // dead-straight thin LINE — only downloads keep the wavy indicator.
            LinearWavyProgressIndicator(
                progress = { percent },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                stroke = 2.dp,
                amplitude = 0f,
                trackColor = Color.Gray.copy(alpha = 0.4f)
            )
        }
    }
}

@Composable
fun DownloadedCard(video: Video, onClick: () -> Unit) {
    Card(modifier = Modifier.width(150.dp).clickable { onClick() }, shape = RoundedCornerShape(12.dp), elevation = CardDefaults.cardElevation(3.dp)) {
        Box {
            VideoThumbnail(url = video.thumbnail, localVideoPath = video.localPath, modifier = Modifier.fillMaxWidth().height(84.dp))
            Box(modifier = Modifier.fillMaxWidth().height(84.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            // v1.1.17 FIX: title + meta chip share ONE bottom Row (same as
            // RecentCard — no more title-under-badge overlap).
            CardBottomOverlayRow(
                title = video.displayTitle(),
                duration = video.duration,
                size = video.size,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
            // W12 fix: theme color instead of hardcoded 0xFF1DB954; 11sp min text
            Surface(modifier = Modifier.align(Alignment.TopEnd).padding(5.dp), shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)) {
                Row(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.DownloadDone, null, tint = Color.White, modifier = Modifier.size(10.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("Saved", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// Updated HorizontalVideoCard to show actual download state and expose pause/resume/delete actions
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HorizontalVideoCard(
    video: Video,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit,
    // Added download control callbacks for home screen actions
    onPauseDownload: (() -> Unit)? = null,
    onResumeDownload: (() -> Unit)? = null,
    onDeleteDownload: (() -> Unit)? = null,
    // v1.1.5: STOP an in-flight download (request: "I want pause and stop button") —
    // distinct from delete: no completed file is touched, the transfer is cancelled.
    onStopDownload: (() -> Unit)? = null,
    // Current download state for showing correct label/actions
    downloadState: DownloadState? = null,
    // v1.1.6: रक्षणम् (Save For Later) — the single long-press save toggle
    isSaved: Boolean = false,
    onToggleSaved: (() -> Unit)? = null,
    // PDF-requested context-menu actions
    // v1.1.2: onTmdbInfo REMOVED (bot feature pulled); onInfo opens the channel
    // info-above-file dialog (handled at HomeScreen level with lazy fetch).
    onInfo: (() -> Unit)? = null,
    onForward: (() -> Unit)? = null,
    onSaveToGallery: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var showDownloadMenu by remember { mutableStateOf(false) }
    // Long-press context menu state
    var showContextMenu by remember { mutableStateOf(false) }
    // PDF: press-observing interaction source — drives the marquee title
    val cardInteraction = remember { MutableInteractionSource() }
    val cardPressed by cardInteraction.collectIsPressedAsState()
    // v1.1.2 Pixel UI: springy press scale on every card
    val pressScale by animateFloatAsState(
        targetValue = if (cardPressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "cardPressScale"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .scale(pressScale)
            // Long-press opens context menu; single tap plays/downloads
            .combinedClickable(
                interactionSource = cardInteraction,
                indication = androidx.compose.foundation.LocalIndication.current,
                // W7 fix: TDLib offset-download streaming plays documents too — the old
                // "download first" gate is gone.
                onClick = { Haptics.tap(); onClick() },
                onLongClick = { Haptics.tap(); showContextMenu = true }
            ),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(modifier = Modifier.height(82.dp)) {
            Box(modifier = Modifier.width(136.dp)) {
                // Pass localPath for video frame fallback when Telegram thumbnail is absent
                VideoThumbnail(url = video.thumbnail, localVideoPath = video.localPath, modifier = Modifier.fillMaxSize())
                // PDF fix ("two play buttons — one blue, one white"): the card itself is
                // the single play affordance now — no second centered play icon on the
                // thumbnail, and no duplicate download badge.
                if (video.isDownloaded) {
                    Icon(Icons.Default.DownloadDone, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp))
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
                // PDF: title scrolls (marquee) while the card is pressed/held so long
                // names are readable; ellipsis the rest of the time.
                // v1.1.18 (Metrolist parity): multiline titles — 2 lines when enabled.
                val titleMaxLines = if (com.trixsearch.hasikit.LocalMultilineTitles.current) 2 else 1
                Text(
                    video.displayTitle(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = titleMaxLines,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = if (cardPressed && titleMaxLines == 1) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier
                )
                // v1.1.17 FIX: a long channel label used to push the length/size
                // out of view — the channel ellipsizes inside weight(1f) now.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (video.sourceLabel.isNotBlank()) Text(
                        video.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (video.duration > 0L) Text(formatTime(video.duration), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    if (video.size > 0L) Text(formatBytes(video.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                // Show download state label and progress bar
                when {
                    // v1.1.5: DB-confirmed downloads win over stale task state — the
                    // "Failed" label is GONE from the main screen entirely (request:
                    // "After completely downloaded a video and watching it, I dont
                    // know why failed is showing in the main screen so make it removed
                    // from there").
                    video.isDownloaded || downloadState == DownloadState.COMPLETED -> {
                        Text("Downloaded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    downloadState == DownloadState.DOWNLOADING -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            // v1.1.5: LinearWavy — now with a clearly visible wave
                            // v1.1.15: "make the curves little smaller" — amplitude 0.35.
                            LinearWavyProgressIndicator(
                                progress = { video.downloadProgress },
                                modifier = Modifier.weight(1f),
                                stroke = 3.dp,
                                amplitude = 0.35f
                            )
                            Text("${(video.downloadProgress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
                        }
                    }
                    downloadState == DownloadState.PAUSED -> {
                        Text("Paused", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        if (video.downloadProgress > 0f && video.downloadProgress < 1f) {
                            LinearWavyProgressIndicator(
                                progress = { video.downloadProgress },
                                modifier = Modifier.fillMaxWidth(),
                                stroke = 3.dp,
                                amplitude = 0.35f
                            )
                        }
                    }
                }
            }
            // Download action area — v1.1.9: while a transfer is RUNNING the single
            // download button is REPLACED by a pause + stop pair right on the card
            // ("the download button should disappear and instead pause and stop
            // buttons should come"). PAUSED shows resume + stop. Everything else
            // keeps the single state-aware icon as before.
            Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                when (downloadState) {
                    DownloadState.DOWNLOADING, DownloadState.QUEUED -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { Haptics.tap(); onPauseDownload?.invoke() }) {
                                Icon(
                                    Icons.Default.Pause,
                                    "Pause",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = { Haptics.tap(); onStopDownload?.invoke() }) {
                                Icon(
                                    Icons.Default.Stop,
                                    "Stop",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    DownloadState.PAUSED -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { Haptics.tap(); onResumeDownload?.invoke() }) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    "Resume",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = { Haptics.tap(); onStopDownload?.invoke() }) {
                                Icon(
                                    Icons.Default.Stop,
                                    "Stop",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    else -> IconButton(onClick = {
                        Haptics.tap()
                        when {
                            // DB-confirmed downloads win over stale task state
                            video.isDownloaded -> showDownloadMenu = true
                            downloadState == DownloadState.COMPLETED -> showDownloadMenu = true
                            else -> onDownloadClick()
                        }
                    }) {
                        Icon(
                            when {
                                video.isDownloaded || downloadState == DownloadState.COMPLETED -> Icons.Default.DownloadDone
                                else -> Icons.Default.Download
                            },
                            "Download",
                            tint = when {
                                video.isDownloaded || downloadState == DownloadState.COMPLETED -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
                // Download control dropdown menu — v1.1.5: PAUSE + STOP while a transfer
                // runs (request: "in the home screen if I am downloadin a vide and
                // then the download button again clicks open pause and delete button,
                // I want pause and stop button"); the DELETE option shows ONLY when
                // the whole video is downloaded ("only when the whole video is
                // downloaded it will show as delete option in Home").
                DropdownMenu(expanded = showDownloadMenu, onDismissRequest = { showDownloadMenu = false }) {
                    when (downloadState) {
                        DownloadState.DOWNLOADING -> {
                            DropdownMenuItem(
                                text = { Text("Pause") },
                                leadingIcon = { Icon(Icons.Default.Pause, null, modifier = Modifier.size(18.dp)) },
                                onClick = { Haptics.tap(); onPauseDownload?.invoke(); showDownloadMenu = false }
                            )
                            DropdownMenuItem(
                                text = { Text("Stop") },
                                leadingIcon = { Icon(Icons.Default.Stop, null, modifier = Modifier.size(18.dp)) },
                                onClick = { Haptics.tap(); onStopDownload?.invoke(); showDownloadMenu = false }
                            )
                        }
                        DownloadState.PAUSED -> {
                            DropdownMenuItem(
                                text = { Text("Resume") },
                                leadingIcon = { Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp)) },
                                onClick = { Haptics.tap(); onResumeDownload?.invoke(); showDownloadMenu = false }
                            )
                            DropdownMenuItem(
                                text = { Text("Stop") },
                                leadingIcon = { Icon(Icons.Default.Stop, null, modifier = Modifier.size(18.dp)) },
                                onClick = { Haptics.tap(); onStopDownload?.invoke(); showDownloadMenu = false }
                            )
                        }
                        else -> {}
                    }
                    // Delete — only for fully downloaded files
                    if (video.isDownloaded || downloadState == DownloadState.COMPLETED) {
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) },
                            onClick = { Haptics.tap(); onDeleteDownload?.invoke(); showDownloadMenu = false }
                        )
                    }
                }
            }
        }
    }

    // Long-press context menu — PDF upgrade: smooth draggable bottom sheet with
    // every action (play, info, रक्षणम् Save For Later, download, share,
    // forward, copy link, save to gallery) and a duration/size header.
    if (showContextMenu) {
        VideoActionsSheet(
            video = video,
            isSaved = isSaved,
            downloadState = downloadState,
            onDismiss = { showContextMenu = false },
            onPlay = onClick,
            onInfo = { onInfo?.invoke() },
            onToggleSaved = { onToggleSaved?.invoke() },
            onDownload = onDownloadClick,
            onPauseDownload = { onPauseDownload?.invoke() },
            onResumeDownload = { onResumeDownload?.invoke() },
            onStopDownload = { onStopDownload?.invoke() },
            onDeleteDownload = { onDeleteDownload?.invoke() },
            onForward = { onForward?.invoke() },
            onSaveToGallery = { onSaveToGallery?.invoke() }
        )
    }
}

// W11 fix: MediaMetadataRetriever frame extraction moved OFF the main thread (was
// synchronous inside remember{} during composition → jank) with a small LRU cache.
private object ThumbnailFrameCache {
    val lru = object : android.util.LruCache<String, android.graphics.Bitmap>(32) {}
}

@Composable
fun VideoThumbnail(url: String?, localVideoPath: String? = null, modifier: Modifier = Modifier) {
    // TDLib returns raw file paths — prefix with file:// for Coil
    val pathModel = remember(url, localVideoPath) {
        when {
            !url.isNullOrBlank() -> when {
                url.startsWith("file://") || url.startsWith("content://") || url.startsWith("http") -> url
                url.startsWith("/") -> "file://$url"
                else -> url
            }
            else -> null
        }
    }
    // No Telegram thumbnail — generate a frame from the local video file asynchronously
    // v1.1.16: captured BEFORE produceState — its body is not composable.
    val thumbCtx = androidx.compose.ui.platform.LocalContext.current
    val fallbackFrame by produceState<android.graphics.Bitmap?>(
        initialValue = null,
        url, localVideoPath
    ) {
        if (!pathModel.isNullOrBlank() || localVideoPath.isNullOrBlank()) return@produceState
        value = withContext(Dispatchers.IO) {
            // v1.1.16: content:// URIs (Library → Local imports) open through the
            // resolver — setDataSource(context, uri) — exactly like VLC's device
            // videos; file paths keep the direct route. Same LRU either way.
            val isContent = localVideoPath.startsWith("content://")
            val cacheKey = if (isContent) localVideoPath
                else localVideoPath.removePrefix("file://")
            ThumbnailFrameCache.lru.get(cacheKey)?.let { return@withContext it }
            try {
                val retriever = MediaMetadataRetriever()
                try {
                    if (isContent) {
                        retriever.setDataSource(thumbCtx, android.net.Uri.parse(localVideoPath))
                    } else {
                        retriever.setDataSource(
                            if (localVideoPath.startsWith("file://")) localVideoPath.removePrefix("file://")
                            else localVideoPath
                        )
                    }
                    val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    val durationMs = durationStr?.toLongOrNull() ?: 0L
                    val frameTimeUs = (durationMs * 0.1 * 1000).toLong().coerceAtLeast(0L)
                    val frame = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (frame != null) ThumbnailFrameCache.lru.put(cacheKey, frame)
                    frame
                } finally {
                    retriever.release()
                }
            } catch (e: Exception) {
                null
            }
        }
    }
    val model = pathModel ?: fallbackFrame
    SubcomposeAsyncImage(
        model = model,
        contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(0.dp)),
        contentScale = ContentScale.Crop,
        loading = {
            // PDF: skeleton loader + spinner while the thumbnail downloads
            Box(modifier = Modifier.fillMaxSize()) {
                ShimmerBox(modifier = Modifier.fillMaxSize())
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CurvyLoader(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        error = {
            // Hasikit Fallback Thumbnail — shimmer + brand mark instead of a blank card
            Box(modifier = Modifier.fillMaxSize()) {
                ShimmerBox(modifier = Modifier.fillMaxSize())
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Default.PlayCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(4.dp))
                        Text("Hasikit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    )
}

// P2 dedup: delegate to the shared Formatters object (was duplicated in Home+Library+Player)
private fun formatBytes(bytes: Long): String = com.trixsearch.hasikit.util.Formatters.formatBytes(bytes)
private fun formatTime(ms: Long): String = com.trixsearch.hasikit.util.Formatters.formatTime(ms)


/**
 * v1.1.16 — the Samuh folder row on Home (list view): poster + count + total
 * size + badges; long-press opens the Download-all / file-list popup.
 */
@Composable
private fun FolderRowWithMenu(
    folder: MediaGrouping.Entry.Folder<Video>,
    onOpen: () -> Unit,
    onLongPress: () -> Unit
) {
    SamuhFolderRow(
        displayName = folder.displayTitle,
        fileCount = folder.fileCount,
        kind = folder.kind,
        totalSizeText = if (folder.totalSize > 0) Formatters.formatBytes(folder.totalSize) else null,
        badges = folder.badges,
        imdbUrl = folder.imdbUrl,
        thumbnailUrl = (folder.posterItem as? Video)?.thumbnail,
        onClick = onOpen,
        onLongClick = onLongPress
    )
}


// ── P1 visual: hero/featured rail ─────────────────────────────────────────────
// Full-width 16:9 banner using the newest feed item, gradient scrim, title and
// metadata overlay, one-tap play (Netflix-style featured rail).
@Composable
private fun HeroCard(video: Video, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(200.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
    ) {
        VideoThumbnail(
            url = video.thumbnail,
            localVideoPath = video.localPath,
            modifier = Modifier.fillMaxSize()
        )
        // Bottom gradient scrim + text overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            Text(
                video.displayTitle(),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            // v1.1.17 FIX: same overlap guard as the list card — channel label
            // ellipsizes in the leftover width, length/size never clipped again.
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (video.sourceLabel.isNotBlank()) Text(
                    video.sourceLabel,
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (video.duration > 0L) Text(formatTime(video.duration), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                if (video.size > 0L) Text(formatBytes(video.size), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
        Icon(
            Icons.Default.PlayCircle,
            null,
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.align(Alignment.Center).size(52.dp)
        )
    }
}

// ─── Preview Helpers ────────────────────────────────────────────────────────

private fun previewVideo(
    id: String = "1",
    title: String = "Sample Movie 1080p BluRay",
    isDownloaded: Boolean = false,
    downloadProgress: Float = 0f,
    sourceLabel: String = "Hasikit"
) = Video(
    id = id,
    title = title,
    thumbnail = null,
    videoUrl = "",
    duration = 5_820_000L,
    size = 1_572_864_000L,
    isDownloaded = isDownloaded,
    downloadProgress = downloadProgress,
    sourceLabel = sourceLabel
)

private fun previewProgress(videoId: String = "1", pct: Float = 0.4f) = WatchProgress(
    videoId = videoId,
    lastPosition = (5_820_000L * pct).toLong(),
    duration = 5_820_000L,
    lastWatchedAt = System.currentTimeMillis()
)

// ─── Card Previews ───────────────────────────────────────────────────────────

@Preview(name = "HorizontalVideoCard", showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun PreviewHorizontalVideoCard() {
    HasikitTheme {
        Column {
            HorizontalVideoCard(video = previewVideo(), onClick = {}, onDownloadClick = {})
            HorizontalVideoCard(video = previewVideo(id = "2", title = "Another Great Film", isDownloaded = true), onClick = {}, onDownloadClick = {})
            HorizontalVideoCard(video = previewVideo(id = "3", title = "Downloading Now…", downloadProgress = 0.6f), onClick = {}, onDownloadClick = {})
        }
    }
}

@Preview(name = "ContinueWatchingCard", showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun PreviewContinueWatchingCard() {
    HasikitTheme {
        LazyRow(contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(listOf(
                previewVideo(id = "1", title = "Inception") to previewProgress("1", 0.3f),
                previewVideo(id = "2", title = "Interstellar") to previewProgress("2", 0.75f)
            )) { (video, progress) ->
                ContinueWatchingCard(video, progress, onClick = {})
            }
        }
    }
}

@Preview(name = "RecentCard", showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun PreviewRecentCard() {
    HasikitTheme {
        LazyRow(contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(listOf(
                previewVideo(id = "1", title = "The Dark Knight"),
                previewVideo(id = "2", title = "Avengers: Endgame")
            )) { video ->
                RecentCard(video, onClick = {})
            }
        }
    }
}

@Preview(name = "DownloadedCard", showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun PreviewDownloadedCard() {
    HasikitTheme {
        LazyRow(contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(listOf(
                previewVideo(id = "1", title = "Saved Movie", isDownloaded = true),
                previewVideo(id = "2", title = "Offline Film", isDownloaded = true)
            )) { video ->
                DownloadedCard(video, onClick = {})
            }
        }
    }
}

// ─── Full Home Content Preview ───────────────────────────────────────────────

@Preview(name = "Home Content – Dark", showBackground = true, backgroundColor = 0xFF000000, widthDp = 400, heightDp = 800)
@Composable
private fun PreviewHomeContent() {
    HasikitTheme {
        val sampleVideos = (1..6).map {
            previewVideo(id = "$it", title = "Movie Title $it", sourceLabel = "Channel $it",
                isDownloaded = it % 3 == 0, downloadProgress = if (it % 4 == 0) 0.5f else 0f)
        }
        val continueWatching = sampleVideos.take(2).map { it to previewProgress(it.id) }
        val recentlyAdded = sampleVideos.take(4)
        val downloadedVideos = sampleVideos.filter { it.isDownloaded }

        LazyColumn(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item { SectionHeader(t("section_continue")) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(continueWatching) { (video, progress) -> ContinueWatchingCard(video, progress, onClick = {}) }
                }
            }
            item { SectionHeader(t("section_recent")) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recentlyAdded) { video -> RecentCard(video, onClick = {}) }
                }
            }
            item { SectionHeader(t("section_downloads")) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(downloadedVideos) { video -> DownloadedCard(video, onClick = {}) }
                }
            }
            item { SectionHeader(t("section_all")) }
            items(sampleVideos) { video ->
                HorizontalVideoCard(video = video, onClick = {}, onDownloadClick = {})
            }
        }
    }
}
