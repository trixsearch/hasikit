package com.trixsearch.hasikit.ui.screens.library

import android.util.Log
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.togetherWith
import androidx.compose.material3.FilterChip
import com.trixsearch.hasikit.util.Haptics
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
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
// v1.1.7: icons for History context actions, share menu and Local imports
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.withTimeoutOrNull
import com.trixsearch.hasikit.util.UndoDeleteStore
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Checklist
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
import com.trixsearch.hasikit.ui.screens.home.SAVE_FOR_LATER_TITLE
import com.trixsearch.hasikit.ui.screens.home.ForwardPickerDialog
import com.trixsearch.hasikit.ui.screens.home.VideoInfoDialog
import com.trixsearch.hasikit.ui.screens.home.saveVideoToGallery
import com.trixsearch.hasikit.ui.screens.home.shareVideo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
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

// v1.1.7 (issue #15 pt.24): History sort options (Metrolist-style)
enum class HistorySortOrder(val label: String) {
    NEWEST_FIRST("Newest watched first"),
    OLDEST_FIRST("Oldest watched first"),
    NAME_AZ("Name A–Z"),
    NAME_ZA("Name Z–A")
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
    private val channelRepository: com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository,
    // v1.1.15: application context for the duration backfill probe (documents
    // index duration=0 — the Library duration sort and the long-press sheet need
    // the real value read off the downloaded file).
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context
) : ViewModel() {

    init {
        // v1.1.15: one-shot backfill for files downloaded by older versions.
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { backfillDurations() }
    }

    /**
     * v1.1.15: Telegram DOCUMENT files index duration = 0 (TDLib documents carry
     * no duration), which broke the Library "Duration" sort (every row tied at 0)
     * and the long-press sheet. Downloaded files get their REAL duration probed
     * from disk once and written back to Room (bounded per launch — probing is
     * not free). New downloads probe at completion inside DownloadWorker.
     */
    private suspend fun backfillDurations() {
        runCatching {
            val candidates = repository.getDownloadedVideos()
                .first()
                .filter { it.duration <= 0 && !it.localPath.isNullOrBlank() }
                .take(40)
            for (video in candidates) {
                val probed = com.trixsearch.hasikit.util.MediaProbe.durationMs(appContext, video.localPath!!)
                if (probed > 0) {
                    repository.updateVideo(video.copy(duration = probed))
                    Log.d(TAG, "backfillDurations — ${video.id} duration 0 → ${probed}ms")
                }
            }
            if (candidates.isNotEmpty()) Log.d(TAG, "backfillDurations probed ${candidates.size} file(s)")
        }.onFailure { Log.w(TAG, "backfillDurations failed: ${it.message}") }
    }

    val downloadedItems: StateFlow<List<LibraryItem>> =
        combine(
            repository.getDownloadedVideos(),
            downloadManager.downloadTasks,
            repository.getAllWatchProgress()
        ) { videos, tasks, progressList ->
            val progressMap = progressList.associateBy { it.videoId }
            videos.map { video ->
                val wp = progressMap[video.id]
                LibraryItem(
                    // v1.1.15: a zero duration (documents) falls back to the
                    // duration ExoPlayer measured during playback — the duration
                    // sort and the long-press sheet stop showing "—" for those.
                    video = if (video.duration <= 0 && wp != null && wp.duration > 0)
                        video.copy(duration = wp.duration) else video,
                    task = tasks[video.id],
                    watchProgress = wp
                )
            }.also { Log.d(TAG, "downloadedItems updated: ${it.size} items") }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeDownloads: StateFlow<List<LibraryItem>> =
        combine(
            repository.getAllVideos(),
            downloadManager.downloadTasks
        ) { videos, tasks ->
            val videosById = videos.associateBy { it.id }
            tasks.values
                // v1.1.10 ("one vanished from the downloading list"): a task row is
                // NEVER dropped just because its videos-table row is missing — that
                // join previously ate rows (mapNotNull + videos.find) whenever the
                // video row lagged or got wiped, and the card silently vanished from
                // the list on tab switches/pauses. A missing row now renders a
                // placeholder so the transfer stays visible (and controllable).
                // FAILED is included too: a failed download shows up with a Retry
                // control instead of disappearing without a trace.
                .filter {
                    it.state == DownloadState.DOWNLOADING || it.state == DownloadState.PAUSED ||
                        it.state == DownloadState.QUEUED || it.state == DownloadState.FAILED
                }
                // v1.1.7 (issue #15 pt.2): STABLE QUEUE ORDER — sorted by queuedAt (the
                // moment the user tapped Download), so "all files are changing positions
                // again and again" stops: rows keep the exact order they were selected
                // in and never reshuffle while they download.
                .sortedWith(compareBy({ it.queuedAt }, { it.videoId }))
                .map { task ->
                    val video = videosById[task.videoId] ?: Video(
                        id = task.videoId,
                        title = task.videoId.substringAfterLast('_'),
                        thumbnail = null,
                        videoUrl = "",
                        duration = 0L,
                        size = 0L,
                        isDownloaded = task.state == DownloadState.COMPLETED,
                        downloadProgress = task.progress
                    )
                    LibraryItem(video = video, task = task, watchProgress = null)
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

    /**
     * v1.1.6: रक्षणम् (Save For Later) — the Library "Saved" tab shows ONE merged list
     * (favorites ∪ watch_later, deduped by videoId, newest first) instead of the old
     * two duplicate "Favorites" + "Watch Later" sections that both did the same thing.
     */
    val savedForLater: StateFlow<List<SavedForLaterItem>> =
        kotlinx.coroutines.flow.combine(favorites, watchLater) { favs, wl ->
            (favs.map { SavedForLaterItem(it.videoId, it.title, it.thumbnail, it.source, it.addedAt) } +
                    wl.map { SavedForLaterItem(it.videoId, it.title, it.thumbnail, it.source, it.addedAt) })
                .distinctBy { it.videoId }
                .sortedByDescending { it.addedAt }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** v1.1.6: one row model for the merged रक्षणम् list. */
    data class SavedForLaterItem(
        val videoId: String,
        val title: String,
        val thumbnail: String?,
        val source: String,
        val addedAt: Long
    )

    /** v1.1.6: removing from the Saved tab clears BOTH legacy tables (full unsave). */
    fun removeSavedForLater(videoId: String) {
        viewModelScope.launch {
            repository.removeFavorite(videoId)
            repository.removeFromWatchLater(videoId)
        }
    }

    /** v1.1.6: रक्षणम् (Save For Later) toggle — parity with HomeViewModel's single action. */
    fun toggleSaveForLater(video: Video) {
        viewModelScope.launch {
            val fav = repository.isFavorite(video.id)
            val wl = repository.isInWatchLater(video.id)
            if (fav || wl) {
                repository.removeFavorite(video.id)
                repository.removeFromWatchLater(video.id)
            } else {
                repository.insertVideo(video)
                repository.addToWatchLater(
                    com.trixsearch.hasikit.data.local.entities.WatchLaterEntity(
                        videoId = video.id, title = video.title, thumbnail = video.thumbnail,
                        source = video.sourceLabel, addedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    // Bug fix #11: Expose watch history from Room so Library screen can display them
    val watchHistory: StateFlow<List<com.trixsearch.hasikit.data.local.entities.WatchHistoryEntity>> =
        repository.getAllWatchHistory()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ── v1.1.7 (issue #15 pt.6): HISTORY joined with video rows ─────────────────
    // The History tab needs per-item download state (file on device? → Play else
    // Download), the Telegram link for share, and the localPath for sharing the
    // actual file — the old tab only had the history entity (title/thumb/source).
    // getHistoryVideos() JOINs `videos` so every row carries the full Video.
    val historyVideos: StateFlow<List<Video>> =
        repository.getHistoryVideos()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** v1.1.7 (issue #15 pt.6): re-download a History entry whose file is gone. */
    fun downloadVideo(video: Video) {
        viewModelScope.launch { downloadManager.startDownload(video) }
    }

    // ── v1.1.7 (issue #15 pt.26): LOCAL imports (VLC model — references only) ──────
    val localVideos: StateFlow<List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>> =
        repository.getLocalVideos()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addLocalVideos(videos: List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>) {
        viewModelScope.launch(Dispatchers.IO) { repository.insertLocalVideos(videos) }
    }

    fun removeLocalVideo(id: Long) {
        viewModelScope.launch { repository.deleteLocalVideo(id) }
    }

    fun clearLocalVideos() {
        viewModelScope.launch { repository.clearLocalVideos() }
    }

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
        // Eagerly-attached info from the feed — already NAME-GATED (v1.1.15)
        if (!video.infoText.isNullOrBlank()) {
            _videoInfo.value = HomeViewModel.ChannelInfo(video.infoText, video.infoUrl)
            return
        }
        val parts = video.id.split("_")
        if (parts.size != 2) {
            // Local/external videos have no channel post above them — show NOTHING
            // (v1.1.15: "if there is no description… don't put anything").
            _videoInfo.value = null
            return
        }
        val channelId = parts[0].toLongOrNull() ?: return
        val messageId = parts[1].toLongOrNull() ?: return
        _videoInfoLoading.value = true
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // v1.1.15 NAME GATE: the post above must NAME the file — a generic
            // text like "season 1" no longer shows up as the info of "files.mkv".
            val fetched = channelRepository.fetchInfoAbove(
                channelId, messageId, fileName = video.fileName.ifBlank { null }, title = video.title
            ).getOrNull()
            if (fetched != null && fetched.text.isNotBlank()) {
                runCatching {
                    repository.getVideoById(video.id)?.let { row ->
                        repository.updateVideo(row.copy(infoText = fetched.text, infoUrl = fetched.url))
                    }
                }
                _videoInfo.value = HomeViewModel.ChannelInfo(fetched.text, fetched.url)
            } else {
                // No name-matching info above → show NOTHING (no placeholder).
                _videoInfo.value = null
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
@OptIn(ExperimentalFoundationApi::class)
fun LibraryScreen(
    navController: NavController,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val downloadedItems by viewModel.downloadedItems.collectAsState()
    val activeDownloads by viewModel.activeDownloads.collectAsState()
    // Bug fix #11: collect favorites, watch later, history from Room
    val favorites by viewModel.favorites.collectAsState()
    val watchLater by viewModel.watchLater.collectAsState()
    // v1.1.6: रक्षणम् (Save For Later) — the ONE merged Saved list
    val savedForLater by viewModel.savedForLater.collectAsState()
    val watchHistory by viewModel.watchHistory.collectAsState()
    // v1.1.7 (issue #15 pt.6): History rows joined with FULL video metadata
    // (isDownloaded/localPath/telegramLink) so the tab can show context-aware
    // actions — Play when the file is on the device, Download when it is not.
    val historyVideos by viewModel.historyVideos.collectAsState()
    // v1.1.7 (issue #15 pt.26): imported device videos (VLC-style references)
    val localVideos by viewModel.localVideos.collectAsState()
    val videoInfo by viewModel.videoInfo
    val videoInfoLoading by viewModel.videoInfoLoading
    val forwardTargets by viewModel.forwardTargets.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(LibrarySortOrder.SERIES_ORDER) }
    var showSortMenu by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    // v1.1.2: Favorites + Watch Later merged into ONE "Saved" tab (request) —
    // v1.1.7 (issue #15 pt.26): 0=Downloads, 1=Saved, 2=History, 3=Local
    // v1.1.16 FIX ("click Local, switch screens, it comes back to Downloads"):
    // plain remember died whenever the Library composable left composition (any
    // tab switch to Home/Settings pops it) — rememberSaveable survives it.
    var selectedTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val tabs = listOf(t("tab_downloads"), t("tab_saved"), t("tab_history"), t("tab_local"))

    // v1.1.7 (issue #15 pt.24): History sorting — Metrolist-style dropdown
    var historySort by remember { mutableStateOf(HistorySortOrder.NEWEST_FIRST) }

    // v1.1.7 (issue #15 pt.6): History MULTI-SELECT for bulk sharing of links/files
    var historySelectionMode by remember { mutableStateOf(false) }
    var historySelectedIds by remember { mutableStateOf(setOf<String>()) }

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
    val savedIds = remember(favoriteIds, watchLaterIds) { favoriteIds + watchLaterIds }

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

    // ── v1.1.16: Undo Delete (3-second snackbar) ───────────────────────────
    // Storage Management → Undo Delete, OFF by default. When ON, a delete first
    // shows a 3-second UNDO snackbar; the file is only removed when the button
    // expires (or the snackbar is dismissed without action).
    val screenContext = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val undoScope = rememberCoroutineScope()
    val undoDeleteEnabled by screenContext.settingsDataStore.data
        .map { UndoDeleteStore.enabled(it) }
        .collectAsState(initial = false)
    val undoLabel = t("action_undo")
    // t() is @Composable — resolve the template ONCE here; the plain-string
    // .replace() runs inside the (non-composable) coroutine.
    val deletedSnackTemplate = t("deleted_undo_snack")
    fun requestDelete(ids: List<String>) {
        if (ids.isEmpty()) return
        if (!undoDeleteEnabled) {
            ids.forEach { viewModel.deleteDownload(it) }
            return
        }
        undoScope.launch {
            // EXACTLY 3 seconds: timeout cancels (and dismisses) the snackbar,
            // then the delete runs; Undo inside the window cancels the delete.
            val action = withTimeoutOrNull(3_000L) {
                snackbarHostState.showSnackbar(
                    message = deletedSnackTemplate.replace("%1", ids.size.toString()),
                    actionLabel = undoLabel
                )
            }
            if (action != SnackbarResult.ActionPerformed) {
                ids.forEach { viewModel.deleteDownload(it) }
            }
        }
    }
    /** Local-video removals share the same 3-second undo (reference delete only). */
    fun requestRemoveLocal(entities: List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>) {
        if (entities.isEmpty()) return
        if (!undoDeleteEnabled) {
            entities.forEach { viewModel.removeLocalVideo(it.id) }
            return
        }
        undoScope.launch {
            val action = withTimeoutOrNull(3_000L) {
                snackbarHostState.showSnackbar(
                    message = deletedSnackTemplate.replace("%1", entities.size.toString()),
                    actionLabel = undoLabel
                )
            }
            if (action != SnackbarResult.ActionPerformed) {
                entities.forEach { viewModel.removeLocalVideo(it.id) }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
                                singleItem?.let { requestDelete(listOf(it.video.id)) }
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
                                requestDelete(selectedIds.toList())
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
                // v1.1.7 (issue #15 pt.23): Metrolist-style SORTING TABS — quick chips
                // under the tab row for the Downloads tab (the full sort menu stays on
                // the toolbar button). "In the metrolist app there library has the
                // options too list view and gallery view with smooth animation, do the
                // same to Hasikit also, with there sorting tabs too."
                if (selectedTab == 0 && downloadedItems.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            LibrarySortOrder.SERIES_ORDER to t("sort_series"),
                            LibrarySortOrder.NAME_AZ to t("sort_name"),
                            LibrarySortOrder.NEWEST_FIRST to t("sort_newest"),
                            LibrarySortOrder.LARGEST_SIZE to t("sort_size"),
                            LibrarySortOrder.LONGEST_DURATION to t("sort_duration"),
                            LibrarySortOrder.CHANNEL_NAME to t("sort_channel")
                        ).forEach { (order, label) ->
                            FilterChip(
                                selected = sortOrder == order,
                                onClick = { Haptics.tap(); sortOrder = order },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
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
                } else {
                    // v1.1.7 (issue #15 pt.23): the list ↔ gallery swap runs as a
                    // smooth fade+scale AnimatedContent transition (Metrolist-style
                    // "list view and gallery view with smooth animation").
                    androidx.compose.animation.AnimatedContent(
                        targetState = galleryView,
                        label = "libraryViewToggle",
                        transitionSpec = {
                            (
                                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +
                                    androidx.compose.animation.scaleIn(initialScale = 0.94f, animationSpec = androidx.compose.animation.core.tween(240))
                                ).togetherWith(
                                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) +
                                    androidx.compose.animation.scaleOut(targetScale = 0.94f, animationSpec = androidx.compose.animation.core.tween(160))
                            )
                        }
                    ) { galleryNow ->
                    if (galleryNow) {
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
                                    onDelete = { requestDelete(listOf(item.video.id)) },
                                    onRetry = { viewModel.retryDownload(item.video) }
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
                                        onDelete = { requestDelete(listOf(item.video.id)) },
                                        onRetry = { viewModel.retryDownload(item.video) }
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
                                        onDelete = { requestDelete(listOf(item.video.id)) },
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
                    } // v1.1.7: AnimatedContent (list ↔ gallery toggle) closes
                    } // v1.1.7: else of the empty-state check closes
                }
            }
            1 -> {
                // v1.1.6: Saved tab — ONE merged रक्षणम् (Save For Later) list.
                // The old tab rendered TWO separate sections ("Favorites" +
                // "Watch Later") that both did the same thing — now a single list
                // (favorites ∪ watch_later, deduped, newest first) with the exact
                // रक्षणम् (Save For Later) title (request).
                if (savedForLater.isEmpty()) {
                    Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.BookmarkBorder, null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                            Spacer(Modifier.height(8.dp))
                            Text(SAVE_FOR_LATER_TITLE, style = MaterialTheme.typography.titleMedium)
                            Text(t("nothing_saved_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item { SectionLabel(SAVE_FOR_LATER_TITLE, Icons.Default.Bookmark) }
                        items(savedForLater, key = { "saved_${it.videoId}" }) { saved ->
                            // रक्षणम् card — Play, Share, Remove (removes from BOTH legacy tables)
                            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(12.dp)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(model = saved.thumbnail, contentDescription = null, modifier = Modifier.size(width = 80.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(saved.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(saved.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    // ▶ Play
                                    IconButton(onClick = {
                                        Log.d(TAG, "[SAVED] play videoId=${saved.videoId}")
                                        navController.navigate(Screen.Player.createRoute(saved.videoId))
                                    }) {
                                        Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                    // 📤 Share
                                    val savedContext = androidx.compose.ui.platform.LocalContext.current
                                    IconButton(onClick = {
                                        Log.d(TAG, "[SAVED] share videoId=${saved.videoId}")
                                        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(android.content.Intent.EXTRA_TEXT, "${saved.title} \u2014 ${saved.source} \u2014 shared from Hasikit")
                                        }
                                        savedContext.startActivity(android.content.Intent.createChooser(shareIntent, "Share via"))
                                    }) {
                                        Icon(Icons.Default.Share, "Share", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    }
                                    // 🗑 Remove — full unsave (favorites + watch_later)
                                    IconButton(onClick = {
                                        Log.d(TAG, "[SAVED] remove videoId=${saved.videoId}")
                                        viewModel.removeSavedForLater(saved.videoId)
                                    }) {
                                        Icon(Icons.Default.Delete, "Remove", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                // v1.1.7 (issue #15 pt.6 + pt.24): History tab — CONTEXT-AWARE rows
                // joined with the full video record: Play ONLY when the file is on the
                // device, otherwise a Download (re-fetch) action; Share offers the
                // actual FILE (only when present) or the Telegram link, with Copy-link;
                // multi-select long-press for bulk sharing; sorting like Metrolist.
                val historyContext = androidx.compose.ui.platform.LocalContext.current
                if (historyVideos.isEmpty()) {
                    Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.VideoLibrary, null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                            Spacer(Modifier.height(8.dp))
                            Text(t("no_watch_history"), style = MaterialTheme.typography.titleMedium)
                            Text(t("watch_history_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    var showHistorySortMenu by remember { mutableStateOf(false) }
                    var shareSheetVideo by remember { mutableStateOf<Video?>(null) }
                    val sortedHistory = remember(historyVideos, historySort) {
                        when (historySort) {
                            HistorySortOrder.NEWEST_FIRST -> historyVideos
                            HistorySortOrder.OLDEST_FIRST -> historyVideos.reversed()
                            HistorySortOrder.NAME_AZ -> historyVideos.sortedBy { it.title.lowercase() }
                            HistorySortOrder.NAME_ZA -> historyVideos.sortedByDescending { it.title.lowercase() }
                        }
                    }
                    LazyColumn(modifier = Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        // Header: label + count + sort dropdown (Metrolist-style sorting)
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)
                            ) {
                                Icon(Icons.Default.VideoLibrary, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("History (${sortedHistory.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                Box {
                                    IconButton(onClick = { showHistorySortMenu = true }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Sort, "Sort", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                    DropdownMenu(expanded = showHistorySortMenu, onDismissRequest = { showHistorySortMenu = false }) {
                                        HistorySortOrder.entries.forEach { option ->
                                            DropdownMenuItem(
                                                text = { Text(option.label) },
                                                leadingIcon = { if (option == historySort) Icon(Icons.Default.Check, null, Modifier.size(16.dp)) },
                                                onClick = { historySort = option; showHistorySortMenu = false }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        // v1.1.7 (issue #15 pt.6): multi-select bulk share bar
                        if (historySelectionMode) {
                            item {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            t("selected_count").replace("%1", historySelectedIds.size.toString()),
                                            style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = {
                                            shareHistorySelection(historyContext, sortedHistory.filter { it.id in historySelectedIds })
                                            historySelectionMode = false
                                            historySelectedIds = emptySet()
                                        }) {
                                            Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(t("share_selected").replace("%1", historySelectedIds.size.toString()))
                                        }
                                        TextButton(onClick = {
                                            historySelectionMode = false
                                            historySelectedIds = emptySet()
                                        }) { Text(t("deselect_all")) }
                                    }
                                }
                            }
                        }
                        items(sortedHistory, key = { it.id }) { video ->
                            val fileOnDevice = video.isDownloaded && !video.localPath.isNullOrBlank()
                            val isSelected = video.id in historySelectedIds
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .combinedClickable(
                                        // v1.1.7 (issue #15 pt.6): tap = play/resume when the file
                                        // is present; long-press = multi-select for bulk sharing.
                                        onClick = {
                                            if (historySelectionMode) {
                                                historySelectedIds = if (isSelected) historySelectedIds - video.id else historySelectedIds + video.id
                                            } else if (fileOnDevice) {
                                                navController.navigate(Screen.Player.createRoute(video.id))
                                            }
                                        },
                                        onLongClick = {
                                            com.trixsearch.hasikit.util.Haptics.tap()
                                            historySelectionMode = true
                                            historySelectedIds = historySelectedIds + video.id
                                        }
                                    ),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(
                                        model = video.thumbnail,
                                        contentDescription = null,
                                        modifier = Modifier.size(width = 80.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(video.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (fileOnDevice) video.sourceLabel
                                            else "${video.sourceLabel}  \u2022  ${t("history_file_missing")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    // v1.1.7 (issue #15 pt.6): PLAY only when the file is
                                    // on the device; otherwise a DOWNLOAD action to fetch it again.
                                    if (fileOnDevice) {
                                        IconButton(onClick = { navController.navigate(Screen.Player.createRoute(video.id)) }) {
                                            Icon(Icons.Default.PlayArrow, "Resume", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                        }
                                    } else {
                                        IconButton(onClick = {
                                            Log.d(TAG, "[HISTORY] re-download videoId=${video.id}")
                                            viewModel.downloadVideo(video)
                                        }) {
                                            Icon(Icons.Default.Download, t("history_download"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    // 📤 Share — file (if present) or the Telegram link
                                    IconButton(onClick = { shareSheetVideo = video }) {
                                        Icon(Icons.Default.Share, "Share", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    }
                                    // 🗑 Remove from history
                                    IconButton(onClick = {
                                        Log.d(TAG, "[HISTORY] remove videoId=${video.id}")
                                        viewModel.removeFromHistory(video.id)
                                    }) {
                                        Icon(Icons.Default.Delete, "Remove", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }

                    // v1.1.7 (issue #15 pt.6): per-row share menu — file vs Telegram link.
                    // "the share option should have two things to share only (direct file
                    // or the file link from telegram) remember if the file is not present
                    // only show the option to copy or share file link"
                    shareSheetVideo?.let { video ->
                        AlertDialog(
                            onDismissRequest = { shareSheetVideo = null },
                            icon = { Icon(Icons.Default.Share, null) },
                            title = { Text("Share") },
                            text = {
                                Column {
                                    DropdownMenuItem(text = { Text(t("share_link")) }, leadingIcon = { Icon(Icons.Default.Link, null, Modifier.size(18.dp)) }, onClick = {
                                        shareText(historyContext, "${video.title}\n${video.telegramLink ?: video.sourceLabel}")
                                        shareSheetVideo = null
                                    })
                                    DropdownMenuItem(text = { Text(t("copy_link")) }, leadingIcon = { Icon(Icons.Default.ContentCopy, null, Modifier.size(18.dp)) }, onClick = {
                                        copyLink(historyContext, video.telegramLink)
                                        shareSheetVideo = null
                                    })
                                    if (video.isDownloaded && !video.localPath.isNullOrBlank()) {
                                        DropdownMenuItem(text = { Text(t("share_file")) }, leadingIcon = { Icon(Icons.Default.VideoFile, null, Modifier.size(18.dp)) }, onClick = {
                                            shareHistoryFile(historyContext, video)
                                            shareSheetVideo = null
                                        })
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = { TextButton(onClick = { shareSheetVideo = null }) { Text("Close") } }
                        )
                    }
                }
            }
            3 -> {
                // v1.1.7 (issue #15 pt.26): LOCAL tab — VLC-style import of device
                // videos by reference. Import files / a folder / all device videos;
                // everything shows here and plays via the external_ player route.
                LocalVideosTab(
                    padding = padding,
                    localVideos = localVideos,
                    onImport = { entities -> viewModel.addLocalVideos(entities) },
                    onRemove = { id -> viewModel.removeLocalVideo(id) },
                    onPlay = { uri -> navController.navigate(Screen.Player.createRoute("external_${uri}")) },
                    // v1.1.16: removals go through the shared 3-second undo snackbar.
                    onRemoveWithUndo = { entities -> requestRemoveLocal(entities) }
                )
            }
        }
        }
    }

    // ── v1.1.4: long-press action sheet (same as Home) + its dialogs ─────────────
    val context = androidx.compose.ui.platform.LocalContext.current
    menuVideo?.let { video ->
        VideoActionsSheet(
            video = video,
            isSaved = video.id in savedIds,
            downloadState = downloadedItems.find { it.video.id == video.id }?.task?.state,
            onDismiss = { menuVideo = null },
            onPlay = { navController.navigate(Screen.Player.createRoute(video.id)) },
            onInfo = { infoVideo = video; viewModel.loadVideoInfo(video) },
            // v1.1.6: रक्षणम् (Save For Later) — one toggle (unsave clears both legacy tables)
            onToggleSaved = { viewModel.toggleSaveForLater(video) },
            onDownload = { viewModel.retryDownload(video) },
            onPauseDownload = { viewModel.pauseDownload(video.id) },
            onResumeDownload = { viewModel.resumeDownload(video) },
            onStopDownload = { viewModel.stopDownload(video.id) },
            onDeleteDownload = { requestDelete(listOf(video.id)) },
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
    onDelete: () -> Unit,
    onRetry: () -> Unit = {}
) {
    val isPaused = item.task?.state == DownloadState.PAUSED
    // v1.1.2: sequential mode — waiting jobs show an honest "Queued…" state
    val isQueued = item.task?.state == DownloadState.QUEUED
    // v1.1.10: a failed transfer STAYS in the list with a Retry button — previously
    // FAILED rows silently vanished from the downloading list ("one is deleted or
    // vanished") with no way to know it failed or restart it.
    val isFailed = item.task?.state == DownloadState.FAILED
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
                // I want LinearWavyProgressIndicator there").
                // v1.1.7 (issue #15 pt.17): the indicator color is ALWAYS primary —
                // tertiary/secondary accents were not contrast-checked ≥3:1 on the
                // surface; paused/queued states stay distinguishable via the status
                // text and track, not via a low-contrast accent.
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    stroke = 4.dp,
                    // v1.1.15 (request: "make the curves little smaller for
                    // downloading progress bar"): amplitude 0.35 = a gentler wave.
                    amplitude = 0.35f,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    // v1.1.7 (pt.13/14): TalkBack label for the progress row
                    contentDescription = if (isPaused) "Paused" else if (isQueued) "Queued" else "Downloading"
                )
                Spacer(Modifier.height(4.dp))
                val progressPct = (progress * 100).toInt()
                val statusText = when {
                    isFailed -> "Download failed — tap retry to restart"
                    isQueued -> "Queued \u2014 waiting for the current download to finish"
                    isPaused -> "Paused"
                    else -> "Downloading\u2026"
                }
                Text(
                    when {
                        isFailed -> statusText
                        isQueued -> statusText
                        else -> "$progressPct% \u2014 $statusText"
                    },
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
                    onClick = {
                        com.trixsearch.hasikit.util.Haptics.tap()
                        when {
                            // v1.1.10: FAILED rows retry instead of offering a dead pause.
                            isFailed -> onRetry()
                            isPaused -> onResume()
                            else -> onPause()
                        }
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        when {
                            isFailed -> Icons.Default.Refresh
                            isPaused -> Icons.Default.PlayArrow
                            else -> Icons.Default.Pause
                        },
                        contentDescription = when {
                            isFailed -> "Retry"
                            isPaused -> "Resume"
                            else -> "Pause"
                        },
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
            // v1.1.15 (request: watched progress "should be shown as line progress
            // bar only, it is looking annoying"): amplitude 0 = dead-straight thin
            // line — only DOWNLOADS keep the wavy indicator.
            if (watchPct > 0f) {
                LinearWavyProgressIndicator(
                    progress = { watchPct },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    stroke = 2.dp,
                    amplitude = 0f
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
                // v1.1.15: watched progress = straight thin LINE (amplitude 0),
                // never a wave — waves are for active downloads only.
                LinearWavyProgressIndicator(
                    progress = { watchPct },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    stroke = 2.dp,
                    amplitude = 0f,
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
// ── v1.1.7 (issue #15 pt.6): History share helpers ──────────────────────────────

private fun shareText(context: android.content.Context, text: String) {
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(android.content.Intent.createChooser(intent, "Share via")) }
}

private fun copyLink(context: android.content.Context, link: String?) {
    if (link.isNullOrBlank()) {
        android.widget.Toast.makeText(context, "No Telegram link for this video", android.widget.Toast.LENGTH_SHORT).show()
        return
    }
    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Telegram Link", link))
    android.widget.Toast.makeText(context, "Link copied", android.widget.Toast.LENGTH_SHORT).show()
}

private fun shareHistoryFile(context: android.content.Context, video: Video) {
    try {
        val file = java.io.File(video.localPath!!)
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "video/*"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            putExtra(android.content.Intent.EXTRA_SUBJECT, video.title)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(android.content.Intent.createChooser(intent, "Share file via"))
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Could not share file: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/**
 * v1.1.7 (issue #15 pt.6): bulk share of the multi-selected History rows —
 * files (via FileProvider) for entries present on device + a text list of
 * Telegram links for the rest, in ONE share sheet (ACTION_SEND_MULTIPLE).
 */
private fun shareHistorySelection(context: android.content.Context, videos: List<Video>) {
    if (videos.isEmpty()) return
    val onDevice = videos.filter { it.isDownloaded && !it.localPath.isNullOrBlank() }
    val uris = onDevice.mapNotNull { v ->
        runCatching {
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", java.io.File(v.localPath!!))
        }.getOrNull()
    }
    val links = videos.filter { !it.telegramLink.isNullOrBlank() }
        .map { v -> "${v.title}: ${v.telegramLink}" }
    val linkText = links.joinToString("\n")
    try {
        val intent = if (uris.isNotEmpty()) {
            android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).apply {
                type = "video/*"
                putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, ArrayList(uris))
                if (linkText.isNotBlank()) putExtra(android.content.Intent.EXTRA_TEXT, linkText)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else if (linkText.isNotBlank()) {
            android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, linkText)
            }
        } else {
            android.widget.Toast.makeText(context, "Nothing shareable in selection", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        context.startActivity(android.content.Intent.createChooser(intent, "Share via"))
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Share failed: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

// ── v1.1.7 (issue #15 pt.26): LOCAL tab — device video imports (VLC model) ──────

@Composable
private fun LocalVideosTab(
    padding: PaddingValues,
    localVideos: List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>,
    onImport: (List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>) -> Unit,
    onRemove: (Long) -> Unit,
    onPlay: (String) -> Unit,
    onRemoveWithUndo: (List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var importDone by remember { mutableIntStateOf(0) }
    // v1.1.16: t() is composable — resolve callback strings ONCE, up here.
    val permNeededMsg = t("local_permission_needed")
    val shareLabel = t("local_share")
    // v1.1.16: multi-select (long-press starts it) + the long-press option menu.
    var selectionMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedIds by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(setOf<Long>()) }
    var menuVideo by remember { mutableStateOf<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity?>(null) }

    fun toggleSelect(id: Long) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
        if (selectedIds.isEmpty()) selectionMode = false
    }

    // 1. Multi-file SAF picker — "select and import the videos"
    val filesPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val entities = uris.mapNotNull { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val name = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "Video"
            val (size, duration) = probeVideo(context, uri)
            com.trixsearch.hasikit.data.local.entities.LocalVideoEntity(
                uri = uri.toString(), title = name, size = size, durationMs = duration, folderName = "Picked"
            )
        }
        if (entities.isNotEmpty()) { onImport(entities); importDone = entities.size }
    }

    // 2. Folder tree picker — "option to select folders to import vidoes" (walked, capped)
    val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            importing = true
            val entities = walkFolderForVideos(context, uri)
            if (entities.isNotEmpty()) {
                onImport(entities)
                importDone = entities.size
            }
            importing = false
        }
    }

    // 3. Whole-device import — "or select full phone to import all videos of the
    // phone". v1.1.16 FIX: READ_MEDIA_VIDEO was missing from the MANIFEST, so the
    // single-permission launcher silently returned denied and NO system prompt
    // ever appeared ("it says permission needed but the prompt is not coming").
    // It is declared now, and the launcher is RequestMultiplePermissions so the
    // Android 14 "Select photos and videos" PARTIAL grant (READ_MEDIA_VISUAL_
    // USER_SELECTED) counts as a yes instead of a dead end.
    val devicePermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                importing = true
                val entities = importAllDeviceVideos(context)
                if (entities.isNotEmpty()) { onImport(entities); importDone = entities.size }
                importing = false
            }
        } else {
            android.widget.Toast.makeText(context, permNeededMsg, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    fun launchDeviceImport() {
        val perms = when {
            android.os.Build.VERSION.SDK_INT >= 34 -> arrayOf(
                android.Manifest.permission.READ_MEDIA_VIDEO,
                android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            android.os.Build.VERSION.SDK_INT >= 33 -> arrayOf(android.Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        devicePermission.launch(perms)
    }

    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
        modifier = Modifier.padding(padding).fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + import actions
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SectionLabel(t("tab_local"), Icons.Default.Folder)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    OutlinedButton(onClick = { runCatching { filesPicker.launch(arrayOf("video/*")) } }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.VideoFile, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("library_local_import_files"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(onClick = { runCatching { folderPicker.launch(null) } }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Folder, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("library_local_import_folder"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { launchDeviceImport() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 0.dp)) {
                    Icon(Icons.Default.PhoneAndroid, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("library_local_import_device"))
                }
                if (importing) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                        com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Importing device videos…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (importDone > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        t("library_local_imported").replace("%1", importDone.toString()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }

        // v1.1.16: multi-select action bar — same pattern as the Downloads tab.
        if (selectionMode && localVideos.isNotEmpty()) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                val allSelected = localVideos.all { it.id in selectedIds }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = {
                        selectedIds = if (allSelected) emptySet() else localVideos.map { it.id }.toSet()
                    }) {
                        Text(
                            if (allSelected) t("deselect_all") else t("select_all"),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Text(
                        t("local_selected_count").replace("%1", selectedIds.size.toString()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = {
                        val doomed = localVideos.filter { it.id in selectedIds }
                        onRemoveWithUndo(doomed)
                        selectionMode = false; selectedIds = emptySet()
                    }) {
                        Icon(Icons.Default.Delete, t("local_remove_selected"), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = { selectionMode = false; selectedIds = emptySet() }) {
                        Icon(Icons.Default.Clear, "Cancel", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }

        if (localVideos.isEmpty()) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Folder, null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                        Spacer(Modifier.height(8.dp))
                        Text(t("library_local_empty"), style = MaterialTheme.typography.titleMedium)
                        Text(t("library_local_empty_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 32.dp))
                    }
                }
            }
        } else {
            items(localVideos, key = { it.id }) { item ->
                val isSelected = item.id in selectedIds
                LocalVideoCard(
                    entity = item,
                    isSelected = isSelected,
                    selectionMode = selectionMode,
                    onClick = {
                        if (selectionMode) toggleSelect(item.id)
                        else onPlay(item.uri)
                    },
                    onLongClick = {
                        if (selectionMode) toggleSelect(item.id)
                        else { selectionMode = true; selectedIds = setOf(item.id) }
                    }
                )
            }
        }
    }

    // v1.1.16: long-press option menu — same idea as the Home/Library sheet.
    menuVideo?.let { video ->
        AlertDialog(
            onDismissRequest = { menuVideo = null },
            icon = { Icon(Icons.Default.SmartDisplay, null) },
            title = {
                Text(
                    video.title,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column {
                    DropdownMenuItem(
                        text = { Text(t("action_play")) },
                        leadingIcon = { Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)) },
                        onClick = { menuVideo = null; onPlay(video.uri) }
                    )
                    DropdownMenuItem(
                        text = { Text(t("local_select")) },
                        leadingIcon = { Icon(Icons.Default.Checklist, null, Modifier.size(18.dp)) },
                        onClick = {
                            selectionMode = true
                            selectedIds = setOf(video.id)
                            menuVideo = null
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(t("local_share")) },
                        leadingIcon = { Icon(Icons.Default.Share, null, Modifier.size(18.dp)) },
                        onClick = {
                            menuVideo = null
                            runCatching {
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "video/*"
                                    putExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri.parse(video.uri))
                                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(android.content.Intent.createChooser(send, shareLabel))
                            }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(t("library_local_remove"), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.Delete, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuVideo = null
                            onRemoveWithUndo(listOf(video))
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { menuVideo = null }) { Text(t("cancel")) } }
        )
    }
}

/**
 * v1.1.16 — the Local-tab card: a real THUMBNAIL (frame from the video itself,
 * exactly like downloaded files render their local frames), duration chip,
 * folder + size line, check overlay in selection mode.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalVideoCard(
    entity: com.trixsearch.hasikit.data.local.entities.LocalVideoEntity,
    isSelected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Column {
            Box(modifier = Modifier.fillMaxWidth().height(104.dp)) {
                // Real frame thumbnail — VideoThumbnail extracts a frame from the
                // content:// URI itself (the same path downloaded videos use).
                com.trixsearch.hasikit.ui.screens.home.VideoThumbnail(
                    url = null,
                    localVideoPath = entity.uri,
                    modifier = Modifier.fillMaxSize()
                )
                if (entity.durationMs > 0) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    ) {
                        Text(
                            formatTime(entity.durationMs),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (selectionMode) {
                    Icon(
                        if (isSelected) Icons.Default.CheckCircle else Icons.Default.CheckBoxOutlineBlank,
                        null,
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    entity.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    buildString {
                        if (entity.folderName.isNotBlank()) append(entity.folderName)
                        if (entity.size > 0) append(if (isEmpty()) "" else "  •  ").append(formatBytes(entity.size))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Display name of a content URI via ContentResolver (null-safe). */
private fun queryDisplayName(context: android.content.Context, uri: android.net.Uri): String? = runCatching {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
    }
}.getOrNull()

/**
 * (size, durationMs) of a video URI. v1.1.16: SIZE comes from OpenableColumns
 * (the old version hard-coded 0 for size, so imported files never showed a
 * size); duration from MediaMetadataRetriever. 0s on failure.
 */
private fun probeVideo(context: android.content.Context, uri: android.net.Uri): Pair<Long, Long> = runCatching {
    val size = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
        if (idx >= 0 && cursor.moveToFirst()) cursor.getLong(idx) else 0L
    } ?: 0L
    val retriever = android.media.MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        Pair(size, duration)
    } finally {
        retriever.release()
    }
}.getOrDefault(Pair(0L, 0L))

/**
 * Walks a picked SAF tree for video files (cap: 400 files / 4 levels deep) and
 * returns reference entities — nothing is copied, exactly like VLC's import.
 */
private fun walkFolderForVideos(
    context: android.content.Context,
    treeUri: android.net.Uri
): List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity> {
    val result = mutableListOf<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>()
    runCatching {
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val stack = ArrayDeque<Pair<androidx.documentfile.provider.DocumentFile, Int>>()
        stack.addLast(root to 0)
        while (stack.isNotEmpty() && result.size < 400) {
            val (dir, depth) = stack.removeLast()
            if (depth > 4) continue
            dir.listFiles().forEach { doc ->
                when {
                    doc.isDirectory -> stack.addLast(doc to depth + 1)
                    doc.isFile && doc.name?.substringAfterLast('.', "")?.lowercase() in VIDEO_EXTENSIONS -> {
                        val uri = doc.uri
                        val (size, duration) = probeVideo(context, uri)
                        result.add(
                            com.trixsearch.hasikit.data.local.entities.LocalVideoEntity(
                                uri = uri.toString(),
                                title = doc.name ?: "Video",
                                size = size.takeIf { it > 0 } ?: doc.length(),
                                durationMs = duration,
                                folderName = root.name ?: "Folder"
                            )
                        )
                    }
                }
            }
        }
    }.onFailure {
        android.util.Log.w("LocalImport", "folder walk failed: ${it.message}")
    }
    return result
}

private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "m4v", "avi", "3gp", "ts", "flv", "wmv", "mpg", "mpeg")

/** MediaStore query for EVERY video on the phone (permission-gated). */
private fun importAllDeviceVideos(
    context: android.content.Context
): List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity> {
    val result = mutableListOf<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>()
    runCatching {
        val collection = if (android.os.Build.VERSION.SDK_INT >= 29)
            android.provider.MediaStore.Video.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL)
        else android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            android.provider.MediaStore.Video.Media._ID,
            android.provider.MediaStore.Video.Media.DISPLAY_NAME,
            android.provider.MediaStore.Video.Media.SIZE,
            android.provider.MediaStore.Video.Media.DURATION,
            android.provider.MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        )
        context.contentResolver.query(collection, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Video.Media.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Video.Media.SIZE)
            val durCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Video.Media.DURATION)
            val bucketCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = android.content.ContentUris.withAppendedId(collection, id)
                result.add(
                    com.trixsearch.hasikit.data.local.entities.LocalVideoEntity(
                        uri = uri.toString(),
                        title = cursor.getString(nameCol) ?: "Video",
                        size = cursor.getLong(sizeCol),
                        durationMs = cursor.getLong(durCol),
                        folderName = cursor.getString(bucketCol) ?: "Device"
                    )
                )
            }
        }
    }.onFailure {
        android.util.Log.w("LocalImport", "device import failed: ${it.message}")
    }
    return result
}
