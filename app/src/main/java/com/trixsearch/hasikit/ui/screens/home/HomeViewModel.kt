package com.trixsearch.hasikit.ui.screens.home

import com.trixsearch.hasikit.data.local.entities.FavoriteEntity
import com.trixsearch.hasikit.data.local.entities.WatchLaterEntity
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import com.trixsearch.hasikit.search.SearchEngine
import java.util.Collections
import dagger.hilt.android.lifecycle.HiltViewModel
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
private const val PAGE_SIZE = 25
private const val PREFETCH_THRESHOLD = 10
private const val AUTO_REFRESH_SECONDS = 60L

data class SourcePage(
    val source: TelegramSource,
    val chatId: Long,
    val media: List<TelegramMedia>,
    val lastMessageId: Long,
    val hasMore: Boolean
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: VideoRepository,
    private val downloadManager: HasikitDownloadManager,
    private val channelRepository: TelegramChannelRepository,
    private val authRepository: TelegramAuthRepository,
    private val sourceConfig: TelegramSourceConfig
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

    private val _selectedSourceFilter = MutableStateFlow<String?>(null)
    val selectedSourceFilter: StateFlow<String?> = _selectedSourceFilter

    val availableSources: StateFlow<List<TelegramSource>> = _sourcePages
        .map { pages -> pages.map { it.source } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setSourceFilter(sourceDisplayName: String?) {
        _selectedSourceFilter.value = sourceDisplayName
    }

    val downloadTasks = downloadManager.downloadTasks

    // W11 fix: keyed selector — items subscribe to THEIR task only; a progress tick for
    // one download no longer recomposes every visible card (was a whole-map read per item).
    fun downloadTaskFlow(videoId: String): Flow<com.trixsearch.hasikit.domain.model.DownloadTask?> =
        downloadManager.downloadTasks
            .map { it[videoId] }
            .distinctUntilChanged()

    val continueWatching: StateFlow<List<Pair<Video, WatchProgress>>> =
        repository.getAllWatchProgress()
            .map { progressList ->
                progressList.take(5).mapNotNull { progress ->
                    val video = repository.getVideoById(progress.videoId) ?: return@mapNotNull null

                    // Continue Watching cleanup: if the video is marked downloaded but the file
                    // no longer exists on disk, treat it as not downloaded
                    val fileExists = video.localPath?.let { java.io.File(it).exists() } ?: false
                    val effectivelyDownloaded = video.isDownloaded && fileExists

                    // If video is not streamable AND not effectively downloaded, the entry is dead—
                    // remove it from Continue Watching to prevent dead entries
                    if (!video.isStreamable && !effectivelyDownloaded) {
                        Log.d(TAG, "continueWatching: removing dead entry videoId=${video.id} — not streamable and file missing")
                        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            repository.deleteWatchProgress(video.id)
                        }
                        return@mapNotNull null
                    }

                    // If file was deleted but video is streamable, keep the entry (can stream)
                    // Update the video's isDownloaded flag if file is missing
                    val correctedVideo = if (video.isDownloaded && !fileExists) {
                        video.copy(isDownloaded = false, localPath = null)
                    } else video

                    correctedVideo to progress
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
        val filteredPages = if (sourceFilter == null) pages else pages.filter { it.source.displayName == sourceFilter }
        val seenFileIds = mutableSetOf<Long>()
        val seenTitleSize = mutableSetOf<String>()
        filteredPages.flatMap { page ->
            page.media.mapNotNull { media ->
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
                    sourceLabel = page.source.displayName,
                    isStreamable = media.isStreamable,
                    telegramLink = tgLink
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Guard against concurrent loadAllSources calls — auth collect and userSources collect
    // can both fire simultaneously on startup causing duplicate getChannelMedia requests
    @Volatile private var isLoadingAllSources = false

    // Startup retry flag — TDLib sometimes returns only 1 message on first cold start
    // because the local message database hasn't fully loaded yet. We detect this and
    // schedule a single retry after a short delay to get the real first page.
    @Volatile private var startupRetryScheduled = false

    init {
        viewModelScope.launch {
            authRepository.authState.collect { state ->
                if (state is AuthState.Authenticated && _sourcePages.value.isEmpty() && !isLoadingAllSources) {
                    loadAllSources(isStartup = true)
                    if (AUTO_REFRESH_SECONDS > 0) startAutoRefresh()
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
                        .getOrNull()?.first ?: return@map existingPage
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
            if (isLoadingAllSources) return@launch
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
                    channelRepository.resolveSource(source)
                        .onSuccess { chatId ->
                            Log.i(TAG, "Resolved source '${source.displayName}' chatId=$chatId")
                        }
                        .onFailure { e ->
                            Log.w(TAG, "Cannot access source '${source.displayName}': ${e.message}")
                        }
                        .getOrNull()?.let { chatId ->
                            loadPage(source, chatId, reset = true)
                        }
                }
            }.awaitAll().filterNotNull()

            if (resolvedPages.isEmpty()) {
                _noAccessMessage.value = "You currently do not have access to any Hasikit content sources.\n\nPlease contact:\n@hasikit_m_bot"
            } else {
                // Set pages first so videos StateFlow emits immediately with the full first page
                _sourcePages.value = resolvedPages
                // Fetch thumbnails in background — feed is already visible while thumbnails load
                fetchThumbnails(resolvedPages.flatMap { it.media })
            }

            val totalFetched = resolvedPages.sumOf { it.media.size }
            Log.d(TAG, "[FEED_STARTUP] loadAllSources complete: sources=${resolvedPages.size} totalVideos=$totalFetched")

            // isLoading=false only after pages are set so skeleton shows until data is ready.
            // Keep isLoading=true during startup retry so skeleton stays visible until full feed loads.
            if (isStartup && !startupRetryScheduled && totalFetched < PAGE_SIZE && resolvedPages.isNotEmpty()) {
                startupRetryScheduled = true
                Log.d(TAG, "[FEED_STARTUP] cold-start undercount detected (got $totalFetched < $PAGE_SIZE) — scheduling retry in 2s")
                // Do NOT set isLoading=false yet — keep skeleton visible during retry
                delay(2000L)
                Log.d(TAG, "[FEED_STARTUP] retry firing")
                isLoadingAllSources = false
                loadAllSources(isStartup = false)
                return@launch
            }

            _isLoading.value = false
            isLoadingAllSources = false
        }
    }

    private suspend fun loadPage(source: TelegramSource, chatId: Long, reset: Boolean): SourcePage? {
        val existing = if (reset) null else _sourcePages.value.find { it.chatId == chatId }
        val offsetId = if (reset) 0L else existing?.lastMessageId ?: 0L
        if (existing != null && !existing.hasMore && !reset) {
            Log.d(TAG, "loadPage '${source.displayName}' hasMore=false, skipping")
            return existing
        }
        Log.d(TAG, "loadPage '${source.displayName}' chatId=$chatId offsetId=$offsetId reset=$reset")

        return channelRepository.getChannelMedia(chatId, offsetId, PAGE_SIZE)
            .getOrNull()
            ?.let { (page, rawCount) ->
                val allMedia = if (reset) page else (existing?.media ?: emptyList()) + page
                val oldestMessageId = allMedia.minOfOrNull { it.messageId } ?: offsetId
                // hasMore based on rawCount so non-video messages don't prematurely stop pagination
                val hasMore = rawCount >= PAGE_SIZE
                Log.d(TAG, "loadPage '${source.displayName}' fetched=${page.size} raw=$rawCount total=${allMedia.size} oldestMsgId=$oldestMessageId hasMore=$hasMore")

                // W5 fix: index every fetched feed page into Room (videos + FTS4) so local
                // Stage-1 search returns real hits. Previously only explicitly interacted
                // videos (favorite/watch-later/download) were ever inserted.
                indexFeedMedia(source.displayName, page)

                SourcePage(
                    source = source,
                    chatId = chatId,
                    media = allMedia,
                    lastMessageId = oldestMessageId,
                    hasMore = hasMore
                )
            }
    }

    // W5: map TelegramMedia → Video rows and upsert them into the local index (Room + FTS).
    private suspend fun indexFeedMedia(sourceDisplayName: String, media: List<TelegramMedia>) {
        if (media.isEmpty()) return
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
                    sourceLabel = sourceDisplayName,
                    isStreamable = m.isStreamable,
                    fileName = m.fileName,
                    caption = m.caption,
                    uploadDate = m.uploadDate
                )
            }
            repository.indexFeedVideos(rows)
            Log.d(TAG, "[FEED_INDEX] indexed ${rows.size} items from '$sourceDisplayName' into Room+FTS")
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
                val result = loadPage(page.source, page.chatId, reset = false) ?: page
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

    fun refresh() {
        // Reset both guards so a manual refresh always fetches fresh data
        isLoadingAllSources = false
        startupRetryScheduled = false
        _sourcePages.value = emptyList()
        loadAllSources(isStartup = false)
    }

    // P1/W11 fix: thumbnails are fetched in PARALLEL (Semaphore cap 4 — was a strictly
    // sequential forEach of TDLib calls), and the thumbnail cache StateFlow is flushed in
    // BATCHES (every 8 arrivals + one final) instead of once per thumbnail — the old
    // O(N²) total recombine churn was the feed's biggest recomposition storm.
    private fun fetchThumbnails(mediaList: List<TelegramMedia>) {
        viewModelScope.launch(Dispatchers.IO) {
            val toFetch = mediaList
                .filter { it.thumbnailFileId != null && !_thumbnailCache.value.containsKey(it.thumbnailFileId) }
                .distinctBy { it.thumbnailFileId }
            if (toFetch.isEmpty()) return@launch

            val semaphore = kotlinx.coroutines.sync.Semaphore(4)
            val batch = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, String?>>()

            coroutineScope {
                toFetch.map { media ->
                    launch {
                        semaphore.withPermit {
                            val fileId = media.thumbnailFileId ?: return@withPermit
                            val path = channelRepository.downloadThumbnail(fileId)
                            Log.d(TAG, "[THUMBNAIL] fetched fileId=$fileId path=$path")
                            if (path != null) batch.add(fileId to path)
                            if (batch.size >= 8) flushThumbnailBatch(batch)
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

        // Cancel any in-flight search before starting a new one
        searchJob?.cancel()
        Log.d(TAG, "[SEARCH] cancelled previous job, starting new search query='$query'")

        searchJob = viewModelScope.launch {
            // Debounce — wait 300ms after last keystroke before hitting Telegram
            delay(300L)
            val searchStart = System.currentTimeMillis()
            _isSearching.value = true
            _searchResults.value = emptyList()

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

            // Score and rank local results — fuzzy matching applied only to candidates.
            // W5 fix: fileName now comes from video.fileName (was video.telegramFileId, a
            // digit string, making local fuzzy file-name matching meaningless).
            val localRanked = localVideos.mapNotNull { video ->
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
                    val all = mutableListOf<SearchEngine.SearchResult<Video>>()
                    val seen = mutableSetOf<String>()
                    localRanked.forEach { r -> if (seen.add(r.item.id)) all.add(r) }
                    pendingScores.toList().forEach { r -> if (seen.add(r.item.id)) all.add(r) }
                    _searchResults.value = SearchEngine.rank(all).map { it.item }
                }
            }

            withContext(Dispatchers.IO) {
                val sourceJobs = _sourcePages.value.map { page ->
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
                                        sourceLabel = page.source.displayName,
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

            // Merge local + Telegram results, re-rank the combined set, single final emission
            val allCandidates = mutableListOf<SearchEngine.SearchResult<Video>>()
            val mergedSeenIds = mutableSetOf<String>()
            localRanked.forEach { r -> if (mergedSeenIds.add(r.item.id)) allCandidates.add(r) }
            pendingScores.forEach { r -> if (mergedSeenIds.add(r.item.id)) allCandidates.add(r) }

            val ranked = SearchEngine.rank(allCandidates)
            val elapsed = System.currentTimeMillis() - searchStart
            Log.d(TAG, "[SEARCH] done: candidates=${allCandidates.size} accepted=${ranked.size} (local=${localRanked.size} telegram=${pendingScores.size}) totalTime=${elapsed}ms")

            _searchResults.value = ranked.map { it.item }
            _isSearching.value = false

            // Fetch thumbnails for new Telegram results in background
            val resultIds = ranked.map { it.item.id }.toSet()
            val newMedia = _sourcePages.value.flatMap { it.media }
                .filter { media -> resultIds.contains("${media.channelId}_${media.messageId}") }
            if (newMedia.isNotEmpty()) fetchThumbnails(newMedia)
        }
    }

    fun clearSearch() {
        _searchResults.value = emptyList()
        _isSearching.value = false
        _searchIntent.value = null
    }

    // ── Favorites & Watch Later — called from long-press context menu ──────────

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
        downloadManager.startDownload(video)
    }

    fun deleteDownload(videoId: String) {
        Log.d(TAG, "deleteDownload videoId=$videoId")
        downloadManager.deleteDownload(videoId)
    }

    fun pauseDownload(videoId: String) {
        Log.d(TAG, "pauseDownload videoId=$videoId")
        downloadManager.pauseDownload(videoId)
    }

    fun resumeDownload(videoId: String) {
        val video = videos.value.find { it.id == videoId } ?: return
        Log.d(TAG, "resumeDownload videoId=$videoId")
        downloadManager.resumeDownload(video)
    }
}
