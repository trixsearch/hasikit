package com.trixsearch.hasikit.ui.screens.home

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.navigation.NavController
import coil.compose.SubcomposeAsyncImage
import com.trixsearch.hasikit.domain.model.DownloadState
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.domain.model.WatchProgress
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.ui.components.FastScrollerBox
import com.trixsearch.hasikit.ui.components.FeedSkeletonLoader
import com.trixsearch.hasikit.ui.navigation.Screen
import com.trixsearch.hasikit.ui.theme.HasikitTheme

@Composable
private fun LazyListState.OnNearBottom(threshold: Int, onNearBottom: () -> Unit) {
    val shouldLoad = remember {
        derivedStateOf {
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = layoutInfo.totalItemsCount
            // Infinite Scroll Prefetch Threshold — fetch next page when this many items remain
            total > 0 && lastVisible >= total - threshold
        }
    }
    LaunchedEffect(shouldLoad.value) {
        if (shouldLoad.value) onNearBottom()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val videos by viewModel.videos.collectAsState()
    val continueWatching by viewModel.continueWatching.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    val error by viewModel.error.collectAsState()
    val noAccessMessage by viewModel.noAccessMessage.collectAsState()
    val availableSources by viewModel.availableSources.collectAsState()
    val selectedSourceFilter by viewModel.selectedSourceFilter.collectAsState()
    // Smart Search V4: collect parsed intent to show chips (year, language, quality)
    val searchIntent by viewModel.searchIntent.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val isSearching by viewModel.isSearching.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    // Collect favorite and watch-later ID sets for long-press menu state
    val favoriteIds by viewModel.favoriteIds.collectAsState()
    val watchLaterIds by viewModel.watchLaterIds.collectAsState()

    // Search isolation: suppress infinite-scroll prefetch while a search query is active.
    // loadMore() appends to _sourcePages which would bleed feed content into search results.
    listState.OnNearBottom(threshold = viewModel.prefetchThreshold) {
        if (searchQuery.isBlank()) viewModel.loadMore()
    }

    // Search debounce is handled in HomeViewModel.searchTelegram (300ms + Job cancellation)
    // LaunchedEffect fires on each query change; ViewModel cancels the previous job automatically
    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) viewModel.clearSearch()
        else viewModel.searchTelegram(searchQuery)
    }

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

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.surface,
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                            )
                        )
                    )
                    // Status Bar Top Padding — windowInsetsPadding handles the status bar height automatically
                    .windowInsetsPadding(WindowInsets.statusBars)
                    // Title Top Padding — set to 4.dp top to keep title close to status bar
                    // Scaffold Top Padding — controlled here; adjust vertical value to change spacing
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PlayCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Hasikit", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, letterSpacing = 0.5.sp)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search videos…", style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Clear, "Clear", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
                )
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
                // Channel filter chips — only shown when multiple sources are available
                if (availableSources.size > 1) {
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
                        availableSources.forEach { source ->
                            FilterChip(
                                selected = selectedSourceFilter == source.displayName,
                                onClick = { viewModel.setSourceFilter(source.displayName) },
                                label = { Text(source.displayName, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isLoading && videos.isNotEmpty(),
            onRefresh = { viewModel.refresh() },
            modifier = Modifier.padding(padding).fillMaxSize()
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
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text("Loading content…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    return@LazyColumn
                }

                // No access state
                if (noAccessMessage != null && videos.isEmpty() && !isLoading) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(noAccessMessage!!, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
                    item { SectionHeader("Results for \"$searchQuery\"") }
                    if (isSearching) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.height(8.dp))
                                    Text("Searching Telegram…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    } else if (displayVideos.isEmpty()) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.SearchOff, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("No videos found for \"$searchQuery\"", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        "Try checking spelling, changing filters, or different keywords",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 32.dp)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Button(onClick = { navController.navigate(Screen.RequestContent.route) }) {
                                        Icon(Icons.Default.MovieFilter, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Request Content")
                                    }
                                }
                            }
                        }
                    } else {
                        items(displayVideos, key = { "search_${it.id}" }) { video ->
                            val dlTask = viewModel.downloadTasks.collectAsState().value[video.id]
                            HorizontalVideoCard(
                                video = video,
                                onClick = { navController.navigate(Screen.Player.createRoute(video.id)) },
                                onDownloadClick = { if (!video.isDownloaded) viewModel.startDownload(video) },
                                onPauseDownload = { viewModel.pauseDownload(video.id) },
                                onResumeDownload = { viewModel.resumeDownload(video.id) },
                                onDeleteDownload = { viewModel.deleteDownload(video.id) },
                                downloadState = dlTask?.state,
                                // Long-press menu: favorites and watch later
                                isFavorite = video.id in favoriteIds,
                                isWatchLater = video.id in watchLaterIds,
                                onAddFavorite = { viewModel.addFavorite(video) },
                                onRemoveFavorite = { viewModel.removeFavorite(video.id) },
                                onAddWatchLater = { viewModel.addWatchLater(video) },
                                onRemoveWatchLater = { viewModel.removeWatchLater(video.id) }
                            )
                        }
                    }
                    return@LazyColumn
                }

                // P1 visual: hero/featured rail with gradient scrim (top feed item)
                if (searchQuery.isBlank() && heroVideo != null) {
                    item { HeroCard(heroVideo) { navController.navigate(Screen.Player.createRoute(heroVideo.id)) } }
                }

                // Continue Watching
                if (continueWatching.isNotEmpty()) {
                    item { SectionHeader("Continue Watching") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(continueWatching, key = { "cw_${it.first.id}" }) { (video, progress) ->
                                ContinueWatchingCard(video, progress) { navController.navigate(Screen.Player.createRoute(video.id)) }
                            }
                        }
                    }
                }

                // Recently Added
                if (recentlyAdded.isNotEmpty()) {
                    item { SectionHeader("Recently Added") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(recentlyAdded, key = { "recent_${it.id}" }) { video ->
                                RecentCard(video) { navController.navigate(Screen.Player.createRoute(video.id)) }
                            }
                        }
                    }
                }

                // Downloads
                if (downloadedVideos.isNotEmpty()) {
                    item { SectionHeader("Downloads") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(downloadedVideos, key = { "dl_${it.id}" }) { video ->
                                DownloadedCard(video) { navController.navigate(Screen.Player.createRoute(video.id)) }
                            }
                        }
                    }
                }

                // All Videos
                item { SectionHeader("All Videos") }
                items(videos, key = { "all_${it.id}" }) { video ->
                    // Pass download state and controls to all-videos cards
                    // W11 fix: keyed selector flow instead of whole-map collectAsState per item
                    val dlTask by viewModel.downloadTaskFlow(video.id).collectAsState(initial = null)
                    HorizontalVideoCard(
                        video = video,
                        onClick = { navController.navigate(Screen.Player.createRoute(video.id)) },
                        onDownloadClick = { if (!video.isDownloaded) viewModel.startDownload(video) },
                        onPauseDownload = { viewModel.pauseDownload(video.id) },
                        onResumeDownload = { viewModel.resumeDownload(video.id) },
                        onDeleteDownload = { viewModel.deleteDownload(video.id) },
                        downloadState = dlTask?.state,
                        // Long-press menu: favorites and watch later
                        isFavorite = video.id in favoriteIds,
                        isWatchLater = video.id in watchLaterIds,
                        onAddFavorite = { viewModel.addFavorite(video) },
                        onRemoveFavorite = { viewModel.removeFavorite(video.id) },
                        onAddWatchLater = { viewModel.addWatchLater(video) },
                        onRemoveWatchLater = { viewModel.removeWatchLater(video.id) }
                    )
                }

                // Bottom loader — shown while fetching next page, removed when complete
                if (isLoadingMore) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Loading more videos…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

// P1 visual: 16:9 card system (160x90) — W11 fix: infinite marquee dropped (truncate
// with ellipsis instead; only the full-screen player title keeps a marquee).
@Composable
fun RecentCard(video: Video, onClick: () -> Unit) {
    Card(modifier = Modifier.width(160.dp).clickable { onClick() }, shape = RoundedCornerShape(12.dp), elevation = CardDefaults.cardElevation(3.dp)) {
        Box {
            // Pass localPath for video frame fallback when Telegram thumbnail is absent
            VideoThumbnail(url = video.thumbnail, localVideoPath = video.localPath, modifier = Modifier.fillMaxWidth().height(90.dp))
            Box(modifier = Modifier.fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            Text(
                video.title,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
            )
        }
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
            Text(
                video.title,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, end = 6.dp, bottom = 10.dp)
            )
            // P2 Continue Watching enrichment: minutes-left label
            Text(
                com.trixsearch.hasikit.util.Formatters.formatTimeRemaining(progress.lastPosition, progress.duration),
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 11.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 10.dp)
            )
            // W12 fix: theme color instead of hardcoded Color.Red
            LinearProgressIndicator(progress = { percent }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp), color = MaterialTheme.colorScheme.primary, trackColor = Color.Gray.copy(alpha = 0.4f))
        }
    }
}

@Composable
fun DownloadedCard(video: Video, onClick: () -> Unit) {
    Card(modifier = Modifier.width(150.dp).clickable { onClick() }, shape = RoundedCornerShape(12.dp), elevation = CardDefaults.cardElevation(3.dp)) {
        Box {
            VideoThumbnail(url = video.thumbnail, localVideoPath = video.localPath, modifier = Modifier.fillMaxWidth().height(84.dp))
            Box(modifier = Modifier.fillMaxWidth().height(84.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            // W12 fix: theme color instead of hardcoded 0xFF1DB954; 11sp min text
            Surface(modifier = Modifier.align(Alignment.TopEnd).padding(5.dp), shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)) {
                Row(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.DownloadDone, null, tint = Color.White, modifier = Modifier.size(10.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("Saved", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                video.title,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
            )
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
    // Current download state for showing correct label/actions
    downloadState: DownloadState? = null,
    // Long-press menu callbacks
    onAddFavorite: (() -> Unit)? = null,
    onRemoveFavorite: (() -> Unit)? = null,
    onAddWatchLater: (() -> Unit)? = null,
    onRemoveWatchLater: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    isWatchLater: Boolean = false
) {
    val context = LocalContext.current
    var showDownloadMenu by remember { mutableStateOf(false) }
    // Long-press context menu state
    var showContextMenu by remember { mutableStateOf(false) }
    // View Info dialog state — replaces the previous toast
    var showInfoDialog by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            // Long-press opens context menu; single tap plays/downloads
            .combinedClickable(
                // W7 fix: TDLib offset-download streaming plays documents too — the old
                // "download first" gate is gone.
                onClick = { onClick() },
                onLongClick = { showContextMenu = true }
            ),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(modifier = Modifier.height(82.dp)) {
            Box(modifier = Modifier.width(136.dp)) {
                // Pass localPath for video frame fallback when Telegram thumbnail is absent
                VideoThumbnail(url = video.thumbnail, localVideoPath = video.localPath, modifier = Modifier.fillMaxSize())
                // Streamability overlay — only show play icon for streamable videos
                if (video.isStreamable) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.PlayCircle, null, tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(28.dp))
                    }
                }
                if (video.isDownloaded) {
                    Icon(Icons.Default.DownloadDone, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp))
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
                // W11 fix: infinite marquee dropped — ellipsis instead
                Text(
                    video.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (video.sourceLabel.isNotBlank()) Text(video.sourceLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                    if (video.duration > 0L) Text(formatTime(video.duration), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (video.size > 0L) Text(formatBytes(video.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Show download state label and progress bar
                when (downloadState) {
                    DownloadState.DOWNLOADING -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(progress = { video.downloadProgress }, modifier = Modifier.weight(1f).height(2.dp))
                            Text("${(video.downloadProgress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
                        }
                    }
                    DownloadState.PAUSED -> {
                        Text("Paused", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DownloadState.COMPLETED -> {
                        Text("Downloaded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    DownloadState.FAILED -> {
                        Text("Failed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    else -> {
                        if (video.downloadProgress > 0f && video.downloadProgress < 1f) {
                            LinearProgressIndicator(progress = { video.downloadProgress }, modifier = Modifier.fillMaxWidth().height(2.dp))
                        }
                    }
                }
            }
            // Download action button — shows menu when download is active/paused/completed
            Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                IconButton(onClick = {
                    when (downloadState) {
                        DownloadState.DOWNLOADING, DownloadState.PAUSED, DownloadState.COMPLETED -> showDownloadMenu = true
                        else -> onDownloadClick()
                    }
                }) {
                    Icon(
                        when (downloadState) {
                            DownloadState.COMPLETED -> Icons.Default.DownloadDone
                            DownloadState.DOWNLOADING -> Icons.Default.Downloading
                            DownloadState.PAUSED -> Icons.Default.PauseCircle
                            DownloadState.FAILED -> Icons.Default.ErrorOutline
                            else -> if (video.isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download
                        },
                        "Download",
                        tint = when (downloadState) {
                            DownloadState.COMPLETED -> MaterialTheme.colorScheme.primary
                            DownloadState.FAILED -> MaterialTheme.colorScheme.error
                            else -> if (video.isDownloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
                // Download control dropdown menu — pause, resume, delete
                DropdownMenu(expanded = showDownloadMenu, onDismissRequest = { showDownloadMenu = false }) {
                    when (downloadState) {
                        DownloadState.DOWNLOADING -> {
                            DropdownMenuItem(
                                text = { Text("Pause") },
                                leadingIcon = { Icon(Icons.Default.Pause, null, modifier = Modifier.size(18.dp)) },
                                onClick = { onPauseDownload?.invoke(); showDownloadMenu = false }
                            )
                        }
                        DownloadState.PAUSED -> {
                            DropdownMenuItem(
                                text = { Text("Resume") },
                                leadingIcon = { Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp)) },
                                onClick = { onResumeDownload?.invoke(); showDownloadMenu = false }
                            )
                        }
                        else -> {}
                    }
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) },
                        onClick = { onDeleteDownload?.invoke(); showDownloadMenu = false }
                    )
                }
            }
        }
    }

    // Long-press context menu — View Info, Favorites, Watch Later, Download, Share, Share Telegram Link, Cancel
    if (showContextMenu) {
        AlertDialog(
            onDismissRequest = { showContextMenu = false },
            title = {
                Text(
                    video.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column {
                    // ▶ Play
                    DropdownMenuItem(
                        text = { Text("Play") },
                        leadingIcon = { Icon(Icons.Default.PlayCircle, null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            showContextMenu = false
                            onClick()
                        }
                    )
                    HorizontalDivider()
                    // ℹ View Info — opens a proper dialog instead of a toast
                    DropdownMenuItem(
                        text = { Text("View Info") },
                        leadingIcon = { Icon(Icons.Default.Info, null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            showContextMenu = false
                            showInfoDialog = true
                        }
                    )
                    HorizontalDivider()
                    // ❤ Favorites toggle
                    DropdownMenuItem(
                        text = { Text(if (isFavorite) "Remove from Favorites" else "Add to Favorites") },
                        leadingIcon = {
                            Icon(
                                if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                null,
                                modifier = Modifier.size(20.dp),
                                tint = if (isFavorite) Color.Red else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = {
                            showContextMenu = false
                            if (isFavorite) onRemoveFavorite?.invoke() else onAddFavorite?.invoke()
                        }
                    )
                    HorizontalDivider()
                    // ⏰ Watch Later toggle
                    DropdownMenuItem(
                        text = { Text(if (isWatchLater) "Remove from Watch Later" else "Add to Watch Later") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.WatchLater,
                                null,
                                modifier = Modifier.size(20.dp),
                                tint = if (isWatchLater) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = {
                            showContextMenu = false
                            if (isWatchLater) onRemoveWatchLater?.invoke() else onAddWatchLater?.invoke()
                        }
                    )
                    HorizontalDivider()
                    // ⬇ Download actions based on current state
                    when (downloadState) {
                        DownloadState.DOWNLOADING -> DropdownMenuItem(
                            text = { Text("Pause Download") },
                            leadingIcon = { Icon(Icons.Default.PauseCircle, null, modifier = Modifier.size(20.dp)) },
                            onClick = { showContextMenu = false; onPauseDownload?.invoke() }
                        )
                        DownloadState.PAUSED -> DropdownMenuItem(
                            text = { Text("Resume Download") },
                            leadingIcon = { Icon(Icons.Default.PlayCircle, null, modifier = Modifier.size(20.dp)) },
                            onClick = { showContextMenu = false; onResumeDownload?.invoke() }
                        )
                        DownloadState.COMPLETED -> DropdownMenuItem(
                            text = { Text("Delete Download", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp)) },
                            onClick = { showContextMenu = false; onDeleteDownload?.invoke() }
                        )
                        else -> if (!video.isDownloaded) DropdownMenuItem(
                            text = { Text("Download") },
                            leadingIcon = { Icon(Icons.Default.Download, null, modifier = Modifier.size(20.dp)) },
                            onClick = { showContextMenu = false; onDownloadClick() }
                        )
                    }
                    HorizontalDivider()
                    // 📤 Share — share actual file if downloaded, else Telegram link, else title text
                    DropdownMenuItem(
                        text = { Text("Share") },
                        leadingIcon = { Icon(Icons.Default.Share, null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            showContextMenu = false
                            android.util.Log.d("HomeScreen", "[SHARE] videoId=${video.id} isDownloaded=${video.isDownloaded} localPath=${video.localPath} telegramLink=${video.telegramLink}")
                            val shareIntent = if (video.isDownloaded && !video.localPath.isNullOrBlank()) {
                                // Share actual video file via FileProvider
                                try {
                                    val file = java.io.File(video.localPath)
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file
                                    )
                                    android.util.Log.d("HomeScreen", "[SHARE] sharing file uri=$uri")
                                    android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "video/*"
                                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                        putExtra(android.content.Intent.EXTRA_SUBJECT, video.title)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                } catch (e: Exception) {
                                    android.util.Log.e("HomeScreen", "[SHARE] FileProvider failed, falling back to link", e)
                                    // Fallback to link share if FileProvider fails
                                    android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, video.telegramLink ?: video.title)
                                    }
                                }
                            } else if (!video.telegramLink.isNullOrBlank()) {
                                // Share Telegram link
                                android.util.Log.d("HomeScreen", "[SHARE] sharing telegram link=${video.telegramLink}")
                                android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, "${video.title}\n${video.telegramLink}")
                                }
                            } else {
                                // Fallback: share title + channel
                                android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, "${video.title} — ${video.sourceLabel} — shared from Hasikit")
                                }
                            }
                            context.startActivity(android.content.Intent.createChooser(shareIntent, "Share via"))
                        }
                    )
                    // 🔗 Copy Telegram Link
                    if (!video.telegramLink.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { Text("Copy Telegram Link") },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(20.dp)) },
                            onClick = {
                                showContextMenu = false
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Telegram Link", video.telegramLink))
                                android.util.Log.d("HomeScreen", "[SHARE] copied telegram link=${video.telegramLink}")
                                android.widget.Toast.makeText(context, "Link copied", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showContextMenu = false }) { Text("Cancel") }
            }
        )
    }
    // View Info dialog — shows full video metadata, stays open until user dismisses
    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            icon = { Icon(Icons.Default.Info, null) },
            title = {
                Text(
                    video.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    @Composable
                    fun InfoRow(label: String, value: String) {
                        if (value.isBlank()) return
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(100.dp))
                            Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        }
                    }
                    InfoRow("Channel", video.sourceLabel)
                    InfoRow("Size", if (video.size > 0) formatBytes(video.size) else "—")
                    InfoRow("Duration", if (video.duration > 0) formatTime(video.duration) else "—")
                    InfoRow("Streamable", if (video.isStreamable) "Yes" else "No")
                    InfoRow("Downloaded", if (video.isDownloaded) "Yes" else "No")
                    if (!video.localPath.isNullOrBlank()) InfoRow("Local Path", video.localPath)
                    if (!video.telegramLink.isNullOrBlank()) InfoRow("Telegram", video.telegramLink)
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showInfoDialog = false }) { Text("Close") }
            }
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
    val fallbackFrame by produceState<android.graphics.Bitmap?>(
        initialValue = null,
        url, localVideoPath
    ) {
        if (!pathModel.isNullOrBlank() || localVideoPath.isNullOrBlank()) return@produceState
        value = withContext(Dispatchers.IO) {
            val path = if (localVideoPath.startsWith("file://")) localVideoPath.removePrefix("file://") else localVideoPath
            ThumbnailFrameCache.lru.get(path)?.let { return@withContext it }
            try {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(path)
                    val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    val durationMs = durationStr?.toLongOrNull() ?: 0L
                    val frameTimeUs = (durationMs * 0.1 * 1000).toLong().coerceAtLeast(0L)
                    val frame = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (frame != null) ThumbnailFrameCache.lru.put(path, frame)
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
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        },
        error = {
            // Hasikit Fallback Thumbnail — show Hasikit logo instead of blank black card
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Default.PlayCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(4.dp))
                    Text("Hasikit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        }
    )
}

// P2 dedup: delegate to the shared Formatters object (was duplicated in Home+Library+Player)
private fun formatBytes(bytes: Long): String = com.trixsearch.hasikit.util.Formatters.formatBytes(bytes)
private fun formatTime(ms: Long): String = com.trixsearch.hasikit.util.Formatters.formatTime(ms)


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
                video.title,
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (video.sourceLabel.isNotBlank()) Text(video.sourceLabel, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                if (video.duration > 0L) Text(formatTime(video.duration), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                if (video.size > 0L) Text(formatBytes(video.size), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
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
            item { SectionHeader("Continue Watching") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(continueWatching) { (video, progress) -> ContinueWatchingCard(video, progress, onClick = {}) }
                }
            }
            item { SectionHeader("Recently Added") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recentlyAdded) { video -> RecentCard(video, onClick = {}) }
                }
            }
            item { SectionHeader("Downloads") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(downloadedVideos) { video -> DownloadedCard(video, onClick = {}) }
                }
            }
            item { SectionHeader("All Videos") }
            items(sampleVideos) { video ->
                HorizontalVideoCard(video = video, onClick = {}, onDownloadClick = {})
            }
        }
    }
}
