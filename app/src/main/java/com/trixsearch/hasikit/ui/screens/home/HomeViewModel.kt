package com.trixsearch.hasikit.ui.screens.home

import com.trixsearch.hasikit.data.local.entities.FavoriteEntity
import com.trixsearch.hasikit.data.local.entities.WatchLaterEntity
import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trixsearch.hasikit.BuildConfig
import com.trixsearch.hasikit.domain.model.DownloadState
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.domain.model.WatchProgress
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.download.HasikitDownloadManager
import com.trixsearch.hasikit.telegram.config.TelegramSource
import com.trixsearch.hasikit.telegram.config.TelegramSourceConfig
import com.trixsearch.hasikit.telegram.domain.model.AuthState
import com.trixsearch.hasikit.telegram.domain.model.TelegramMedia
import com.trixsearch.hasikit.telegram.domain.repository.TelegramAuthRepository
import com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.search.SearchEngine
import com.trixsearch.hasikit.util.GlobalSearchPrefs
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.TdApi
import kotlin.coroutines.resume
import com.trixsearch.hasikit.update.AppUpdate
import com.trixsearch.hasikit.update.AppUpdateChecker
import com.trixsearch.hasikit.ui.screens.settings.settingsDataStore
import java.util.Collections
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

private const val TAG = "HomeViewModel"
// v1.1.12: the "update available" system notification (Updates screen toggle)
private const val UPDATE_CHANNEL_ID = "hasikit_updates"
private const val UPDATE_NOTIFICATION_ID = 2_200_000
private const val PAGE_SIZE = 25
private const val PREFETCH_THRESHOLD = 10
// v1.1.17: how many consecutive media-less pages loadMore walks past before it
// gives up for this call (info-post stretches inside big channels).
private const val MAX_EMPTY_PAGE_SKIPS = 5
private const val AUTO_REFRESH_SECONDS = 60L

data class SourcePage(
    val source: TelegramSource,
    val chatId: Long,
    val media: List<TelegramMedia>,
    val lastMessageId: Long,
    val hasMore: Boolean,
    // PDF fix: real Telegram chat title (GetChat) so the filter chips show the
    // channel's actual name instead of the configured seed display name.
    val chatTitle: String? = null
)

/** Filter chip entry — chatId is the stable filter key, title is what the user sees. */
data class SourceFilter(val chatId: Long, val title: String)

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val repository: VideoRepository,
    private val downloadManager: HasikitDownloadManager,
    private val channelRepository: TelegramChannelRepository,
    // v1.1.3: global search (SearchMessages across all chats) — Beta
    private val telegramClientService: TelegramClientService,
    private val authRepository: TelegramAuthRepository,
    private val sourceConfig: TelegramSourceConfig,
    // v1.1.2: persisted search history (shown under the search bar, size 3..25)
    private val searchHistoryManager: com.trixsearch.hasikit.search.SearchHistoryManager
) : ViewModel() {

    private val _sourcePages = MutableStateFlow<List<SourcePage>>(emptyList())
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _noAccessMessage = MutableStateFlow<String?>(null)
    val noAccessMessage: StateFlow<String?> = _noAccessMessage

    private val _thumbnailCache = MutableStateFlow<Map<Long, String?>>(emptyMap())

    // PDF fix: filter by chatId (stable) instead of display name (collides/drifts).
    private val _selectedSourceFilter = MutableStateFlow<Long?>(null)
    val selectedSourceFilter: StateFlow<Long?> = _selectedSourceFilter

    // PDF fix: filter chips use the resolved Telegram chat title, falling back
    // to the configured display name only when GetChat fails.
    // v1.1.2: only sources with actual content are offered as filters — a channel whose
    // entire content was removed disappears from the home screen chips. With exactly
    // ONE content source left, the UI shows just that channel (no "All Sources" button).
    val availableSources: StateFlow<List<SourceFilter>> = _sourcePages
        .map { pages ->
            // v1.1.2: empty channels drop out of the chips (a source whose whole content
            // was removed disappears from the home screen), and the UI special-cases the
            // single-content-channel case (only that channel's chip, no "All Sources").
            pages.filter { it.media.isNotEmpty() }
                .map { SourceFilter(chatId = it.chatId, title = it.chatTitle ?: it.source.displayName) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setSourceFilter(chatId: Long?) {
        _selectedSourceFilter.value = chatId
    }

    val downloadTasks = downloadManager.downloadTasks

    // W11 fix: keyed selector — items subscribe to THEIR task only; a progress tick for
    // one download no longer recomposes every visible card (was a whole-map read per item).
    fun downloadTaskFlow(videoId: String): Flow<com.trixsearch.hasikit.domain.model.DownloadTask?> =
        downloadManager.downloadTasks
            .map { it[videoId] }
            .distinctUntilChanged()

    // P2 Continue Watching fix: single JOIN query (getContinueWatching) instead of the
    // N+1 pattern (getAllWatchProgress + getVideoById per row inside a map). Entries
    // whose downloaded file vanished from disk are dropped; since W7 made every item
    // streamable, only truly-dead localPath entries get pruned.
    val continueWatching: StateFlow<List<Pair<Video, WatchProgress>>> =
        repository.getContinueWatching(limit = 10)
            .map { rows ->
                rows.mapNotNull { (video, progress) ->
                    val fileExists = video.localPath?.let { java.io.File(it).exists() } ?: false
                    val effectivelyDownloaded = video.isDownloaded && fileExists
                    if (!video.isStreamable && !effectivelyDownloaded && video.localPath != null) {
                        Log.d(TAG, "continueWatching: pruning dead local entry videoId=${video.id}")
                        viewModelScope.launch(Dispatchers.IO) { repository.deleteWatchProgress(video.id) }
                        return@mapNotNull null
                    }
                    val corrected = if (video.isDownloaded && !fileExists) {
                        video.copy(isDownloaded = false, localPath = null)
                    } else video
                    corrected to progress
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val videos: StateFlow<List<Video>> = combine(
        combine(_sourcePages, _thumbnailCache, _selectedSourceFilter) { pages, thumbCache, filter ->
            Triple(pages, thumbCache, filter)
        },
        combine(repository.getAllVideos(), downloadManager.downloadTasks) { dbVideos, tasks ->
            Pair(dbVideos, tasks)
        }
    ) { triple, pair ->
        val pages = triple.first
        val thumbCache = triple.second
        val sourceFilter = triple.third
        val dbVideos = pair.first
        val downloadTasks = pair.second
        val dbById = dbVideos.associateBy { it.id }
        val filteredPages = if (sourceFilter == null) pages else pages.filter { it.chatId == sourceFilter }
        val seenFileIds = mutableSetOf<Long>()
        val seenTitleSize = mutableSetOf<String>()
        // v1.1.17 SRT: .srt channel documents are collected here (never rendered as
        // videos) and paired with the movie files AFTER the list is built — exact
        // base-name twins plus the same-runtime variants (SubtitleMatcher).
        val channelSubtitles = mutableListOf<com.trixsearch.hasikit.util.SubtitleMatcher.Subtitle>()
        val built = filteredPages.flatMap { page ->
            page.media.mapNotNull { media ->
                if (media.isSubtitle) {
                    if (media.fileId != 0L) {
                        channelSubtitles += com.trixsearch.hasikit.util.SubtitleMatcher.Subtitle(
                            fileName = media.fileName,
                            fileId = media.fileId.toString()
                        )
                    }
                    return@mapNotNull null
                }
                val id = "${media.channelId}_${media.messageId}"
                if (media.fileId != 0L && !seenFileIds.add(media.fileId)) return@mapNotNull null
                val titleSizeKey = "${media.title.lowercase().trim()}_${media.size}"
                if (!seenTitleSize.add(titleSizeKey)) return@mapNotNull null
                val db = dbById[id]
                val task = downloadTasks[id]
                val isDownloaded = db?.isDownloaded == true || task?.state == DownloadState.COMPLETED
                val localPath = db?.localPath ?: task?.localPath
                val downloadProgress = when {
                    isDownloaded -> 1f
                    task != null -> task.progress
                    else -> 0f
                }
                val thumbnail = thumbCache[media.thumbnailFileId] ?: db?.thumbnail
                // Build Telegram message link: https://t.me/c/{positiveChannelId}/{messageId}
                // channelId is negative for supergroups/channels; strip the -100 prefix for the link
                val positiveChannelId = if (media.channelId < 0) -(media.channelId + 1_000_000_000_000L) else media.channelId
                val tgLink = "https://t.me/c/$positiveChannelId/${media.messageId}"
                Video(
                    id = id,
                    title = media.title.ifBlank { media.fileName },
                    thumbnail = thumbnail,
                    videoUrl = "",
                    telegramFileId = media.fileId.toString(),
                    duration = media.duration.toLong() * 1000L,
                    size = media.size,
                    localPath = localPath,
                    isDownloaded = isDownloaded,
                    downloadProgress = downloadProgress,
                    sourceLabel = page.chatTitle ?: page.source.displayName,
                    isStreamable = media.isStreamable,
                    // v1.1.2: carry the raw file name/caption/upload date + the channel
                    // info message above the file (fileName/caption were dropped before,
                    // which starved "Recently Added" and the info dialog).
                    fileName = media.fileName,
                    caption = media.caption,
                    telegramLink = tgLink,
                    uploadDate = media.uploadDate,
                    infoText = media.infoText,
                    infoUrl = media.infoUrl,
                    // v1.1.17 SRT: the already-downloaded companion subtitle path (if any)
                    subtitlePath = db?.subtitlePath,
                    // v1.1.18: the uploader's SEASON marker line above the file
                    // (sticker/format detection) — MediaGrouping's fallback season.
                    seasonHint = media.seasonHint
                )
            }
        }
        com.trixsearch.hasikit.util.SubtitleMatcher.attach(built, channelSubtitles)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ── v1.1.7 (issue #15 pt.3 + pt.4): SEARCH RESULTS CATALOG ──────────────────
    // Telegram search hits that are NOT yet in the feed stay resolvable by the
    // Player through this overlay: the old NavGraph fallback parsed the MESSAGE id
    // out of the videoId and handed it to ExoPlayer as a FILE id, so clicking a
    // search-only result opened a dead player ("mistakenly click on that file it
    // opens to watch whether downloaded or not"). The Search screen pushes its
    // merged results here; sessionCatalog = feed + search-only items, and it
    // ALSO preserves the results across back navigation / tab switches because
    // the overlay lives in this NavGraph-scoped ViewModel ("the search results
    // are not gone … save those results").
    private val _searchOverlay = MutableStateFlow<List<Video>>(emptyList())

    /** Feed + cached search results — the catalog the Player resolves videoIds against. */
    val sessionCatalog: StateFlow<List<Video>> = combine(videos, _searchOverlay) { feed, overlay ->
        val feedIds = feed.map { it.id }.toSet()
        feed + overlay.filter { it.id !in feedIds }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Called by the Search screen with its merged local+Telegram results. */
    fun cacheSearchResults(results: List<Video>) {
        // Keep the last ~120 unique-by-id results — enough for any realistic
        // search session, bounded so a huge result set can't bloat the catalog.
        _searchOverlay.value = results.distinctBy { it.id }.take(120)
    }

    /** v1.1.7: clear the search overlay when the user resets the search flow. */
    fun clearSearchCatalog() {
        _searchOverlay.value = emptyList()
    }

    /**
     * v1.1.9: DB fallback for the external-player gate — resolves videos the
     * session catalog does not have (Library rows, search hits from a previous
     * session) so "Use External Player" works from EVERY screen, not only the
     * Home feed (the "still opens in its own player" bug).
     */
    suspend fun videoById(videoId: String): Video? = repository.getVideoById(videoId)

    // ── v1.1.9: SEARCH STATE HOISTED INTO THE VIEWMODEL ─────────────────────────
    // The query used to be `remember { mutableStateOf("") }` INSIDE HomeScreen — a
    // composable-local that DIED on every tab switch (bottom nav saves/restores the
    // back-stack state, but plain `remember` content does not survive). Moving the
    // query here means the ViewModel (NavGraph-scoped, alive for the whole session)
    // keeps it: switch to Library/Settings and back — the search bar text AND the
    // results are exactly where the user left them.
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    /** Restores/sets the search text from the Home screen — survives tab switches. */
    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        // drive the search pipeline through the same debounced path as before
        if (query.isBlank()) clearSearch() else searchTelegram(query)
    }

    /**
     * v1.1.18 (Metrolist parity — recents record ONLY what was actually searched):
     * an EXPLICIT submit (IME Search key / a recent chip tap). Runs the search AND
     * writes the history entry; plain typing keeps previewing without recording.
     */
    fun submitSearchQuery(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        setSearchQuery(q)
        viewModelScope.launch {
            if (q.length >= 3) searchHistoryManager.add(q)
        }
    }

    // Guard against concurrent loadAllSources calls — auth collect and userSources collect
    // can both fire simultaneously on startup causing duplicate getChannelMedia requests
    @Volatile private var isLoadingAllSources = false

    // Startup retry flag — TDLib sometimes returns only 1 message on first cold start
    // because the local message database hasn't fully loaded yet. We detect this and
    // schedule a single retry after a short delay to get the real first page.
    @Volatile private var startupRetryScheduled = false

    // ── PDF-requested features ─────────────────────────────────────────────────
    // In-app update (Metrolist-style): soft prompt for 1.x→1.y, force on major bump.
    private val _availableUpdate = MutableStateFlow<AppUpdate?>(null)
    val availableUpdate: StateFlow<AppUpdate?> = _availableUpdate

    /** Main channel gate: non-null → user is not a member → show the Join popup. */
    data class MainChannelGate(val inviteLink: String, val channelTitle: String)

    private val _mainChannelGate = MutableStateFlow<MainChannelGate?>(null)
    val mainChannelGate: StateFlow<MainChannelGate?> = _mainChannelGate

    // v1.1.4: IN-APP join state for the gate popup (TDLib join, no Chrome)
    sealed class JoinState {
        object Idle : JoinState()
        object Joining : JoinState()
        object Joined : JoinState()
        data class Failed(val reason: String) : JoinState()
    }
    private val _joinState = MutableStateFlow<JoinState>(JoinState.Idle)
    val joinState: StateFlow<JoinState> = _joinState

    /** TMDB/IMDb info generated on demand from the long-press menu. */
    sealed interface TmdbState {
        data object Idle : TmdbState
        data object Loading : TmdbState
        data class Ready(val text: String) : TmdbState
        data class Failed(val message: String) : TmdbState
    }

    private val _tmdbState = MutableStateFlow<TmdbState>(TmdbState.Idle)
    val tmdbState: StateFlow<TmdbState> = _tmdbState

    /** Chats the user can forward a video into (loaded on demand). */
    private val _forwardTargets = MutableStateFlow<List<TelegramChannelRepository.ForwardTarget>?>(null)
    val forwardTargets: StateFlow<List<TelegramChannelRepository.ForwardTarget>?> = _forwardTargets

    private val _forwardResult = MutableStateFlow<String?>(null)
    val forwardResult: StateFlow<String?> = _forwardResult

    fun clearForwardResult() { _forwardResult.value = null }

    @Volatile private var mainChannelChecked = false

    init {
        // v1.1.19 FIX ("updates are not detecting automatically in the app"): the
        // startup check used to wait for AuthState.Authenticated — a slow/hung
        // Telegram session restore meant NO update check that whole session.
        // Metrolist checks at app start unconditionally; the update feed is a
        // plain GitHub call with nothing to do with Telegram auth, so it runs
        // immediately when the Home ViewModel (the start destination) is created.
        checkForUpdate()
        viewModelScope.launch {
            authRepository.authState.collect { state ->
                if (state is AuthState.Authenticated) {
                    if (_sourcePages.value.isEmpty() && !isLoadingAllSources) {
                        loadAllSources(isStartup = true)
                        if (AUTO_REFRESH_SECONDS > 0) startAutoRefresh()
                    }
                    // PDF: run once per ViewModel lifetime — channel gate + the
                    // periodic update watcher.
                    if (!mainChannelChecked) {
                        mainChannelChecked = true
                        watchForDayChange()
                        checkMainChannelGate()
                    }
                }
            }
        }
        viewModelScope.launch {
            sourceConfig.userSourcesFlow.drop(1).collect {
                if (authRepository.authState.value is AuthState.Authenticated && !isLoadingAllSources) {
                    loadAllSources(isStartup = false)
                }
            }
        }
        // Bug fix #4: observe thumbnailCacheVersion — reload thumbnails when cache is cleared from Settings
        viewModelScope.launch {
            downloadManager.thumbnailCacheVersion.drop(1).collect {
                Log.d(TAG, "[THUMBNAIL] thumbnailCacheVersion changed — invalidating and reloading")
                invalidateAndReloadThumbnails()
            }
        }
    }

    // Auto-refresh: polls for new content at the top without disturbing scroll position
    private fun startAutoRefresh() {
        viewModelScope.launch {
            while (true) {
                delay(AUTO_REFRESH_SECONDS * 1000L)
                if (authRepository.authState.value !is AuthState.Authenticated) continue
                val currentPages = _sourcePages.value
                if (currentPages.isEmpty()) continue
                val allSources = buildList {
                    addAll(sourceConfig.officialSources)
                    addAll(sourceConfig.userSourcesFlow.first())
                }
                val updatedPages = currentPages.map { existingPage ->
                    val source = allSources.find { it.displayName == existingPage.source.displayName }
                        ?: return@map existingPage
                    val freshPage = channelRepository.getChannelMedia(existingPage.chatId, 0L, PAGE_SIZE)
                        .getOrNull()?.media ?: return@map existingPage
                    val existingIds = existingPage.media.map { it.messageId }.toSet()
                    val newItems = freshPage.filter { it.messageId !in existingIds }
                    if (newItems.isEmpty()) return@map existingPage
                    Log.i(TAG, "autoRefresh: ${newItems.size} new items for source=${source.displayName}")
                    existingPage.copy(media = newItems + existingPage.media)
                }
                _sourcePages.value = updatedPages
                fetchThumbnails(updatedPages.flatMap { it.media })
            }
        }
    }

    private fun loadAllSources(isStartup: Boolean = false) {
        viewModelScope.launch {
            loadAllSourcesBlocking(isStartup)
        }
    }

    /**
     * v1.1.17 (DRY): the loadAllSources BODY as a plain suspend function — the
     * fire-and-forget [loadAllSources] wrapper launches it, while the pull-to-
     * refresh [refresh] awaits it so the Chromium-style spinner runs exactly as
     * long as the reload does. coroutineScope provides the parallel-async scope
     * the old viewModelScope.launch block used to give.
     */
    private suspend fun loadAllSourcesBlocking(isStartup: Boolean = false): Unit = coroutineScope {
        if (isLoadingAllSources) return@coroutineScope
        isLoadingAllSources = true
        _isLoading.value = true
        _error.value = null
        _noAccessMessage.value = null

        // [FEED_STARTUP] log source fetch start
        Log.d(TAG, "[FEED_STARTUP] loadAllSources start isStartup=$isStartup")

        val allSources = buildList {
            addAll(sourceConfig.officialSources)
            addAll(sourceConfig.userSourcesFlow.first())
        }
        Log.d(TAG, "[FEED_STARTUP] sources=${allSources.map { it.displayName }}")

        val resolvedPages = allSources.map { source ->
            async {
                val chatId = channelRepository.resolveSource(source)
                    .onSuccess { id ->
                        Log.i(TAG, "Resolved source '${source.displayName}' chatId=$id")
                    }
                    .onFailure { e ->
                        Log.w(TAG, "Cannot access source '${source.displayName}': ${e.message}")
                    }
                    .getOrNull() ?: return@async null
                // PDF fix: resolve the real chat title once per source so the
                // filter chip and card labels show the channel's actual name.
                val realTitle = channelRepository.getChatTitle(chatId).getOrNull()
                loadPage(source, chatId, reset = true, chatTitle = realTitle)
            }
        }.awaitAll().filterNotNull()
            // Two source entries can resolve to the same chat (e.g. seed
            // "@testhasikit" and its numeric chat id "-1001420355232", or an
            // env-configured channel that duplicates a seed) — keep one feed
            // page per chat.
            .distinctBy { it.chatId }

        // v1.1.2 re-login fix: right after AuthorizationStateReady TDLib is still
        // reopening its chat database — GetChats/GetChat/CreateSupergroupChat can
        // transiently fail for every source, which produced the "you currently do
        // not have access" dead end after logging out and back in (content only
        // appeared after a full restart). Warm the chat list and retry a few times
        // before declaring no access.
        var resolved = resolvedPages
        var attempts = 0
        while (resolved.isEmpty() && attempts < 3 &&
            authRepository.authState.value is AuthState.Authenticated && isActive
        ) {
            attempts++
            Log.w(TAG, "[FEED_STARTUP] all sources failed on pass $attempts — warming chat list and retrying in ${attempts * 2}s")
            runCatching { channelRepository.getForwardableChats(50) } // forces GetChats round trip
            kotlinx.coroutines.delay(attempts * 2000L)
            val retryPages = allSources.map { source ->
                async {
                    val chatId = channelRepository.resolveSource(source).getOrNull() ?: return@async null
                    val realTitle = channelRepository.getChatTitle(chatId).getOrNull()
                    loadPage(source, chatId, reset = true, chatTitle = realTitle)
                }
            }.awaitAll().filterNotNull().distinctBy { it.chatId }
            resolved = retryPages
        }

        if (resolved.isEmpty()) {
            _noAccessMessage.value = "You currently do not have access to any Hasikit content sources."
        } else {
            // Set pages first so videos StateFlow emits immediately with the full first page
            _sourcePages.value = resolved
            invalidateResultCache()
            // Fetch thumbnails in background — feed is already visible while thumbnails load
            fetchThumbnails(resolved.flatMap { it.media })
        }

        val totalFetched = resolved.sumOf { it.media.size }
        Log.d(TAG, "[FEED_STARTUP] loadAllSources complete: sources=${resolved.size} totalVideos=$totalFetched")

        // isLoading=false only after pages are set so skeleton shows until data is ready.
        // Keep isLoading=true during startup retry so skeleton stays visible until full feed loads.
        if (isStartup && !startupRetryScheduled && totalFetched < PAGE_SIZE && resolved.isNotEmpty()) {
            startupRetryScheduled = true
            Log.d(TAG, "[FEED_STARTUP] cold-start undercount detected (got $totalFetched < $PAGE_SIZE) — scheduling retry in 2s")
            // Do NOT set isLoading=false yet — keep skeleton visible during retry
            delay(2000L)
            Log.d(TAG, "[FEED_STARTUP] retry firing")
            isLoadingAllSources = false
            loadAllSourcesBlocking(isStartup = false)
            return@coroutineScope
        }

        _isLoading.value = false
        isLoadingAllSources = false
    }

    private suspend fun loadPage(
        source: TelegramSource,
        chatId: Long,
        reset: Boolean,
        chatTitle: String? = null
    ): SourcePage? {
        val existing = if (reset) null else _sourcePages.value.find { it.chatId == chatId }
        val offsetId = if (reset) 0L else existing?.lastMessageId ?: 0L
        if (existing != null && !existing.hasMore && !reset) {
            Log.d(TAG, "loadPage '${source.displayName}' hasMore=false, skipping")
            return existing
        }
        Log.d(TAG, "loadPage '${source.displayName}' chatId=$chatId offsetId=$offsetId reset=$reset")

        return channelRepository.getChannelMedia(chatId, offsetId, PAGE_SIZE)
            .getOrNull()
            ?.let { fetched ->
                val page = fetched.media
                val allMedia = if (reset) page else (existing?.media ?: emptyList()) + page
                // v1.1.17 FIX (pagination dead-end): the cursor is the OLDEST RAW
                // message id (info/text posts included, straight from the repo) —
                // the old media-only min() never advanced on pages without playable
                // media, so the feed refetched the same offset forever.
                val oldestMessageId = fetched.oldestRawMessageId
                // hasMore based on rawCount so non-video messages don't prematurely stop pagination
                val hasMore = fetched.rawCount >= PAGE_SIZE
                Log.d(TAG, "loadPage '${source.displayName}' fetched=${page.size} raw=${fetched.rawCount} total=${allMedia.size} oldestMsgId=$oldestMessageId hasMore=$hasMore")

                // W5 fix: index every fetched feed page into Room (videos + FTS4) so local
                // Stage-1 search returns real hits. Previously only explicitly interacted
                // videos (favorite/watch-later/download) were ever inserted.
                // v1.1.15: index under the REAL chat title when TDLib resolved it — the
                // placeholder config name ("Test hasikit channel…") was leaking into the
                // Library / info-sheet "Channel" rows for every indexed video.
                indexFeedMedia(page, source.displayName, chatTitle ?: existing?.chatTitle)

                SourcePage(
                    source = source,
                    chatId = chatId,
                    media = allMedia,
                    lastMessageId = oldestMessageId,
                    hasMore = hasMore,
                    chatTitle = chatTitle
                )
            }
    }

    // W5: map TelegramMedia → Video rows and upsert them into the local index (Room + FTS).
    // v1.1.15: carries the name-gated info fields into Room (previously dropped
    // here, so every re-index wiped what "View Info" had persisted) and prefers
    // the resolved chat title over the configured display name.
    private suspend fun indexFeedMedia(
        media: List<TelegramMedia>,
        sourceDisplayName: String,
        chatTitle: String?
    ) {
        if (media.isEmpty()) return
        val label = chatTitle?.takeIf { it.isNotBlank() } ?: sourceDisplayName
        try {
            val rows = media.map { m ->
                Video(
                    id = "${m.channelId}_${m.messageId}",
                    title = m.title.ifBlank { m.fileName },
                    thumbnail = null, // resolved lazily by fetchThumbnails
                    videoUrl = "",
                    telegramFileId = m.fileId.toString(),
                    duration = m.duration.toLong() * 1000L,
                    size = m.size,
                    sourceLabel = label,
                    isStreamable = m.isStreamable,
                    fileName = m.fileName,
                    caption = m.caption,
                    uploadDate = m.uploadDate,
                    infoText = m.infoText,
                    infoUrl = m.infoUrl
                )
            }
            repository.indexFeedVideos(rows)
            Log.d(TAG, "[FEED_INDEX] indexed ${rows.size} items from '$label' into Room+FTS")
        } catch (e: Exception) {
            Log.w(TAG, "[FEED_INDEX] failed: ${e.message}")
        }
    }

    val prefetchThreshold: Int get() = PREFETCH_THRESHOLD

    fun loadMore() {
        if (_isLoadingMore.value) return
        val pages = _sourcePages.value
        val totalLoaded = pages.sumOf { it.media.size }
        val hasMoreAny = pages.any { it.hasMore }
        Log.d(TAG, "loadMore called: totalLoaded=$totalLoaded hasMore=$hasMoreAny pages=${pages.size}")
        pages.forEach { page ->
            Log.d(TAG, "  source='${page.source.displayName}' loaded=${page.media.size} lastMessageId=${page.lastMessageId} hasMore=${page.hasMore}")
        }
        if (!hasMoreAny) {
            Log.d(TAG, "loadMore: no more pages available, skipping")
            return
        }
        viewModelScope.launch {
            _isLoadingMore.value = true
            val updated = pages.map { page ->
                if (!page.hasMore) return@map page
                Log.d(TAG, "Fetching next page for '${page.source.displayName}' cursor=${page.lastMessageId}")
                // v1.1.17 (pagination keeps moving): a page that yields ZERO new
                // playable items (a stretch of info/text posts) no longer stalls
                // the feed — keep fetching older pages, up to MAX_EMPTY_PAGE_SKIPS
                // in a row, until real content arrives or the channel ends.
                var result = loadPage(page.source, page.chatId, reset = false, chatTitle = page.chatTitle) ?: page
                var emptySkips = 0
                while (result.media.size == page.media.size && result.hasMore && emptySkips < MAX_EMPTY_PAGE_SKIPS) {
                    emptySkips++
                    Log.d(TAG, "loadMore: page with no new media for '${page.source.displayName}' — fetching older (skip $emptySkips)")
                    result = loadPage(page.source, page.chatId, reset = false, chatTitle = page.chatTitle) ?: result
                }
                Log.d(TAG, "After fetch '${page.source.displayName}': loaded=${result.media.size} newCursor=${result.lastMessageId} hasMore=${result.hasMore}")
                result
            }
            _sourcePages.value = updated
            val newTotal = updated.sumOf { it.media.size }
            Log.d(TAG, "loadMore complete: totalLoaded=$newTotal")
            fetchThumbnails(updated.flatMap { it.media })
            _isLoadingMore.value = false
        }
    }

    /** v1.1.17: true while a MANUAL (pull-to-refresh) reload runs — drives the
     *  Chromium-style spinner. Unlike [isLoading] it does not depend on the feed
     *  being non-empty (the old `isLoading && videos.isNotEmpty()` could never be
     *  true during a refresh because refresh() empties the feed first). */
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing

    fun refresh() {
        // Reset both guards so a manual refresh always fetches fresh data
        isLoadingAllSources = false
        startupRetryScheduled = false
        // v1.1.17: a MANUAL refresh (pull-to-refresh) means "reload the page"
        // Chromium-style — the in-memory THUMBNAIL cache is dropped too, so
        // covers whose thumbnail fetch failed earlier (TDLib busy / flood limit)
        // get a real second chance instead of showing the placeholder forever.
        _thumbnailCache.value = emptyMap()
        _failedThumbnails.value = emptySet()
        _isRefreshing.value = true
        _sourcePages.value = emptyList()
        viewModelScope.launch {
            try {
                loadAllSourcesBlocking(isStartup = false)
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    // P1/W11 fix: thumbnails are fetched in PARALLEL (Semaphore cap 4 — was a strictly
    // sequential forEach of TDLib calls), and the thumbnail cache StateFlow is flushed in
    // BATCHES (every 8 arrivals + one final) instead of once per thumbnail — the old
    // O(N²) total recombine churn was the feed's biggest recomposition storm.
    //
    // v1.1.17 ("some file covers never load, even after refreshing"): each thumbnail
    // now gets ONE immediate retry (TDLib thumbnail downloads fail spuriously under
    // load), and a twice-failed id lands in a negative cache so it stops burning
    // requests on every loadMore — until the user PULL-TO-REFRESHES or clears the
    // thumbnail cache, which wipes the negative cache and gives every cover a fresh
    // chance (Chromium reload semantics).
    private val _failedThumbnails = MutableStateFlow<Set<Long>>(emptySet())

    private fun fetchThumbnails(mediaList: List<TelegramMedia>) {
        viewModelScope.launch(Dispatchers.IO) {
            val toFetch = mediaList
                .filter {
                    it.thumbnailFileId != null &&
                        !_thumbnailCache.value.containsKey(it.thumbnailFileId) &&
                        it.thumbnailFileId !in _failedThumbnails.value
                }
                .distinctBy { it.thumbnailFileId }
            if (toFetch.isEmpty()) return@launch

            val semaphore = kotlinx.coroutines.sync.Semaphore(4)
            val batch = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, String?>>()

            coroutineScope {
                toFetch.map { media ->
                    launch {
                        semaphore.withPermit {
                            val fileId = media.thumbnailFileId ?: return@withPermit
                            var path = channelRepository.downloadThumbnail(fileId)
                            if (path == null) {
                                kotlinx.coroutines.delay(800)
                                path = channelRepository.downloadThumbnail(fileId)
                            }
                            Log.d(TAG, "[THUMBNAIL] fetched fileId=$fileId path=$path")
                            if (path != null) {
                                batch.add(fileId to path)
                                if (batch.size >= 8) flushThumbnailBatch(batch)
                            } else {
                                _failedThumbnails.update { it + fileId }
                            }
                        }
                    }
                }
            }
            flushThumbnailBatch(batch)
        }
    }

    private fun flushThumbnailBatch(batch: java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, String?>>) {
        val entries = mutableMapOf<Long, String?>()
        while (true) {
            val e = batch.poll() ?: break
            entries[e.first] = e.second
        }
        if (entries.isEmpty()) return
        _thumbnailCache.value = _thumbnailCache.value + entries
    }

    // Bug fix #4: Thumbnail reload — invalidate in-memory cache and re-fetch all thumbnails
    // Called after clearing thumbnail cache in AdvancedSettings so UI refreshes without restart
    fun invalidateAndReloadThumbnails() {
        Log.d(TAG, "[THUMBNAIL] invalidateAndReloadThumbnails — clearing cache and re-fetching")
        _thumbnailCache.value = emptyMap()
        _failedThumbnails.value = emptySet()
        val allMedia = _sourcePages.value.flatMap { it.media }
        fetchThumbnails(allMedia)
    }

    // ── Smart Search V4 ────────────────────────────────────────────────────────
    //
    // 3-stage pipeline:
    //   Stage 1 — Instant local Room search (returns immediately while Stage 2 runs)
    //   Stage 2 — Telegram multi-query search across all resolved sources
    //   Stage 3 — Smart ranking via SearchEngine (score 0–100, filter < 50)
    //
    // SearchEngine.parseIntent() extracts: movie name, year, audio language,
    // subtitle language, audio type, quality from the raw query.
    // toTelegramQueryVariants() expands into multiple Telegram queries so
    // "pushpa hindi 1080p" searches "pushpa", "pushpa Hindi", "pushpa 1080p", etc.

    private val _searchResults = MutableStateFlow<List<Video>>(emptyList())
    val searchResults: StateFlow<List<Video>> = _searchResults

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching

    // Parsed intent exposed so HomeScreen can show intent chips (year, language, quality)
    private val _searchIntent = MutableStateFlow<SearchEngine.SearchIntent?>(null)
    val searchIntent: StateFlow<SearchEngine.SearchIntent?> = _searchIntent

    // Active search job — cancelled when a new query arrives (debounce + cancellation)
    private var searchJob: Job? = null

    // Per-source wall-clock bound (W4 fix — one slow source previously stalled the
    // whole pipeline, and results were emitted only after ALL sources finished).
    private val searchSourceTimeoutMs = 15_000L

    fun searchTelegram(query: String) {
        if (query.isBlank()) { clearSearch(); return }

        // v1.1.9: re-entry guard — coming back to the Home tab with the SAME query
        // and results already on screen replays them instead of re-running the whole
        // Telegram pipeline (the query survives tab switches now — see setSearchQuery).
        if (query == lastQuery && _searchResults.value.isNotEmpty()) {
            Log.d(TAG, "[SEARCH] same query '$query' with live results — replaying, no refetch")
            return
        }

        // Cancel any in-flight search before starting a new one
        searchJob?.cancel()
        Log.d(TAG, "[SEARCH] cancelled previous job, starting new search query='$query'")

        searchJob = viewModelScope.launch {
            // Debounce — wait 300ms after last keystroke before hitting Telegram
            delay(300L)
            val searchStart = System.currentTimeMillis()
            _isSearching.value = true
            _searchResults.value = emptyList()

            // v1.1.18 (Metrolist parity): history records ONLY on explicit submit
            // (setSearchQuery(submitted = true) — the IME Search key or a recent
            // chip tap) — typing alone no longer writes every intermediate prefix.
            lastQuery = query

            // v1.1.2: channel scope for this search (null = all sources)
            val scopeChatId = _searchSourceFilter.value
            val cacheKey = (scopeChatId?.toString() ?: "all") + "|" + searchQueryKey(query)

            // v1.1.2: cache hit — replay instantly, skip the whole Telegram pipeline
            cachedResultsFor(cacheKey)?.let { cached ->
                _searchResults.value = cached
                _isSearching.value = false
                Log.d(TAG, "[SEARCH] cache hit for '$query' (scope=$scopeChatId) — ${cached.size} results in ${System.currentTimeMillis() - searchStart}ms")
                return@launch
            }

            // Parse query into structured intent
            val intent = SearchEngine.parseIntent(query)
            _searchIntent.value = intent
            Log.d(TAG, "[SEARCH] query='$query' normalizedName='${intent.normalizedName}' year=${intent.year} audio=${intent.audioLanguage} quality=${intent.quality} variants=${intent.toTelegramQueryVariants()}")

            // Stage 1: instant local search on IO thread (W5: FTS4-backed with LIKE fallback)
            val localVideos = withContext(Dispatchers.IO) {
                try {
                    val fts = repository.searchVideosFts(intent.movieName).first()
                    if (fts.isNotEmpty()) fts else repository.searchVideosFts(query).first()
                } catch (e: Exception) {
                    Log.w(TAG, "[SEARCH] FTS query failed, falling back to LIKE: ${e.message}")
                    emptyList()
                }.ifEmpty {
                    runCatching { repository.searchVideos(query).first() }.getOrDefault(emptyList())
                }
            }

            // v1.1.2: channel scope applies to Stage 1 too — only local rows from the
            // scoped channel are shown when a filter is active.
            val scopedLocalVideos = if (scopeChatId != null) {
                val scopedPage = _sourcePages.value.find { it.chatId == scopeChatId }
                val scopedLabel = scopedPage?.chatTitle ?: scopedPage?.source?.displayName
                localVideos.filter { v -> scopedLabel == null || v.sourceLabel == scopedLabel }
            } else localVideos

            // Score and rank local results — fuzzy matching applied only to candidates.
            // W5 fix: fileName now comes from video.fileName (was video.telegramFileId, a
            // digit string, making local fuzzy file-name matching meaningless).
            val localRanked = scopedLocalVideos.mapNotNull { video ->
                val sc = SearchEngine.scoreVideo(
                    intent,
                    SearchEngine.VideoFields(
                        title = video.title,
                        fileName = video.fileName,
                        caption = video.caption,
                        sourceLabel = video.sourceLabel
                    )
                )
                if (sc >= SearchEngine.SCORE_IGNORE_BELOW)
                    SearchEngine.SearchResult(video, sc, "local")
                else null
            }
            // Emit local results immediately so UI is not blank during Telegram search
            if (localRanked.isNotEmpty()) {
                _searchResults.value = SearchEngine.rank(localRanked).map { it.item }
                Log.d(TAG, "[SEARCH] Stage-1 local: ${localRanked.size} results emitted in ${System.currentTimeMillis() - searchStart}ms")
            }

            // Stage 2 (W4 fix): sources run in PARALLEL, each bounded by withTimeoutOrNull,
            // and results are emitted INCREMENTALLY as each source lands (instead of one
            // emit after everything). Cancellation (typing again) stops pagination within
            // one batch via isActive checks in searchChannelMediaMulti.
            val queryVariants = intent.toTelegramQueryVariants()
            val seenIds = mutableSetOf<String>()
            val telegramResults = Collections.synchronizedList(mutableListOf<Video>())
            val pendingScores = java.util.concurrent.ConcurrentLinkedQueue<SearchEngine.SearchResult<Video>>()

            // W4: incremental emission — re-rank and publish as EACH source lands so
            // results appear immediately instead of waiting for the slowest source.
            val emitLock = Any()
            fun mergeAndEmit() {
                synchronized(emitLock) {
                    _searchResults.value = mergeStable(localRanked, pendingScores.toList()).map { it.item }
                }
            }

            withContext(Dispatchers.IO) {
                // v1.1.2 channel-scoped search: when the user tapped a channel chip in
                // the results header, Stage 2 hits ONLY that channel (fewer TDLib calls).
                val pagesToSearch = _sourcePages.value.filter { page ->
                    scopeChatId == null || page.chatId == scopeChatId
                }
                val sourceJobs = pagesToSearch.map { page ->
                    async(Dispatchers.IO) {
                        val mediaList = withTimeoutOrNull(searchSourceTimeoutMs) {
                            try {
                                channelRepository.searchChannelMediaMulti(page.chatId, queryVariants, 100)
                                    .getOrNull()
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "[SEARCH] Stage-2 source='${page.source.displayName}' failed: ${e.message}")
                                null
                            }
                        } ?: run {
                            Log.w(TAG, "[SEARCH] Stage-2 source='${page.source.displayName}' timed out after ${searchSourceTimeoutMs}ms")
                            null
                        }
                        mediaList ?: return@async null
                        Log.d(TAG, "[SEARCH] Stage-2 source='${page.source.displayName}' raw=${mediaList.size}")

                        val scored = mediaList.mapNotNull { media ->
                            val id = "${media.channelId}_${media.messageId}"
                            if (!seenIds.add(id)) return@mapNotNull null
                            val sc = SearchEngine.scoreVideo(
                                intent,
                                SearchEngine.VideoFields(
                                    title = media.title,
                                    fileName = media.fileName,
                                    caption = media.caption,
                                    sourceLabel = page.source.displayName
                                )
                            )
                            if (sc >= SearchEngine.SCORE_IGNORE_BELOW) {
                                SearchEngine.SearchResult(
                                    Video(
                                        id = id,
                                        title = media.title.ifBlank { media.fileName },
                                        thumbnail = _thumbnailCache.value[media.thumbnailFileId],
                                        videoUrl = "",
                                        telegramFileId = media.fileId.toString(),
                                        duration = media.duration.toLong() * 1000L,
                                        size = media.size,
                                        localPath = null,
                                        isDownloaded = false,
                                        sourceLabel = page.chatTitle ?: page.source.displayName,
                                        isStreamable = media.isStreamable,
                                        fileName = media.fileName,
                                        caption = media.caption,
                                        uploadDate = media.uploadDate
                                    ),
                                    sc,
                                    "telegram"
                                )
                            } else null
                        }
                        pendingScores.addAll(scored)
                        mergeAndEmit()
                        mediaList
                    }
                }
                sourceJobs.awaitAll()
            }

            // ── v1.1.3 GLOBAL SEARCH (BETA) ─────────────────────────────────────
            // Advanced Settings → Global Search: additionally runs TDLib's
            // SearchMessages over ALL chats (chatList = null), so the same video
            // name / string is found "all over Telegram", not only in the
            // configured source channels. Results download into the Library like
            // any other video (id = chatId_messageId → the standard pipeline).
            if (scopeChatId == null && GlobalSearchPrefs.isEnabled(appContext)) {
                try {
                    val global = globalTelegramSearch(query, intent, seenIds)
                    if (global.isNotEmpty()) {
                        pendingScores.addAll(global)
                        mergeAndEmit()
                        Log.d(TAG, "[SEARCH] global-beta: merged ${global.size} Telegram-wide results")
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "[SEARCH] global-beta failed: ${e.message}")
                }
            }

            // Merge local + Telegram results, re-rank the combined set, single final emission
            // v1.1.9: through mergeStable — same-video local rows enrich download state
            // WITHOUT changing the ranking (the "downloaded video jumps to the top of
            // the next search" bug).
            val ranked = mergeStable(localRanked, pendingScores.toList())
            val elapsed = System.currentTimeMillis() - searchStart
            Log.d(TAG, "[SEARCH] done: candidates=${ranked.size} accepted=${ranked.size} (local=${localRanked.size} telegram=${pendingScores.size}) totalTime=${elapsed}ms")

            _searchResults.value = ranked.map { it.item }
            _isSearching.value = false

            // v1.1.2: result cache — repeated queries replay instantly (with a fresh
            // thumbnail pass) instead of hitting Telegram again.
            if (ranked.isNotEmpty()) {
                synchronized(resultCache) { resultCache.put(cacheKey, ranked.map { it.item }) }
            }

            // Fetch thumbnails for new Telegram results in background
            val resultIds = ranked.map { it.item.id }.toSet()
            val newMedia = _sourcePages.value.flatMap { it.media }
                .filter { media -> resultIds.contains("${media.channelId}_${media.messageId}") }
            if (newMedia.isNotEmpty()) fetchThumbnails(newMedia)
        }
    }

    /**
     * v1.1.9 — STABLE SEARCH ORDER: when the SAME video exists both as a Telegram
     * hit and as a local DB row (because it was downloaded), the TELEGRAM score
     * decides the rank and the local copy only ENRICHES the item with its download
     * state. Before, the local row's own score (often higher — exact filename
     * match) was used, so downloading a video made it JUMP to the top of the next
     * search ("when I search it again, it appears at the top — make it in the same
     * place"). Used by BOTH the incremental and the final emission (DRY).
     */
    private fun mergeStable(
        local: List<SearchEngine.SearchResult<Video>>,
        telegram: List<SearchEngine.SearchResult<Video>>
    ): List<SearchEngine.SearchResult<Video>> {
        val localById = local.associateBy { it.item.id }
        val seen = mutableSetOf<String>()
        val out = mutableListOf<SearchEngine.SearchResult<Video>>()
        telegram.forEach { r ->
            if (seen.add(r.item.id)) {
                val l = localById[r.item.id]
                val item = if (l != null) r.item.copy(
                    isDownloaded = l.item.isDownloaded,
                    localPath = l.item.localPath,
                    downloadProgress = if (l.item.isDownloaded) 1f else r.item.downloadProgress
                ) else r.item
                out.add(r.copy(item = item))
            }
        }
        local.forEach { r -> if (seen.add(r.item.id)) out.add(r) }
        return SearchEngine.rank(out)
    }

    /**
     * v1.1.3 Global search (Beta): TDLib SearchMessages across ALL chats with a
     * video filter; converts each found video message into the same Video model
     * the normal pipeline uses (so downloads land in the Library unchanged).
     */
    private suspend fun globalTelegramSearch(
        query: String,
        intent: SearchEngine.SearchIntent,
        seenIds: MutableSet<String>
    ): List<SearchEngine.SearchResult<Video>> {
        val found = suspendCancellableCoroutine<TdApi.FoundMessages?> { cont ->
            telegramClientService.send(
                TdApi.SearchMessages(null, query, "", 100, TdApi.SearchMessagesFilterVideo(), null, 0, 0)
            ) { result -> cont.resume(result as? TdApi.FoundMessages) }
            cont.invokeOnCancellation {}
        } ?: return emptyList()

        val messages: List<TdApi.Message> = found.messages?.toList() ?: emptyList()
        if (messages.isEmpty()) return emptyList()

        // Resolve chat titles once per unique chat for the source labels
        val chatTitles = mutableMapOf<Long, String>()
        messages.map { it.chatId }.distinct().take(25).forEach { chatId ->
            val chat = suspendCancellableCoroutine<TdApi.Chat?> { cont ->
                telegramClientService.send(TdApi.GetChat(chatId)) { result ->
                    cont.resume(result as? TdApi.Chat)
                }
                cont.invokeOnCancellation {}
            }
            if (chat != null) chatTitles[chatId] = chat.title
        }

        return messages.mapNotNull { m ->
            if (m.id == 0L) return@mapNotNull null
            val id = "${m.chatId}_${m.id}"
            if (!seenIds.add(id)) return@mapNotNull null
            val sourceLabel = chatTitles[m.chatId] ?: "Telegram"
            val caption: String = when (val content = m.content) {
                is TdApi.MessageVideo -> content.caption?.text ?: ""
                is TdApi.MessageDocument -> content.caption?.text ?: ""
                else -> ""
            }
            val video: Video = when (val content = m.content) {
                is TdApi.MessageVideo -> {
                    val v = content.video
                    val fileName = v.fileName ?: ""
                    Video(
                        id = id,
                        title = fileName.ifBlank { caption.substringBefore('\n').take(80) }.ifBlank { "Video" },
                        thumbnail = null,
                        videoUrl = "",
                        telegramFileId = v.video.id.toString(),
                        duration = v.duration.toLong() * 1000L,
                        size = v.video.size,
                        localPath = null,
                        isDownloaded = false,
                        sourceLabel = sourceLabel,
                        isStreamable = true,
                        fileName = fileName,
                        caption = caption,
                        uploadDate = m.date
                    )
                }
                is TdApi.MessageDocument -> {
                    val d = content.document
                    val fileName = d.fileName ?: ""
                    Video(
                        id = id,
                        title = fileName.ifBlank { caption.substringBefore('\n').take(80) }.ifBlank { "Video" },
                        thumbnail = null,
                        videoUrl = "",
                        telegramFileId = d.document.id.toString(),
                        duration = 0L,
                        size = d.document.size,
                        localPath = null,
                        isDownloaded = false,
                        sourceLabel = sourceLabel,
                        isStreamable = true,
                        fileName = fileName,
                        caption = caption,
                        uploadDate = m.date
                    )
                }
                else -> return@mapNotNull null
            }
            val sc = SearchEngine.scoreVideo(
                intent,
                SearchEngine.VideoFields(
                    title = video.title,
                    fileName = video.fileName,
                    caption = video.caption,
                    sourceLabel = video.sourceLabel
                )
            )
            if (sc >= SearchEngine.SCORE_IGNORE_BELOW) SearchEngine.SearchResult(video, sc, "global") else null
        }
    }

    fun clearSearch() {
        _searchResults.value = emptyList()
        _isSearching.value = false
        _searchIntent.value = null
    }

    // ── v1.1.2 search additions: history + channel scoping + result cache ──────

    /** Recent search queries, most recent first, trimmed to the user's limit. */
    val searchHistory: StateFlow<List<String>> =
        kotlinx.coroutines.flow.combine(searchHistoryManager.history, searchHistoryManager.limit) { all, limit ->
            all.take(limit)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Number of recent searches shown under the search bar (3..25, default 3). */
    val searchHistoryLimit: StateFlow<Int> = searchHistoryManager.limit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.trixsearch.hasikit.search.SearchHistoryManager.DEFAULT_LIMIT)

    fun removeSearchHistoryEntry(query: String) {
        viewModelScope.launch { searchHistoryManager.remove(query) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { searchHistoryManager.clear() }
    }

    fun setSearchHistoryLimit(limit: Int) {
        viewModelScope.launch { searchHistoryManager.setLimit(limit) }
    }

    /**
     * Channel-scoped search (request: "click the channel name → sort the search only
     * for that channel, which makes the API hit a little less"). Non-null → Stage 2
     * only searches that chat and local results are filtered to its label. Setting it
     * re-runs the current query.
     */
    private val _searchSourceFilter = MutableStateFlow<Long?>(null)
    val searchSourceFilter: StateFlow<Long?> = _searchSourceFilter

    fun setSearchSourceFilter(chatId: Long?) {
        if (_searchSourceFilter.value == chatId) return
        _searchSourceFilter.value = chatId
        // Re-run the active query scoped to the new channel
        val active = _searchResults.value
        if (active.isNotEmpty() || _isSearching.value) {
            val last = lastQuery
            if (last.isNotBlank()) searchTelegram(last)
        }
    }

    @Volatile private var lastQuery: String = ""

    /** v1.1.2 result cache — LRU of query → results, invalidated when sources reload. */
    private val resultCache = object : LinkedHashMap<String, List<Video>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Video>>): Boolean = size > 24
    }

    private fun searchQueryKey(query: String): String = query.trim().lowercase()

    /** Cache lookup used before Stage 2 when a query replays. */
    private fun cachedResultsFor(cacheKey: String): List<Video>? =
        synchronized(resultCache) { resultCache[cacheKey] }

    /** Invalidate the result cache — called when sources reload (feed content changed). */
    private fun invalidateResultCache() {
        synchronized(resultCache) { resultCache.clear() }
    }

    // ── v1.1.6: रक्षणम् (Save For Later) — ONE action replacing the two look-alike
    // "Add to Favorites" / "Add to Watch Later" entries. The saved state is the UNION
    // of the legacy favorites + watch_later rows (old user data keeps working); a
    // toggle-on writes a watch_later row, a toggle-off clears BOTH tables so the
    // video fully leaves the Library Saved tab.

    fun toggleSaveForLater(video: Video) {
        viewModelScope.launch(Dispatchers.IO) {
            val fav = repository.isFavorite(video.id)
            val wl = repository.isInWatchLater(video.id)
            if (fav || wl) {
                Log.d(TAG, "toggleSaveForLater REMOVE videoId=${video.id} (fav=$fav wl=$wl)")
                repository.removeFavorite(video.id)
                repository.removeFromWatchLater(video.id)
            } else {
                Log.d(TAG, "toggleSaveForLater SAVE videoId=${video.id}")
                repository.insertVideo(video)
                repository.addToWatchLater(
                    WatchLaterEntity(
                        videoId = video.id, title = video.title, thumbnail = video.thumbnail,
                        source = video.sourceLabel, addedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    /** v1.1.6: unified saved set (favorites ∪ watch_later) driving every sheet's रक्षणम् state. */
    val savedIds: StateFlow<Set<String>> = combine(repository.getAllFavorites(), repository.getAllWatchLater()) { favs, wl ->
        favs.map { it.videoId }.toSet() + wl.map { it.videoId }.toSet()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    // v1.1.19: the Speed Dial pin store was REMOVED — the user's ask was a
    // Metrolist-style 3x3 GALLERY for "Newly Uploaded" (the Naveen grid), not a
    // separate pin feature.

    // Legacy single-table helpers kept for the Library Saved tab's per-row remove.
    fun addFavorite(video: Video) {
        viewModelScope.launch(Dispatchers.IO) {
            Log.d(TAG, "addFavorite videoId=${video.id}")
            // Ensure video exists in DB before adding favorite
            repository.insertVideo(video)
            repository.addFavorite(FavoriteEntity(videoId = video.id, title = video.title, thumbnail = video.thumbnail, source = video.sourceLabel, addedAt = System.currentTimeMillis()))
        }
    }

    fun removeFavorite(videoId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            Log.d(TAG, "removeFavorite videoId=$videoId")
            repository.removeFavorite(videoId)
        }
    }

    fun addWatchLater(video: Video) {
        viewModelScope.launch(Dispatchers.IO) {
            Log.d(TAG, "addWatchLater videoId=${video.id}")
            repository.insertVideo(video)
            repository.addToWatchLater(WatchLaterEntity(videoId = video.id, title = video.title, thumbnail = video.thumbnail, source = video.sourceLabel, addedAt = System.currentTimeMillis()))
        }
    }

    fun removeWatchLater(videoId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            Log.d(TAG, "removeWatchLater videoId=$videoId")
            repository.removeFromWatchLater(videoId)
        }
    }

    // Expose favorite/watchlater sets for the UI to check per-video state
    val favoriteIds: StateFlow<Set<String>> = repository.getAllFavorites()
        .map { list -> list.map { it.videoId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val watchLaterIds: StateFlow<Set<String>> = repository.getAllWatchLater()
        .map { list -> list.map { it.videoId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    fun startDownload(video: Video) {
        Log.d(TAG, "startDownload videoId=${video.id}")
        com.trixsearch.hasikit.util.ContinuousLogger.log("HomeVM", "user action: START download videoId=${video.id} title=${video.title.take(60)}")
        downloadManager.startDownload(video)
    }

    fun deleteDownload(videoId: String) {
        Log.d(TAG, "deleteDownload videoId=$videoId")
        com.trixsearch.hasikit.util.ContinuousLogger.log("HomeVM", "user action: DELETE download videoId=$videoId")
        downloadManager.deleteDownload(videoId)
    }

    fun pauseDownload(videoId: String) {
        Log.d(TAG, "pauseDownload videoId=$videoId")
        com.trixsearch.hasikit.util.ContinuousLogger.log("HomeVM", "user action: PAUSE download videoId=$videoId")
        downloadManager.pauseDownload(videoId)
    }

    fun resumeDownload(videoId: String) {
        val video = videos.value.find { it.id == videoId } ?: return
        Log.d(TAG, "resumeDownload videoId=$videoId")
        com.trixsearch.hasikit.util.ContinuousLogger.log("HomeVM", "user action: RESUME download videoId=$videoId")
        downloadManager.resumeDownload(video)
    }

    // v1.1.5: STOP an in-flight download from the Home card menu (request: "I want
    // pause and stop button") — cancels the worker + TDLib transfer and resets the
    // video to not-downloaded; the completed file is untouched by design.
    fun stopDownload(videoId: String) {
        Log.d(TAG, "stopDownload videoId=$videoId")
        downloadManager.stopDownload(videoId)
    }

    // ── PDF-requested features ─────────────────────────────────────────────────

    /** Metrolist-style update check against the public GitHub Releases feed.
     *
     * v1.1.5 THROTTLING (request: "everytime when I see the settings it starts
     * checking update … check only when I close app from recents and reopen it,
     * or the day changed, or someone explicitly clicks"): this path still fires on
     * every cold start (fresh process → fresh ViewModel), marks the check day, and
     * [watchForDayChange] re-checks only when the calendar day rolls over. The
     * Settings screen no longer auto-checks at all.
     *
     * v1.1.7 (issue #15 pt.10): "Updates should be checked about 12 times a day" —
     * the periodic watcher below now re-checks every 2 hours (12/day) instead of
     * once per calendar day, plus on day change and on the explicit Settings tap.
     * The feed is the LATEST release, so updates always jump straight to the newest
     * version (1.1.7 → 1.1.9 directly, never forced through 1.1.8). */
    private fun checkForUpdate() {
        viewModelScope.launch(Dispatchers.IO) {
            // v1.1.12 (Metrolist parity): the automatic check honours the Updates-screen
            // "Automatically check for updates" toggle (default ON). A manual check
            // from the Updates screen is always allowed — this gate only covers the
            // background checks (startup + the 12x/day watcher).
            val autoEnabled = appContext.settingsDataStore.data.first()
                .let { com.trixsearch.hasikit.ui.screens.settings.UpdatePrefsStore.autoCheck(it) }
            if (!autoEnabled) {
                Log.i(TAG, "[UPDATE] automatic check skipped — auto-check disabled in settings")
                return@launch
            }
            val checker = AppUpdateChecker(appContext)
            checker.markCheckedNow()
            val update = checker.checkForUpdate()
            if (update != null) {
                Log.i(TAG, "[UPDATE] ${update.versionName} available force=${update.isForce}")
                _availableUpdate.value = update
                // v1.1.12 (Metrolist parity): "Update notification" — when enabled,
                // a found update also raises a system notification (in addition to the
                // in-app dialog) so the user sees it even if the dialog is dismissed.
                notifyAboutUpdateIfEnabled(update)
            }
        }
    }

    /**
     * v1.1.12: posts the "update available" system notification when the Updates
     * screen's toggle says so. Tapping it opens the app (the in-app UpdateDialog
     // takes over from there) — notification-lifecycle-safe, fully guarded.
     */
    private suspend fun notifyAboutUpdateIfEnabled(update: AppUpdate) {
        runCatching {
            val notifyEnabled = appContext.settingsDataStore.data.first()
                .let { com.trixsearch.hasikit.ui.screens.settings.UpdatePrefsStore.notifyUpdate(it) }
            if (!notifyEnabled) return
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                if (nm.getNotificationChannel(UPDATE_CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        android.app.NotificationChannel(
                            UPDATE_CHANNEL_ID,
                            com.trixsearch.hasikit.util.tStatic(
                                com.trixsearch.hasikit.util.AppLanguage.HINDI, "notif_channel_updates"
                            ),
                            android.app.NotificationManager.IMPORTANCE_DEFAULT
                        )
                    )
                }
            }
            val intent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            val pi = android.app.PendingIntent.getActivity(
                appContext, 0, intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val notif = androidx.core.app.NotificationCompat.Builder(appContext, UPDATE_CHANNEL_ID)
                .setSmallIcon(com.trixsearch.hasikit.R.drawable.hasikitsmico)
                .setContentTitle(
                    com.trixsearch.hasikit.util.tStatic(
                        com.trixsearch.hasikit.util.AppLanguage.HINDI, "notif_update_title"
                    ).replace("%1", update.versionName)
                )
                .setContentText(
                    com.trixsearch.hasikit.util.tStatic(
                        com.trixsearch.hasikit.util.AppLanguage.HINDI, "notif_update_body"
                    )
                )
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(UPDATE_NOTIFICATION_ID, notif)
        }.onFailure { Log.w(TAG, "update notification failed: ${it.message}") }
    }

    /**
     * v1.1.7 (issue #15 pt.10): 12-checks-a-day watcher — every 30 minutes evaluate
     * [AppUpdateChecker.isCheckDue] (2-hour interval OR day change); when due,
     * re-run the update check. Net effect ≈ 12 checks per day while the app is
     * alive, exactly as requested.
     */
    private fun watchForDayChange() {
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                delay(30 * 60 * 1000L)
                val checker = AppUpdateChecker(appContext)
                if (checker.isCheckDue()) {
                    Log.i(TAG, "[UPDATE] check due (2h interval / day change) — re-checking for updates")
                    checkForUpdate()
                }
            }
        }
    }

    /** Main channel gate: member? then nothing; else expose the Join popup data. */
    private fun checkMainChannelGate() {
        val raw = BuildConfig.TELEGRAM_MAIN_CHANNEL_URL
        if (raw.isBlank()) return
        val urls = raw.split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (urls.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val inviteLink = urls.firstOrNull { it.startsWith("https://t.me/+") || it.startsWith("t.me/+") }
                    ?: urls.first()
                val usernames = urls.filterNot { it.startsWith("https://t.me/+") || it.startsWith("t.me/+") }
                    .map { it.removePrefix("https://t.me/").removePrefix("t.me/").removePrefix("@").trim() }
                    .filter { it.isNotBlank() }
                val meId = channelRepository.getMyUserId().getOrNull() ?: run {
                    Log.w(TAG, "[GATE] GetMe failed — skipping gate this run")
                    return@launch
                }
                var chatId: Long? = null
                for (username in usernames) {
                    chatId = channelRepository.resolveChannel(username).getOrNull()
                    if (chatId != null) break
                }
                if (chatId == null) {
                    Log.w(TAG, "[GATE] main channel not resolvable by username — skipping gate")
                    return@launch
                }
                val joined = channelRepository.isChatMember(chatId, meId)
                Log.i(TAG, "[GATE] chatId=$chatId joined=$joined")
                if (!joined) {
                    // v1.1.8 (issue #17): AUTO-SUBSCRIBE IN THE BACKGROUND — "If a
                    // person is not subscribed to the default source channel,
                    // automatically subscribe them in background, don't raise the
                    // Pop up". The app joins the channel itself via TDLib and only
                    // shows the popup as a LAST RESORT if the silent join fails (so
                    // the feed still works and the user can join by hand).
                    val silentJoin = channelRepository.joinChatByInviteLink(inviteLink)
                    if (silentJoin.isSuccess) {
                        Log.i(TAG, "[GATE] auto-subscribed in background chatId=${silentJoin.getOrNull()} — no popup, feed reloads")
                        refresh()
                        return@launch
                    }
                    Log.w(TAG, "[GATE] background join failed (${silentJoin.exceptionOrNull()?.message}) — falling back to the popup")
                    val title = channelRepository.getChatTitle(chatId).getOrNull() ?: "Hasikit"
                    _mainChannelGate.value = MainChannelGate(inviteLink = inviteLink, channelTitle = title)
                }
            } catch (e: Exception) {
                Log.w(TAG, "[GATE] check failed: ${e.message}")
            }
        }
    }

    /** Dismiss the gate popup for this session — re-checked on next launch. */
    fun dismissMainChannelGate() { _mainChannelGate.value = null }

    /**
     * v1.1.4: join the main channel IN-APP via TDLib (request: the popup link
     * opened in Chrome before — the app is a Telegram client and joins itself).
     */
    fun joinMainChannel() {
        val gate = _mainChannelGate.value ?: return
        _joinState.value = JoinState.Joining
        viewModelScope.launch(Dispatchers.IO) {
            channelRepository.joinChatByInviteLink(gate.inviteLink)
                .onSuccess {
                    Log.i(TAG, "[GATE] in-app join OK chatId=$it")
                    _joinState.value = JoinState.Joined
                    _mainChannelGate.value = null
                    // Fresh membership unblocks the feed — reload sources now
                    refresh()
                }
                .onFailure { e ->
                    Log.w(TAG, "[GATE] in-app join failed: ${e.message}")
                    _joinState.value = JoinState.Failed(e.message ?: "join failed")
                }
        }
    }

    /** Reset the join button state after a failed attempt. */
    fun resetJoinState() { _joinState.value = JoinState.Idle }

    /**
     * v1.1.4: join ANY invite link in-app (used by the no-access state's
     * "Join our Channels" button — previously bounced to Chrome).
     */
    fun joinInviteLinkInApp(inviteLink: String) {
        _joinState.value = JoinState.Joining
        viewModelScope.launch(Dispatchers.IO) {
            channelRepository.joinChatByInviteLink(inviteLink)
                .onSuccess {
                    Log.i(TAG, "[JOIN] in-app join OK chatId=$it")
                    _joinState.value = JoinState.Joined
                    refresh()
                }
                .onFailure { e ->
                    Log.w(TAG, "[JOIN] in-app join failed: ${e.message}")
                    _joinState.value = JoinState.Failed(e.message ?: "join failed")
                }
        }
    }

    // ── v1.1.2 channel info-above-file ("View Info") ─────────────────────────────

    /** Channel info message above the video file: description text + first URL. */
    data class ChannelInfo(val text: String, val url: String?)

    private val _videoInfo = MutableStateFlow<ChannelInfo?>(null)
    val videoInfo: StateFlow<ChannelInfo?> = _videoInfo

    private val _videoInfoLoading = MutableStateFlow(false)
    val videoInfoLoading: StateFlow<Boolean> = _videoInfoLoading

    /**
     * Info shown when the user taps "View Info" on a card: the text message the channel
     * owner posted ABOVE the file (title/description/director/IMDb link). Feed items
     * carry it eagerly; otherwise it is fetched lazily (GetChatHistory one message up)
     * and cached back into Room so it is instant next time.
     */
    fun loadVideoInfo(video: Video) {
        // Eagerly-attached info from the feed — no API hit (the feed already
        // NAME-GATED it in v1.1.15, so whatever is here really describes the file)
        if (!video.infoText.isNullOrBlank()) {
            _videoInfo.value = ChannelInfo(video.infoText, video.infoUrl)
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
        viewModelScope.launch(Dispatchers.IO) {
            // v1.1.15 NAME GATE: the post above must NAME the file — a generic
            // text like "season 1" no longer shows up as the info of "files.mkv".
            val fetched = channelRepository.fetchInfoAbove(
                channelId, messageId, fileName = video.fileName.ifBlank { null }, title = video.title
            ).getOrNull()
            if (fetched != null && fetched.text.isNotBlank()) {
                // Persist for next time (Row UPDATE, FTS triggers untouched by these columns)
                runCatching {
                    repository.getVideoById(video.id)?.let { row ->
                        repository.updateVideo(row.copy(infoText = fetched.text, infoUrl = fetched.url))
                    }
                }
                _videoInfo.value = ChannelInfo(fetched.text, fetched.url)
            } else {
                // No name-matching info above → show NOTHING (no placeholder).
                _videoInfo.value = null
            }
            _videoInfoLoading.value = false
        }
    }

    fun clearVideoInfo() {
        _videoInfo.value = null
        _videoInfoLoading.value = false
    }

    /** Load the user's chats for the forward-to-Telegram picker. */
    fun loadForwardTargets() {
        if (_forwardTargets.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            _forwardTargets.value = channelRepository.getForwardableChats().getOrDefault(emptyList())
        }
    }

    /** Forward the video's Telegram message to [target]; report result for a toast. */
    fun forwardVideo(video: Video, target: TelegramChannelRepository.ForwardTarget) {
        val parts = video.id.split("_")
        if (parts.size != 2) {
            _forwardResult.value = "Cannot forward this item"
            return
        }
        val channelId = parts[0].toLongOrNull()
        val messageId = parts[1].toLongOrNull()
        if (channelId == null || messageId == null) {
            _forwardResult.value = "Cannot forward this item"
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            channelRepository.forwardMessage(channelId, messageId, target.chatId)
                .onSuccess {
                    Log.i(TAG, "[FORWARD] videoId=${video.id} → chat ${target.chatId}")
                    _forwardResult.value = "Forwarded to \"${target.title}\""
                }
                .onFailure { e ->
                    Log.w(TAG, "[FORWARD] failed: ${e.message}")
                    _forwardResult.value = "Forward blocked (${e.message}). Try Share Link or Save to Gallery."
                }
        }
    }
}
