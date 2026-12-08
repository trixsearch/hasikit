package com.trixsearch.hasikit.ui.screens.library

import android.util.Log
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.trixsearch.hasikit.domain.model.DownloadState
import com.trixsearch.hasikit.domain.model.DownloadTask
import com.trixsearch.hasikit.util.t
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.domain.model.WatchProgress
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.download.HasikitDownloadManager
import com.trixsearch.hasikit.ui.components.FastScrollerBox
import com.trixsearch.hasikit.ui.components.LinearWavyProgressIndicator
import com.trixsearch.hasikit.ui.navigation.Screen
import com.trixsearch.hasikit.ui.screens.home.HomeViewModel
import com.trixsearch.hasikit.ui.screens.home.VideoActionsSheet
import com.trixsearch.hasikit.ui.screens.home.ForwardPickerDialog
import com.trixsearch.hasikit.ui.screens.home.VideoInfoDialog
import com.trixsearch.hasikit.ui.screens.home.saveVideoToGallery
import com.trixsearch.hasikit.ui.screens.home.shareVideo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "LibraryScreen"

// Library sort options
enum class LibrarySortOrder(val label: String) {
    // v1.1.2 default: season/episode-aware natural order — downloading "e02" before
    // "e01" still lists e01 first; the user only changes it by picking another sort.
    SERIES_ORDER("Series (S/E) Order"),
    NAME_AZ("Name A\u2013Z"),
    NAME_ZA("Name Z\u2013A"),
    NEWEST_FIRST("Newest First"),
    OLDEST_FIRST("Oldest First"),
    LARGEST_SIZE("Largest Size"),
    SMALLEST_SIZE("Smallest Size"),
    LONGEST_DURATION("Longest Duration"),
    SHORTEST_DURATION("Shortest Duration"),
    CHANNEL_NAME("Channel Name"),
    DOWNLOADED("Downloaded"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused")
}

data class LibraryItem(
    val video: Video,
    val task: DownloadTask?,
    val watchProgress: WatchProgress?
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val repository: VideoRepository,
    private val downloadManager: HasikitDownloadManager,
    // v1.1.4: long-press menu parity with Home — info-above-file + forward need the
    // channel repository (request: "When I hold a video in home I see too much
    // options, but I don't see the same in library").
    private val channelRepository: com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository
) : ViewModel() {

    val downloadedItems: StateFlow<List<LibraryItem>> =
        combine(
            repository.getDownloadedVideos(),
            downloadManager.downloadTasks,
            repository.getAllWatchProgress()
        ) { videos, tasks, progressList ->
            val progressMap = progressList.associateBy { it.videoId }
            videos.map { video ->
                LibraryItem(
                    video = video,
                    task = tasks[video.id],
                    watchProgress = progressMap[video.id]
                )
            }.also { Log.d(TAG, "downloadedItems updated: ${it.size} items") }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeDownloads: StateFlow<List<LibraryItem>> =
        combine(
            repository.getAllVideos(),
            downloadManager.downloadTasks
        ) { videos, tasks ->
            tasks.values
                // v1.1.2: QUEUED included — sequential mode parks waiting downloads here
                .filter { it.state == DownloadState.DOWNLOADING || it.state == DownloadState.PAUSED || it.state == DownloadState.QUEUED }
                .mapNotNull { task ->
                    videos.find { it.id == task.videoId }?.let { video ->
                        LibraryItem(video = video, task = task, watchProgress = null)
                    }
                }.also { Log.d(TAG, "activeDownloads updated: ${it.size} items") }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Bug fix #11: Expose favorites from Room so Library screen can display them
    val favorites: StateFlow<List<com.trixsearch.hasikit.data.local.entities.FavoriteEntity>> =
        repository.getAllFavorites()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Bug fix #11: Expose watch later from Room so Library screen can display them
    val watchLater: StateFlow<List<com.trixsearch.hasikit.data.local.entities.WatchLaterEntity>> =
        repository.getAllWatchLater()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Bug fix #11: Expose watch history from Room so Library screen can display them
    val watchHistory: StateFlow<List<com.trixsearch.hasikit.data.local.entities.WatchHistoryEntity>> =
        repository.getAllWatchHistory()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun removeFavorite(videoId: String) {
        viewModelScope.launch { repository.removeFavorite(videoId) }
    }

    // v1.1.4: long-press menu parity with Home — add favorite / watch later
    fun addFavorite(video: Video) {
        viewModelScope.launch {
            repository.addFavorite(
                com.trixsearch.hasikit.data.local.entities.FavoriteEntity(
                    videoId = video.id, title = video.title, thumbnail = video.thumbnail,
                    source = video.sourceLabel, addedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun addWatchLater(video: Video) {
        viewModelScope.launch {
            repository.addToWatchLater(
                com.trixsearch.hasikit.data.local.entities.WatchLaterEntity(
                    videoId = video.id, title = video.title, thumbnail = video.thumbnail,
                    source = video.sourceLabel, addedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun removeFromWatchLater(videoId: String) {
        viewModelScope.launch { repository.removeFromWatchLater(videoId) }
    }

    fun removeFromHistory(videoId: String) {
        viewModelScope.launch { repository.removeFromWatchHistory(videoId) }
    }

    fun deleteDownload(videoId: String) {
        Log.d(TAG, "deleteDownload videoId=$videoId")
        downloadManager.deleteDownload(videoId)
    }

    // v1.1.5: STOP an in-flight download from the Library rows (request: "the same
    // pause and stop button should show in library too") — cancels worker + transfer.
    fun stopDownload(videoId: String) {
        Log.d(TAG, "stopDownload videoId=$videoId")
        downloadManager.stopDownload(videoId)
    }

    fun retryDownload(video: Video) {
        Log.d(TAG, "retryDownload videoId=${video.id}")
        downloadManager.retryDownload(video)
    }

    fun pauseDownload(videoId: String) {
        Log.d(TAG, "pauseDownload videoId=$videoId")
        downloadManager.pauseDownload(videoId)
    }

    fun resumeDownload(video: Video) {
        Log.d(TAG, "resumeDownload videoId=${video.id}")
        downloadManager.resumeDownload(video)
    }

    // ── v1.1.4: long-press menu parity with Home ────────────────────────────────

    /** Info-above-file state for the long-press sheet's "View Info" action. */
    private val _videoInfo = androidx.compose.runtime.mutableStateOf<HomeViewModel.ChannelInfo?>(null)
    val videoInfo: androidx.compose.runtime.State<HomeViewModel.ChannelInfo?> = _videoInfo
    private val _videoInfoLoading = androidx.compose.runtime.mutableStateOf(false)
    val videoInfoLoading: androidx.compose.runtime.State<Boolean> = _videoInfoLoading

    fun loadVideoInfo(video: Video) {
        // Eagerly-attached info from the feed — no API hit
        if (!video.infoText.isNullOrBlank()) {
            _videoInfo.value = HomeViewModel.ChannelInfo(video.infoText, video.infoUrl)
            return
        }
        val parts = video.id.split("_")
        if (parts.size != 2) {
            _videoInfo.value = HomeViewModel.ChannelInfo(video.caption.ifBlank { video.title }, video.infoUrl)
            return
        }
        val channelId = parts[0].toLongOrNull() ?: return
        val messageId = parts[1].toLongOrNull() ?: return
        _videoInfoLoading.value = true
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val fetched = channelRepository.fetchInfoAbove(channelId, messageId).getOrNull()
            if (fetched != null && fetched.text.isNotBlank()) {
                runCatching {
                    repository.getVideoById(video.id)?.let { row ->
                        repository.updateVideo(row.copy(infoText = fetched.text, infoUrl = fetched.url))
                    }
                }
                _videoInfo.value = HomeViewModel.ChannelInfo(fetched.text, fetched.url)
            } else {
                _videoInfo.value = HomeViewModel.ChannelInfo(video.caption.ifBlank { "No info message found above this file." }, video.infoUrl)
            }
            _videoInfoLoading.value = false
        }
    }

    fun clearVideoInfo() { _videoInfo.value = null }

    /** Forward picker targets for the long-press sheet's "Forward via Telegram". */
    private val _forwardTargets = kotlinx.coroutines.flow.MutableStateFlow<List<com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository.ForwardTarget>?>(null)
    val forwardTargets: kotlinx.coroutines.flow.StateFlow<List<com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository.ForwardTarget>?> = _forwardTargets

    fun loadForwardTargets() {
        if (_forwardTargets.value != null) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _forwardTargets.value = channelRepository.getForwardableChats().getOrDefault(emptyList())
        }
    }

    fun forwardVideo(video: Video, target: com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository.ForwardTarget) {
        val parts = video.id.split("_")
        val channelId = parts.getOrNull(0)?.toLongOrNull()
        val messageId = parts.getOrNull(1)?.toLongOrNull()
        if (channelId == null || messageId == null) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            channelRepository.forwardMessage(channelId, messageId, target.chatId)
        }
    }
}

@Composable
fun LibraryScreen(
    navController: NavController,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val downloadedItems by viewModel.downloadedItems.collectAsState()
    val activeDownloads by viewModel.activeDownloads.collectAsState()
    // Bug fix #11: collect favorites, watch later, history from Room
    val favorites by viewModel.favorites.collectAsState()
    val watchLater by viewModel.watchLater.collectAsState()
    val watchHistory by viewModel.watchHistory.collectAsState()
    val videoInfo by viewModel.videoInfo
    val videoInfoLoading by viewModel.videoInfoLoading
    val forwardTargets by viewModel.forwardTargets.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(LibrarySortOrder.SERIES_ORDER) }
    var showSortMenu by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    // v1.1.2: Favorites + Watch Later merged into ONE "Saved" tab (request) —
    // 0=Downloads, 1=Saved (favorites + watch later), 2=History
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf(t("tab_downloads"), t("tab_saved"), t("tab_history"))

    // v1.1.4: list / gallery view toggle for the Downloads tab (request: "I want
    // list and gallery view in library tab too") — remembered across restarts.
    var galleryView by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    // v1.1.4: long-press context menu (request: "When I hold a video in home I see
    // too much options, but I don't see the same in library") — the SAME sheet as
    // Home, plus its forward picker and info dialog.
    var menuVideo by remember { mutableStateOf<Video?>(null) }
    var infoVideo by remember { mutableStateOf<Video?>(null) }
    var forwardPickerFor by remember { mutableStateOf<Video?>(null) }
    val favoriteIds = remember(favorites) { favorites.map { it.videoId }.toSet() }
    val watchLaterIds = remember(watchLater) { watchLater.map { it.videoId }.toSet() }

    // Apply sort to downloaded items
    val sortedDownloaded = remember(downloadedItems, sortOrder) {
        when (sortOrder) {
            LibrarySortOrder.SERIES_ORDER -> downloadedItems.sortedWith(
                compareBy(com.trixsearch.hasikit.util.NaturalOrder) { it.video.title }
            )
            LibrarySortOrder.NAME_AZ -> downloadedItems.sortedBy { it.video.title.lowercase() }
            LibrarySortOrder.NAME_ZA -> downloadedItems.sortedByDescending { it.video.title.lowercase() }
            LibrarySortOrder.NEWEST_FIRST -> downloadedItems
            LibrarySortOrder.OLDEST_FIRST -> downloadedItems.reversed()
            LibrarySortOrder.LARGEST_SIZE -> downloadedItems.sortedByDescending { it.video.size }
            LibrarySortOrder.SMALLEST_SIZE -> downloadedItems.sortedBy { it.video.size }
            LibrarySortOrder.LONGEST_DURATION -> downloadedItems.sortedByDescending { it.video.duration }
            LibrarySortOrder.SHORTEST_DURATION -> downloadedItems.sortedBy { it.video.duration }
            LibrarySortOrder.CHANNEL_NAME -> downloadedItems.sortedBy { it.video.sourceLabel.lowercase() }
            LibrarySortOrder.DOWNLOADED -> downloadedItems.filter { it.task?.state == DownloadState.COMPLETED || it.video.isDownloaded }
            LibrarySortOrder.DOWNLOADING -> downloadedItems.filter { it.task?.state == DownloadState.DOWNLOADING }
            LibrarySortOrder.PAUSED -> downloadedItems.filter { it.task?.state == DownloadState.PAUSED }
        }
    }

    val filteredDownloaded = remember(sortedDownloaded, searchQuery) {
        if (searchQuery.isBlank()) sortedDownloaded
        else sortedDownloaded.filter { item ->
            item.video.title.contains(searchQuery, ignoreCase = true) ||
                item.video.localPath?.contains(searchQuery, ignoreCase = true) == true
        }
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    // v1.1.3: same top spacing as Home and Settings — equal distance
                    // from the top and the content; the TabRow below spans the FULL
                    // width (no horizontal padding on the Column itself).
                    .padding(top = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                ) {
                    Icon(
                        Icons.Default.VideoLibrary,
                        null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(t("nav_library"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    // v1.1.4: list / gallery view toggle (request: "I want list and
                    // gallery view in library tab too")
                    IconButton(onClick = { galleryView = !galleryView }) {
                        Icon(
                            if (galleryView) Icons.Default.ViewList else Icons.Default.GridView,
                            contentDescription = if (galleryView) t("list_view") else t("gallery_view"),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    // Sort button
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.Default.Sort, "Sort", tint = MaterialTheme.colorScheme.primary)
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            Text(
                                t("sort_by"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            LibrarySortOrder.entries.forEach { order ->
                                // Explicitly typed composable lambda to fix type inference
                                val checkIcon: (@Composable () -> Unit)? = if (sortOrder == order) {
                                    @Composable { Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp)) }
                                } else null
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            order.label,
                                            fontWeight = if (sortOrder == order) FontWeight.Bold else FontWeight.Normal,
                                            color = if (sortOrder == order) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    leadingIcon = checkIcon,
                                    onClick = { sortOrder = order; showSortMenu = false }
                                )
                            }
                        }
                    }
                    // Bulk select toggle — single tap immediately selects all items without a second action
                    IconButton(onClick = {
                        if (selectionMode && selectedIds.isNotEmpty()) {
                            // Already in selection mode with items selected — exit and clear
                            selectionMode = false
                            selectedIds = emptySet()
                        } else if (!selectionMode) {
                            // FIX: single tap enters selection mode AND selects all items immediately
                            selectionMode = true
                            selectedIds = filteredDownloaded.map { it.video.id }.toSet()
                        } else {
                            // In selection mode but nothing selected — exit
                            selectionMode = false
                            selectedIds = emptySet()
                        }
                    }) {
                        Icon(
                            if (selectionMode) Icons.Default.CheckCircle else Icons.Default.CheckBoxOutlineBlank,
                            "Select",
                            tint = if (selectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                // Bulk action bar — shown when selection mode is active
                if (selectionMode) {
                    val selCount = selectedIds.size
                    val allSelected = filteredDownloaded.isNotEmpty() && filteredDownloaded.all { it.video.id in selectedIds }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Select All button — immediately selects all visible items on tap
                        TextButton(onClick = {
                            selectedIds = if (allSelected) emptySet()
                            else filteredDownloaded.map { it.video.id }.toSet()
                        }) {
                            Text(if (allSelected) t("deselect_all") else t("select_all"), style = MaterialTheme.typography.labelMedium)
                        }
                        if (selCount > 0) {
                            Text(t("selected_count").replace("%1", selCount.toString()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.weight(1f))
                        if (selCount == 1) {
                            // Single selection actions: Play, Resume, Pause, Delete
                            val singleItem = filteredDownloaded.firstOrNull { it.video.id in selectedIds }
                            IconButton(onClick = {
                                singleItem?.let { navController.navigate(Screen.Player.createRoute(it.video.id)) }
                                selectionMode = false; selectedIds = emptySet()
                            }) { Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }
                            IconButton(onClick = {
                                singleItem?.let { viewModel.resumeDownload(it.video) }
                                selectionMode = false; selectedIds = emptySet()
                            }) { Icon(Icons.Default.PlayCircle, "Resume", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }
                            IconButton(onClick = {
                                singleItem?.let { viewModel.pauseDownload(it.video.id) }
                                selectionMode = false; selectedIds = emptySet()
                            }) { Icon(Icons.Default.Pause, "Pause", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
                            IconButton(onClick = {
                                singleItem?.let { viewModel.deleteDownload(it.video.id) }
                                selectionMode = false; selectedIds = emptySet()
                            }) { Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp)) }
                        } else if (selCount > 1) {
                            // Multi selection actions: Play Queue, Pause Downloads, Resume Downloads, Delete Selected
                            IconButton(onClick = {
                                val first = filteredDownloaded.firstOrNull { it.video.id in selectedIds }
                                first?.let { navController.navigate(Screen.Player.createRoute(it.video.id)) }
                                selectionMode = false; selectedIds = emptySet()
                            }) { Icon(Icons.Default.PlayArrow, "Play Queue", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }
                            IconButton(onClick = {
                                selectedIds.forEach { id -> viewModel.pauseDownload(id) }
                                selectionMode = false; selectedIds = emptySet()
                            }) { Icon(Icons.Default.Pause, "Pause Downloads", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
                            IconButton(onClick = {
                                selectedIds.forEach { id ->
                                    filteredDownloaded.find { it.video.id == id }?.let { viewModel.resumeDownload(it.video) }
                                }
                                selectionMode = false; selectedIds = emptySet()
                            }) { Icon(Icons.Default.PlayCircle, "Resume Downloads", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }
                            IconButton(onClick = {
                                selectedIds.forEach { id -> viewModel.deleteDownload(id) }
                                selectionMode = false; selectedIds = emptySet()
                            }) { Icon(Icons.Default.Delete, "Delete Selected", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp)) }
                        }
                    }
                }
                if (downloadedItems.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(t("search_downloads_hint"), style = MaterialTheme.typography.bodyMedium) },
                        leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(20.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Default.Clear, "Clear", modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(24.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        )
                    )
                }
                // Bug fix #11: tab row for Downloads / Saved / History
                // v1.1.3: fixed TabRow — the three tabs now divide the WHOLE width
                // equally (ScrollableTabRow left the right side of the bar empty,
                // which made the app look broken/unresponsive — "Downloads, Saved
                // and History should cover the whole screen").
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.TabRow(
                    selectedTabIndex = selectedTab
                ) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            text = { Text(title, style = MaterialTheme.typography.labelLarge) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    ) { padding ->
        // P1 Library UX (W12): tabs switch via swipable HorizontalPager with animated
        // transitions — was a bare `when(selectedTab)` with no pager and no animation.
        val pagerState = androidx.compose.foundation.pager.rememberPagerState(
            initialPage = selectedTab,
            pageCount = { tabs.size }
        )
        // Keep Tab row and pager in sync in both directions
        LaunchedEffect(selectedTab) {
            if (pagerState.currentPage != selectedTab) pagerState.animateScrollToPage(selectedTab)
        }
        LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress) {
            if (!pagerState.isScrollInProgress && pagerState.currentPage != selectedTab) selectedTab = pagerState.currentPage
        }
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
        // v1.1.2: removed the Crossfade that wrapped the pager pages — Crossfade +
        // HorizontalPager double-animate and paint the old and new page on top of each
        // other, which showed downloads "appearing one over another" while several
        // files were downloading. The pager's own slide animation is enough.
        val tab = page
        when (tab) {
            0 -> {
                // Downloads tab — existing downloads + active downloads list
                if (downloadedItems.isEmpty() && activeDownloads.isEmpty()) {
                    EmptyLibraryState(modifier = Modifier.padding(padding))
                } else if (galleryView) {
                    // v1.1.4: GALLERY view — 2-column grid of downloaded videos
                    // (request: "I want list and gallery view in library tab too").
                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
                        modifier = Modifier.padding(padding).fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (activeDownloads.isNotEmpty()) {
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                                SectionLabel(t("library_downloading"), Icons.Default.Downloading)
                            }
                            items(activeDownloads, key = { it.video.id + "_active" }) { item ->
                                ActiveDownloadCard(
                                    item = item,
                                    onPause = { viewModel.pauseDownload(item.video.id) },
                                    onResume = { viewModel.resumeDownload(item.video) },
                                    onStop = { viewModel.stopDownload(item.video.id) },
                                    onDelete = { viewModel.deleteDownload(item.video.id) }
                                )
                            }
                        }
                        if (filteredDownloaded.isNotEmpty()) {
                            val dlCount = filteredDownloaded.size
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                                SectionLabel("${t("downloaded_count").replace("%1", dlCount.toString())}", Icons.Default.DownloadDone)
                            }
                            items(filteredDownloaded, key = { it.video.id }) { item ->
                                GalleryVideoCard(
                                    item = item,
                                    onClick = { navController.navigate(Screen.Player.createRoute(item.video.id)) },
                                    onLongPress = { menuVideo = item.video }
                                )
                            }
                        } else if (searchQuery.isNotBlank()) {
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                    Text(t("no_results_query").replace("%1", searchQuery), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                } else {
                    val libraryListState = rememberLazyListState()
                    FastScrollerBox(listState = libraryListState, modifier = Modifier.padding(padding)) {
                        LazyColumn(modifier = Modifier.fillMaxSize(), state = libraryListState, contentPadding = PaddingValues(bottom = 24.dp)) {
                            if (activeDownloads.isNotEmpty()) {
                                item { SectionLabel(t("library_downloading"), Icons.Default.Downloading) }
                                items(activeDownloads, key = { it.video.id + "_active" }) { item ->
                                    ActiveDownloadCard(
                                        item = item,
                                        onPause = { viewModel.pauseDownload(item.video.id) },
                                        onResume = { viewModel.resumeDownload(item.video) },
                                        onStop = { viewModel.stopDownload(item.video.id) },
                                        onDelete = { viewModel.deleteDownload(item.video.id) }
                                    )
                                }
                            }
                            if (filteredDownloaded.isNotEmpty()) {
                                val dlCount = filteredDownloaded.size
                                item { SectionLabel("Downloaded ($dlCount)", Icons.Default.DownloadDone) }
                                items(filteredDownloaded, key = { it.video.id }) { item ->
                                    val isSelected = item.video.id in selectedIds
                                    DownloadedVideoCard(
                                        item = item, isSelected = isSelected, selectionMode = selectionMode,
                                        onPlay = {
                                            if (selectionMode) selectedIds = if (isSelected) selectedIds - item.video.id else selectedIds + item.video.id
                                            else navController.navigate(Screen.Player.createRoute(item.video.id))
                                        },
                                        onDelete = { viewModel.deleteDownload(item.video.id) },
                                        onRedownload = { viewModel.retryDownload(item.video) },
                                        // v1.1.4: long-press opens the SAME action sheet
                                        // as Home (selection stays on the top-bar button)
                                        onLongPress = { menuVideo = item.video }
                                    )
                                }
                            } else if (searchQuery.isNotBlank()) {
                                item {
                                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Default.SearchOff, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.height(8.dp))
                                            Text(t("no_results_query").replace("%1", searchQuery), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                // v1.1.2: Saved tab — Favorites + Watch Later merged into ONE tab
                // (request: "favorites and watch later two tabs so make them one").
                if (favorites.isEmpty() && watchLater.isEmpty()) {
                    Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.VideoLibrary, null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                            Spacer(Modifier.height(8.dp))
                            Text(t("nothing_saved"), style = MaterialTheme.typography.titleMedium)
                            Text(t("nothing_saved_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        if (favorites.isNotEmpty()) {
                            item { SectionLabel("Favorites (${favorites.size})", Icons.Default.Favorite) }
                        items(favorites, key = { "fav_${it.videoId}" }) { fav ->
                            // Favorites card with Play, Share, Remove actions
                            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(12.dp)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(model = fav.thumbnail, contentDescription = null, modifier = Modifier.size(width = 80.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(fav.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(fav.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    // ▶ Play
                                    IconButton(onClick = {
                                        Log.d(TAG, "[FAVORITES] play videoId=${fav.videoId}")
                                        navController.navigate(Screen.Player.createRoute(fav.videoId))
                                    }) {
                                        Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                    // 📤 Share Telegram link or title
                                    val favContext = androidx.compose.ui.platform.LocalContext.current
                                    IconButton(onClick = {
                                        Log.d(TAG, "[FAVORITES] share videoId=${fav.videoId}")
                                        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(android.content.Intent.EXTRA_TEXT, "${fav.title} \u2014 ${fav.source} \u2014 shared from Hasikit")
                                        }
                                        favContext.startActivity(android.content.Intent.createChooser(shareIntent, "Share via"))
                                    }) {
                                        Icon(Icons.Default.Share, "Share", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    }
                                    // ❤ Remove
                                    IconButton(onClick = {
                                        Log.d(TAG, "[FAVORITES] remove videoId=${fav.videoId}")
                                        viewModel.removeFavorite(fav.videoId)
                                    }) {
                                        Icon(Icons.Default.Delete, "Remove", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }

                        }
                        if (watchLater.isNotEmpty()) {
                            item { SectionLabel("Watch Later (${watchLater.size})", Icons.Default.WatchLater) }
                        items(watchLater, key = { "wl_${it.videoId}" }) { item ->
                            // Watch Later card with Play, Share, Remove actions
                            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(12.dp)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(model = item.thumbnail, contentDescription = null, modifier = Modifier.size(width = 80.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(item.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    // ▶ Play
                                    IconButton(onClick = {
                                        Log.d(TAG, "[WATCH_LATER] play videoId=${item.videoId}")
                                        navController.navigate(Screen.Player.createRoute(item.videoId))
                                    }) {
                                        Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                    // 📤 Share
                                    val wlContext = androidx.compose.ui.platform.LocalContext.current
                                    IconButton(onClick = {
                                        Log.d(TAG, "[WATCH_LATER] share videoId=${item.videoId}")
                                        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(android.content.Intent.EXTRA_TEXT, "${item.title} \u2014 ${item.source} \u2014 shared from Hasikit")
                                        }
                                        wlContext.startActivity(android.content.Intent.createChooser(shareIntent, "Share via"))
                                    }) {
                                        Icon(Icons.Default.Share, "Share", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    }
                                    // 🗑 Remove
                                    IconButton(onClick = {
                                        Log.d(TAG, "[WATCH_LATER] remove videoId=${item.videoId}")
                                        viewModel.removeFromWatchLater(item.videoId)
                                    }) {
                                        Icon(Icons.Default.Delete, "Remove", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }

                        }
                    }
                }
            }
            2 -> {
                // History tab — Resume (Play), Share, Remove actions; newest first
                if (watchHistory.isEmpty()) {
                    Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.VideoLibrary, null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                            Spacer(Modifier.height(8.dp))
                            Text(t("no_watch_history"), style = MaterialTheme.typography.titleMedium)
                            Text(t("watch_history_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    // Sort history newest first so most recently watched is always at top
                    val sortedHistory = remember(watchHistory) { watchHistory.sortedByDescending { it.watchedAt } }
                    LazyColumn(modifier = Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item { SectionLabel("History (${sortedHistory.size})", Icons.Default.VideoLibrary) }
                        items(sortedHistory, key = { it.videoId }) { item ->
                            // History card with Resume, Share, Remove actions
                            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(12.dp)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(model = item.thumbnail, contentDescription = null, modifier = Modifier.size(width = 80.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(item.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    // ▶ Resume (navigates to player which restores last position)
                                    IconButton(onClick = {
                                        Log.d(TAG, "[HISTORY] resume videoId=${item.videoId}")
                                        navController.navigate(Screen.Player.createRoute(item.videoId))
                                    }) {
                                        Icon(Icons.Default.PlayArrow, "Resume", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                    // 📤 Share
                                    val histContext = androidx.compose.ui.platform.LocalContext.current
                                    IconButton(onClick = {
                                        Log.d(TAG, "[HISTORY] share videoId=${item.videoId}")
                                        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(android.content.Intent.EXTRA_TEXT, "${item.title} \u2014 ${item.source} \u2014 shared from Hasikit")
                                        }
                                        histContext.startActivity(android.content.Intent.createChooser(shareIntent, "Share via"))
                                    }) {
                                        Icon(Icons.Default.Share, "Share", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    }
                                    // 🗑 Remove from history
                                    IconButton(onClick = {
                                        Log.d(TAG, "[HISTORY] remove videoId=${item.videoId}")
                                        viewModel.removeFromHistory(item.videoId)
                                    }) {
                                        Icon(Icons.Default.Delete, "Remove", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    // ── v1.1.4: long-press action sheet (same as Home) + its dialogs ─────────────
    val context = androidx.compose.ui.platform.LocalContext.current
    menuVideo?.let { video ->
        VideoActionsSheet(
            video = video,
            isFavorite = video.id in favoriteIds,
            isWatchLater = video.id in watchLaterIds,
            downloadState = downloadedItems.find { it.video.id == video.id }?.task?.state,
            onDismiss = { menuVideo = null },
            onPlay = { navController.navigate(Screen.Player.createRoute(video.id)) },
            onInfo = { infoVideo = video; viewModel.loadVideoInfo(video) },
            onToggleFavorite = {
                if (video.id in favoriteIds) viewModel.removeFavorite(video.id)
                else viewModel.addFavorite(video)
            },
            onToggleWatchLater = {
                if (video.id in watchLaterIds) viewModel.removeFromWatchLater(video.id)
                else viewModel.addWatchLater(video)
            },
            onDownload = { viewModel.retryDownload(video) },
            onPauseDownload = { viewModel.pauseDownload(video.id) },
            onResumeDownload = { viewModel.resumeDownload(video) },
            onStopDownload = { viewModel.stopDownload(video.id) },
            onDeleteDownload = { viewModel.deleteDownload(video.id) },
            onForward = { viewModel.loadForwardTargets(); forwardPickerFor = video },
            onSaveToGallery = { saveVideoToGallery(context, video) }
        )
    }
    forwardPickerFor?.let { video ->
        ForwardPickerDialog(
            targets = forwardTargets,
            onDismiss = { forwardPickerFor = null },
            onPick = { target ->
                viewModel.forwardVideo(video, target)
                forwardPickerFor = null
            }
        )
    }
    infoVideo?.let { video ->
        VideoInfoDialog(
            video = video,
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
}

@Composable
private fun SectionLabel(title: String, icon: ImageVector) {
    Row(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EmptyLibraryState(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.VideoLibrary,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
            Spacer(Modifier.height(4.dp))
            Text(t("no_downloads"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                t("no_downloads_hint"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ActiveDownloadCard(
    item: LibraryItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit
) {
    val isPaused = item.task?.state == DownloadState.PAUSED
    // v1.1.2: sequential mode — waiting jobs show an honest "Queued…" state
    val isQueued = item.task?.state == DownloadState.QUEUED
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(
            modifier = Modifier.height(80.dp).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = item.video.thumbnail,
                contentDescription = null,
                modifier = Modifier.size(width = 80.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.video.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                val progress = item.task?.progress ?: 0f
                // v1.1.4: LinearWavyProgressIndicator in the downloading rows
                // (request: "when I see downloading in Library or list view of Home,
                // I want LinearWavyProgressIndicator there")
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    stroke = 4.dp,
                    color = when {
                        isPaused -> MaterialTheme.colorScheme.tertiary
                        isQueued -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                val progressPct = (progress * 100).toInt()
                val statusText = when {
                    isQueued -> "Queued \u2014 waiting for the current download to finish"
                    isPaused -> "Paused"
                    else -> "Downloading\u2026"
                }
                Text(
                    if (isQueued) statusText else "$progressPct% \u2014 $statusText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            // v1.1.5: three controls on every active row (request: "the same pause and
            // stop button should show in library too … in library the delete will be
            // the third option which always show") — pause/resume, stop, delete.
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                IconButton(
                    onClick = { com.trixsearch.hasikit.util.Haptics.tap(); if (isPaused) onResume() else onPause() },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (isPaused) "Resume" else "Pause",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { com.trixsearch.hasikit.util.Haptics.tap(); onStop() }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Stop,
                            contentDescription = "Stop",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = { com.trixsearch.hasikit.util.Haptics.tap(); onDelete() }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryVideoCard(
    item: LibraryItem,
    onClick: () -> Unit,
    onLongPress: () -> Unit
) {
    // v1.1.4: gallery grid card — poster-style tile for the Downloads tab
    val watchPct = remember(item.watchProgress) {
        val wp = item.watchProgress
        if (wp != null && wp.duration > 0) wp.lastPosition.toFloat() / wp.duration else 0f
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.72f)
            .combinedClickable(onClick = onClick, onLongClick = onLongPress),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = item.video.thumbnail,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            // bottom gradient + title
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(72.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(8.dp)
            ) {
                Text(
                    item.video.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.video.size > 0L) {
                    Text(
                        formatBytes(item.video.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }
            }
            // downloaded badge
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Default.DownloadDone, null, tint = Color.White, modifier = Modifier.padding(3.dp).size(12.dp))
            }
            // watch progress — wavy
            if (watchPct > 0f) {
                LinearWavyProgressIndicator(
                    progress = { watchPct },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    stroke = 3.dp
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadedVideoCard(
    item: LibraryItem,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    onRedownload: () -> Unit,
    isSelected: Boolean = false,
    selectionMode: Boolean = false,
    onLongPress: (() -> Unit)? = null
) {
    var showDeleteDialog by remember { mutableStateOf(false) }
    val watchPct = remember(item.watchProgress) {
        val wp = item.watchProgress
        if (wp != null && wp.duration > 0) wp.lastPosition.toFloat() / wp.duration else 0f
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .combinedClickable(onClick = onPlay, onLongClick = { onLongPress?.invoke() }),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp),
        // Highlight selected items in bulk mode
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(88.dp).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(width = 96.dp, height = 64.dp).clip(RoundedCornerShape(8.dp))) {
                AsyncImage(
                    model = item.video.thumbnail,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp),
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Icon(Icons.Default.DownloadDone, null, tint = Color.White, modifier = Modifier.padding(3.dp).size(10.dp))
                }
                LinearWavyProgressIndicator(
                    progress = { watchPct },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    stroke = 3.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.Gray.copy(alpha = 0.3f)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(
                    item.video.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Storage, null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(3.dp))
                    Text(formatBytes(item.video.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    item.watchProgress?.let { wp ->
                        if (wp.duration > 0) {
                            Text(
                                "  \u2022  ${formatTime(wp.lastPosition)}/${formatTime(wp.duration)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                IconButton(onClick = onPlay, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = { showDeleteDialog = true }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            icon = { Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Delete Download") },
            text = { Text("Remove \"${item.video.title}\" from your device?") },
            confirmButton = {
                Button(
                    onClick = { onDelete(); showDeleteDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") } }
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}
