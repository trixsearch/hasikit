package com.trixsearch.hasikit.ui.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.trixsearch.hasikit.ui.components.CurvyLoader
import com.trixsearch.hasikit.util.Haptics
// v1.1.7: localized hint for non-streamable rows + Toast context
import com.trixsearch.hasikit.util.t
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.telegram.config.TelegramSource
import com.trixsearch.hasikit.telegram.config.TelegramSourceConfig
import com.trixsearch.hasikit.telegram.domain.model.TelegramMedia
import com.trixsearch.hasikit.telegram.domain.repository.TelegramChannelRepository
import com.trixsearch.hasikit.ui.components.FastScrollerBox
import com.trixsearch.hasikit.util.MediaGrouping
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.ui.screens.samuh.groupVideos
import com.trixsearch.hasikit.ui.screens.samuh.SamuhFolderMenu
import com.trixsearch.hasikit.ui.navigation.Screen
import com.trixsearch.hasikit.ui.screens.home.HorizontalVideoCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val channelRepository: TelegramChannelRepository,
    private val sourceConfig: TelegramSourceConfig,
    // v1.1.10: Metrolist-style recent searches — the Search screen records every
    // real query, lists them when the field is blank, and lets the user remove
    // entries one by one or clear everything (with a confirm step).
    private val searchHistoryManager: com.trixsearch.hasikit.search.SearchHistoryManager
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    private val _selectedSource = MutableStateFlow<String?>(null) // null = All
    val selectedSource: StateFlow<String?> = _selectedSource

    // v1.1.18 FIX ("All channels, hasikit, the backup channel I am seeing two
    // times when searching"): the raw config concatenation lists the SAME chat
    // twice (seed "@testhasikit" + its numeric id "-1001420355232", and a user
    // source re-added by username AND id) — so every chip doubled and every
    // query hit the chat twice. Sources are now resolved once and deduped by
    // chatId (the same rule the Home feed already used).
    private val _dedupedSources = MutableStateFlow(sourceConfig.officialSources)
    val availableSources: StateFlow<List<TelegramSource>> = _dedupedSources.asStateFlow()

    // v1.1.20 CRITICAL (the Dec-29 crash, twice in one minute): these caches
    // used to be declared BELOW the init block. viewModelScope runs on
    // Dispatchers.Main.immediate and userSourcesFlow.first() returns WITHOUT
    // suspending once DataStore has a cached value — the dedupe coroutine then
    // ran DURING construction, hit resolveChatId → chatIdCache[…], and read a
    // field that was still null ("LinkedHashMap.get on a null object
    // reference"). Every field the init coroutines touch is declared FIRST.
    private val chatIdCache = mutableMapOf<String, Long>()

    // v1.1.15: resolved chat TITLES per source — the search results' sourceLabel
    // shows the channel's actual name, not the configured placeholder.
    private val chatTitleCache = mutableMapOf<String, String>()

    init {
        viewModelScope.launch {
            val configured = sourceConfig.officialSources + sourceConfig.userSourcesFlow.first()
            val seen = LinkedHashMap<Long, TelegramSource>()
            for (src in configured) {
                val chatId = resolveChatId(src) ?: continue
                if (!seen.containsKey(chatId)) seen[chatId] = src
            }
            if (seen.isNotEmpty()) _dedupedSources.value = seen.values.toList()
        }
    }

    private suspend fun chatTitleFor(source: TelegramSource, chatId: Long): String? {
        chatTitleCache[source.identifier]?.let { return it }
        val title = channelRepository.getChatTitle(chatId).getOrNull()
        if (!title.isNullOrBlank()) chatTitleCache[source.identifier] = title
        return title
    }

    // Stage 1 results — local cache hits shown immediately
    private val _localResults = MutableStateFlow<List<Video>>(emptyList())
    val localResults: StateFlow<List<Video>> = _localResults

    // Stage 2 results — Telegram search results merged with local
    private val _telegramResults = MutableStateFlow<List<Video>>(emptyList())
    val telegramResults: StateFlow<List<Video>> = _telegramResults

    // Combined results — local first, then Telegram-only results appended
    val results: StateFlow<List<Video>> = combine(_localResults, _telegramResults) { local, telegram ->
        // Merge: local results first, then Telegram results not already in local
        val localIds = local.map { it.id }.toSet()
        local + telegram.filter { it.id !in localIds }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Loading state for Stage 2 Telegram search
    private val _isTelegramSearching = MutableStateFlow(false)
    val isTelegramSearching: StateFlow<Boolean> = _isTelegramSearching

    // Local video cache injected from HomeViewModel via setLocalVideos()
    private val _localVideoCache = MutableStateFlow<List<Video>>(emptyList())

    fun setLocalVideos(videos: List<Video>) {
        _localVideoCache.value = videos
    }

    // ── v1.1.10: Metrolist-style recent searches ────────────────────────────

    /** Stored recent queries, most recent first, capped at the user's display limit. */
    val searchHistory: kotlinx.coroutines.flow.StateFlow<List<String>> =
        kotlinx.coroutines.flow.combine(searchHistoryManager.history, searchHistoryManager.limit) { all, limit ->
            all.take(limit)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** v1.1.10: guard so one query is recorded ONCE per session, not on every filter flip. */
    private var lastRecordedQuery: String? = null

    private suspend fun recordSearchHistory(query: String) {
        val q = query.trim()
        if (q.length < 3 || q == lastRecordedQuery) return
        lastRecordedQuery = q
        searchHistoryManager.add(q)
    }

    /**
     * v1.1.18 (Metrolist parity — "recent search takes ANY text; it should only
     * record what was actually searched"): an EXPLICIT submit — the IME Search
     * key / a recent-chip tap. Typing alone no longer writes history; only this
     * call does.
     */
    fun submitSearch(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        _query.value = q
        viewModelScope.launch { recordSearchHistory(q) }
    }

    fun removeSearchHistoryEntry(query: String) {
        viewModelScope.launch { searchHistoryManager.remove(query) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { searchHistoryManager.clear() }
    }

    /** Fill the field with a recent query — v1.1.18: a chip tap is a real submit. */
    fun searchFromHistory(query: String) {
        submitSearch(query)
    }

    // Two-stage search job — started in init block, runs for the lifetime of the ViewModel
    // @OptIn moved to the function because init blocks cannot carry annotations in Kotlin
    init {
        startSearchJob()
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private fun startSearchJob() {
        viewModelScope.launch {
            combine(_query, _selectedSource) { q, src -> q to src }
                .debounce(300)
                .collectLatest { (q, selectedSrc) ->
                    if (q.isBlank()) {
                        _localResults.value = emptyList()
                        _telegramResults.value = emptyList()
                        return@collectLatest
                    }

                    // Stage 1 — search locally in already loaded/cached videos immediately.
                    // v1.1.19 (the "Uncle From Another World" case): the real title
                    // often lives in the file NAME or the CAPTION while the title
                    // field holds something generic ("vid S1E1") — all three fields
                    // are matched now.
                    val localHits = _localVideoCache.value.filter {
                        it.title.contains(q, ignoreCase = true) ||
                        it.fileName.contains(q, ignoreCase = true) ||
                        it.caption.contains(q, ignoreCase = true) ||
                        it.sourceLabel.contains(q, ignoreCase = true)
                    }
                    _localResults.value = localHits

                    // Stage 2 — perform Telegram source search for content not yet loaded locally
                    _isTelegramSearching.value = true
                    try {
                        // v1.1.18: the DEDUPED source list (same chat never searched twice).
                        val allSources = _dedupedSources.value
                        val filteredSources = if (selectedSrc == null) allSources
                            else allSources.filter { it.identifier == selectedSrc }
                        val telegramHits = coroutineScope {
                            filteredSources.map { source ->
                                async {
                                    val chatId = resolveChatId(source) ?: return@async emptyList<Video>()
                                    val chatTitle = chatTitleFor(source, chatId)
                                    channelRepository.searchChannelMedia(chatId, q)
                                        .getOrNull()
                                        ?.map { it.toVideo(source, chatTitle) }
                                        ?: emptyList()
                                }
                            }.awaitAll().flatten()
                        }
                        _telegramResults.value = telegramHits
                        // v1.1.18 (Metrolist parity): history records ONLY on explicit
                        // submit now (submitSearch) — a debounced keystroke is not a
                        // search. The old recordSearchHistory(q) here filled the
                        // recents with every intermediate prefix.
                    } catch (e: Exception) {
                        android.util.Log.e("SearchViewModel", "Telegram search failed", e)
                    } finally {
                        _isTelegramSearching.value = false
                    }
                }
        }
    }

    fun setQuery(q: String) { _query.value = q }
    fun setSelectedSource(identifier: String?) { _selectedSource.value = identifier }

    private suspend fun resolveChatId(source: TelegramSource): Long? {
        chatIdCache[source.identifier]?.let { return it }
        return channelRepository.resolveSource(source)
            .getOrNull()
            ?.also { chatIdCache[source.identifier] = it }
    }
}

// v1.1.15: [chatTitle] is the REAL channel name resolved via TDLib GetChat —
// the info sheet / card labels must never show the placeholder config name
// ("Test hasikit channel which is for testing purpose") again.
// v1.1.18 FIX (the "jinn wedding folder shows no files" bug): the search pipeline
// used to DROP fileName/caption/infoText/infoUrl/uploadDate — so search results
// parsed to DIFFERENT Samuh keys than the same videos from the feed, and folders
// opened from search came up empty. Every grouping-relevant field now flows
// through, matching the HomeViewModel mapping 1:1.
private fun TelegramMedia.toVideo(source: TelegramSource, chatTitle: String? = null) = Video(
    id = "${channelId}_${messageId}",
    title = title.ifBlank { fileName },
    thumbnail = null,
    videoUrl = "",
    telegramFileId = fileId.toString(),
    duration = duration.toLong() * 1000L,
    size = size,
    sourceLabel = chatTitle?.takeIf { it.isNotBlank() } ?: source.displayName,
    // Streamability logic — passed from TelegramMedia
    isStreamable = isStreamable,
    fileName = fileName,
    caption = caption,
    uploadDate = uploadDate,
    infoText = infoText,
    infoUrl = infoUrl,
    seasonHint = seasonHint
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    navController: NavController,
    viewModel: SearchViewModel,
    homeViewModel: com.trixsearch.hasikit.ui.screens.home.HomeViewModel
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val query by viewModel.query.collectAsState()
    // Two-stage search results — local + Telegram merged
    val results by viewModel.results.collectAsState()
    val isTelegramSearching by viewModel.isTelegramSearching.collectAsState()
    val availableSources by viewModel.availableSources.collectAsState()
    val selectedSource by viewModel.selectedSource.collectAsState()
    // v1.1.10 (Metrolist): the shared recent-searches store drives the blank state.
    val searchHistory by viewModel.searchHistory.collectAsState()

    // v1.1.7 (issue #15 pt.4): push the merged results into the HomeViewModel's
    // session catalog — the Player resolves videoIds against it, and because both
    // ViewModels outlive the search destination the results are RESTORED intact
    // when the user returns from the player ("save those results").
    androidx.compose.runtime.LaunchedEffect(results) {
        homeViewModel.cacheSearchResults(results)
    }

    // v1.1.7 (issue #15 pt.3): resolved in the composable body — t() is
    // @Composable and must NOT be called inside the non-composable onClick lambda.
    val notStreamableHint = t("search_not_streamable")

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text("Search", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(10.dp))
                // v1.1.18 (Metrolist parity): the search bar is now a FILLED PILL on
                // surfaceContainerHigh (Metrolist's SearchBarDefaults look) instead of
                // an outlined field, and carries an IME SEARCH action — pressing it
                // SUBMITS the query (which is also the only moment a recent-search
                // entry is written; typing alone never records).
                androidx.compose.material3.TextField(
                    value = query,
                    onValueChange = { viewModel.setQuery(it) },
                    placeholder = { Text("Search all sources…") },
                    leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setQuery("") }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Clear, "Clear", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Search
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSearch = { viewModel.submitSearch(query) }
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    singleLine = true,
                    colors = androidx.compose.material3.TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(Modifier.height(8.dp))
                // Source filter chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedSource == null,
                        onClick = { Haptics.tap(); viewModel.setSelectedSource(null) },
                        label = { Text("All") }
                    )
                    availableSources.forEach { source ->
                        FilterChip(
                            selected = selectedSource == source.identifier,
                            onClick = { Haptics.tap(); viewModel.setSelectedSource(source.identifier) },
                            label = { Text(source.displayName) }
                        )
                    }
                }
                // Stage 2 indicator — shown while Telegram search is in progress
                if (isTelegramSearching) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CurvyLoader(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text("Searching Telegram sources…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    ) { padding ->
        when {
            // v1.1.10 (Metrolist): blank field → the RECENT SEARCHES list — header with
            // a clear-all button (confirm dialog), one row per stored query with a
            // History icon, tap re-runs the search, trailing X removes that row
            // (confirm dialog). Identical store to the Home screen chips.
            query.isBlank() -> RecentSearchesPanel(
                padding = padding,
                history = searchHistory,
                onQueryPicked = { viewModel.searchFromHistory(it) },
                onRemoveOne = { viewModel.removeSearchHistoryEntry(it) },
                onClearAll = { viewModel.clearSearchHistory() }
            )
            results.isEmpty() && !isTelegramSearching -> {
                Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.SearchOff, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text("No results for \"$query\"", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        // v1.1.19: request it — the query pre-fills the content name.
                        androidx.compose.material3.Button(
                            onClick = {
                                navController.navigate(Screen.RequestContent.prefillRoute(query))
                            }
                        ) {
                            Icon(
                                Icons.Default.MovieFilter,
                                null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Request \"$query\"")
                        }
                    }
                }
            }
            else -> {
                val searchListState = androidx.compose.foundation.lazy.rememberLazyListState()
                // v1.1.16 समूह (Samuh v2): OFF by default (Advanced Settings → Samuh);
                // logical folders now (movies by name+year, series by show with
                // seasons). Tapping a folder OPENS THE FOLDER SCREEN over this
                // one — back returns to the search results (user spec).
                val samuhEnabled by com.trixsearch.hasikit.util.SamuhStore.flow(context)
                    .collectAsState(initial = false)
                val entries = androidx.compose.runtime.remember(results, samuhEnabled) {
                    if (samuhEnabled) groupVideos(results)
                    else results.map { MediaGrouping.Entry.Single(it) }
                }
                var samuhMenuFolder by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf<MediaGrouping.Entry.Folder<Video>?>(null)
                }
                // DRY: the one result-row renderer (plain rows + Samuh members).
                val renderRow: @Composable (com.trixsearch.hasikit.domain.model.Video) -> Unit = { video ->
                    HorizontalVideoCard(
                        video = video,
                        // v1.1.7 (issue #15 pt.3): "only open those files only
                        // which have streaming capacity … then only enable click
                        // to stream only on those files only" — non-streamable
                        // rows (or rows with no file id) show a hint instead of
                        // opening a player that can never start, and the download
                        // button stays the way in.
                        onClick = {
                            Haptics.tap()
                            val playable = video.isStreamable || video.isDownloaded
                            if (playable) {
                                navController.navigate(Screen.Player.createRoute(video.id))
                            } else {
                                // v1.1.20 (request: "don't play on touch the
                                // videos that are not streamable — instead start
                                // downloading them"): the tap starts the download
                                // instead of only hinting.
                                homeViewModel.startDownload(video)
                                android.widget.Toast.makeText(
                                    context,
                                    notStreamableHint,
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onDownloadClick = {
                            Haptics.tap()
                            homeViewModel.startDownload(video)
                        }
                    )
                }
                // Fast scroller wraps search results for quick navigation through long result lists
                FastScrollerBox(listState = searchListState) {
                LazyColumn(
                    state = searchListState,
                    modifier = Modifier.padding(padding),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(entries.size, key = { i ->
                        when (val e = entries[i]) {
                            is MediaGrouping.Entry.Single -> "search_${e.item.id}"
                            is MediaGrouping.Entry.Folder -> "samuh_search_${e.key}"
                        }
                    }) { i ->
                        when (val e = entries[i]) {
                            is MediaGrouping.Entry.Single -> renderRow(e.item)
                            is MediaGrouping.Entry.Folder -> {
                                com.trixsearch.hasikit.ui.components.SamuhFolderRow(
                                    displayName = e.displayTitle,
                                    fileCount = e.fileCount,
                                    kind = e.kind,
                                    totalSizeText = if (e.totalSize > 0) Formatters.formatBytes(e.totalSize) else null,
                                    badges = e.badges,
                                    imdbUrl = e.imdbUrl,
                                    thumbnailUrl = (e.posterItem as? Video)?.thumbnail,
                                    onClick = {
                                        // the folder screen opens OVER the search
                                        // screen; back returns here.
                                        navController.navigate(
                                            Screen.SamuhFolder.createRoute(e.key, "search")
                                        )
                                    },
                                    onLongClick = { samuhMenuFolder = e }
                                )
                            }
                        }
                    }
                }
                } // end FastScrollerBox
                // v1.1.16: the folder long-press popup — Download all (through the
                // shared HomeViewModel), every file name, the total size.
                samuhMenuFolder?.let { sf ->
                    SamuhFolderMenu(
                        folder = sf,
                        onDownloadAll = { toDownload -> toDownload.forEach { homeViewModel.startDownload(it) } },
                        onDismiss = { samuhMenuFolder = null }
                    )
                }
            }
        }
    }
}

/**
 * v1.1.10 (Metrolist): the blank-field recent-searches panel.
 *
 * Mirrors Metrolist's SearchEmptyState history section: a section header with a
 * clear-all affordance (confirm dialog first), then one row per stored query —
 * History icon + query text, tap re-runs the search, a trailing X removes that
 * single entry (confirm dialog first). With no history a quiet hint is shown.
 */
@Composable
private fun RecentSearchesPanel(
    padding: androidx.compose.foundation.layout.PaddingValues,
    history: List<String>,
    onQueryPicked: (String) -> Unit,
    onRemoveOne: (String) -> Unit,
    onClearAll: () -> Unit
) {
    var pendingRemove by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var pendingClearAll by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    pendingRemove?.let { entry ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(t("recent_searches_remove_one"), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
            text = { Text(entry) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { onRemoveOne(entry); pendingRemove = null }) {
                    Text(t("recent_searches_clear"))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingRemove = null }) { Text(t("cancel")) }
            }
        )
    }
    if (pendingClearAll) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingClearAll = false },
            title = { Text(t("recent_searches_clear_all"), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
            text = { Text("${history.size} " + t("recent_searches_title")) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { onClearAll(); pendingClearAll = false }) {
                    Text(t("recent_searches_clear"))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingClearAll = false }) { Text(t("cancel")) }
            }
        )
    }

    if (history.isEmpty()) {
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                t("search_no_recent"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.padding(padding).fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 16.dp, vertical = 8.dp
        )
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    t("recent_searches_title"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { pendingClearAll = true }) {
                    Text(t("recent_searches_clear"))
                }
            }
        }
        items(history, key = { it }) { entry ->
            ListItem(
                leadingContent = {
                    Icon(
                        androidx.compose.material.icons.Icons.Default.History,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                },
                headlineContent = {
                    Text(
                        entry,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                },
                trailingContent = {
                    androidx.compose.material3.IconButton(onClick = { pendingRemove = entry }) {
                        Icon(
                            androidx.compose.material.icons.Icons.Default.Close,
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                modifier = Modifier.clickable { Haptics.tap(); onQueryPicked(entry) }
            )
        }
    }
}
