package com.trixsearch.hasikit.ui.screens.samuh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.domain.model.DownloadState
import com.trixsearch.hasikit.ui.components.FastScrollerBox
import com.trixsearch.hasikit.ui.navigation.Screen
import com.trixsearch.hasikit.ui.screens.home.VideoActionsSheet
import com.trixsearch.hasikit.ui.screens.home.VideoInfoDialog
import com.trixsearch.hasikit.ui.screens.home.saveVideoToGallery
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.ImdbPoster
import com.trixsearch.hasikit.util.MediaGrouping
import com.trixsearch.hasikit.util.MediaParse
import com.trixsearch.hasikit.util.Samuh
import com.trixsearch.hasikit.util.SubtitleMatcher
import com.trixsearch.hasikit.util.TitleMessage
import com.trixsearch.hasikit.util.t

/**
 * v1.1.16 — the ONE shared MediaGrouping input set for [Video] items.
 * Home, Search and the folder screen all group through this, so the same file
 * lands in the SAME folder everywhere (DRY — one field mapping, no drift).
 * v1.1.18: carries the uploader's SEASON marker (sticker/format detection).
 */
val videoInputs = object : MediaGrouping.Inputs<Video> {
    override fun nameOf(item: Video): String = item.fileName.ifBlank { item.title }
    override fun captionOf(item: Video): String? = item.caption.takeIf { it.isNotBlank() }
    override fun infoTextOf(item: Video): String? = item.infoText
    override fun infoUrlOf(item: Video): String? = item.infoUrl
    override fun uploadDateOf(item: Video): Int = item.uploadDate
    override fun sizeOf(item: Video): Long = item.size
    override fun hasThumbnail(item: Video): Boolean = !item.thumbnail.isNullOrBlank()
    override fun seasonHintOf(item: Video): Int? = item.seasonHint
}

/** Group videos through the shared inputs (the single grouping call used app-wide). */
fun groupVideos(items: List<Video>): List<MediaGrouping.Entry<Video>> =
    Samuh.group(items, videoInputs)

/**
 * v1.1.20 — the folder-aware PLAY QUEUE (request: "by default playing next
 * video is enabled, see how VLC does it — if the video is from the same
 * folder, the next video of the series should play automatically").
 *
 * When [videoId] belongs to a SERIES or FRANCHISE folder inside [catalog], the
 * rest of THAT folder (in season → episode order) becomes the queue, so the
 * player auto-advances through the series exactly like VLC continuing a
 * directory. MOVIE folders deliberately return null — quality variants of one
 * film are not a play queue — and folder-less videos fall back to the feed
 * order the caller already had.
 */
fun folderQueueFor(videoId: String, catalog: List<Video>): List<Video>? {
    if (catalog.size < 2) return null
    val entries = runCatching { groupVideos(catalog) }.getOrDefault(emptyList())
    val folder = entries
        .filterIsInstance<MediaGrouping.Entry.Folder<Video>>()
        .firstOrNull { f ->
            f.kind != MediaGrouping.FolderKind.MOVIE && f.items.any { it.id == videoId }
        } ?: return null
    // Season → episode order: flatten the series structure the folder screen
    // itself renders (SeriesInfo → SeasonGroup → EpisodeGroup → items).
    val ordered = folder.series.flatMap { series ->
        series.seasons.flatMap { season -> season.episodes.flatMap { it.items } }
    }.ifEmpty { folder.items }
    val rest = ordered.dropWhile { it.id != videoId }.drop(1)
        .filter { it.telegramFileId.isNotBlank() }
    return rest.ifEmpty { null }
}

/** v1.1.20: display order for the quality filter chips (best first). */
private val QUALITY_ORDER = listOf(
    "2160p", "1440p", "1080p", "720p", "576p", "540p", "480p", "432p", "360p", "240p"
)

/** v1.1.20: the folder sort modes ("everything is sorted, all types of filters"). */
enum class FolderSort(val labelKey: String) {
    DEFAULT("folder_sort_default"),
    NEWEST("folder_sort_newest"),
    OLDEST("folder_sort_oldest"),
    NAME("folder_sort_name"),
    SIZE_LARGE("folder_sort_large_first"),   // v1.1.19 keys, reused (DRY)
    SIZE_SMALL("folder_sort_small_first")
}

/**
 * v1.1.16 — the समूह folder SCREEN, opened OVER the search/home screen.
 *
 * v1.1.20 (Prime Video / X redesign — "I want the looks and UI like Amazon
 * Prime; learn from the Figma Prime Video redesign"):
 *  - the HERO is a full-bleed poster with the title, year, badges, synopsis
 *    and the uploader's details (director / stars / language…) written at the
 *    BOTTOM of the image over a scrim — Prime's detail-page look. No static
 *    blur band anymore.
 *  - the blur now arrives ON SCROLL, X-(Twitter)-style: as the list scrolls
 *    up, a pinned bar fades in with a BLURRED copy of the poster behind the
 *    title — at rest the poster is perfectly clean.
 *  - Seasons render as COLLAPSIBLE dropdowns (chevron headers) — "cleaner UI".
 *  - Quality / language filters + a full sort row apply to EVERY folder kind
 *    (series too), and languages are canonicalized (hin ≡ hindi, tel ≡ telugu).
 *  - File rows show the REAL title (from the caption / title message) next to
 *    the FULL file name, with the duration as a chip ON the thumbnail — long
 *    names can no longer shove the duration around.
 *  - Download works from every row (the series/episode path used to be a no-op).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SamuhFolderScreen(
    navController: NavController,
    folderKey: String,
    source: String,
    homeViewModel: com.trixsearch.hasikit.ui.screens.home.HomeViewModel,
    searchViewModel: com.trixsearch.hasikit.ui.screens.search.SearchViewModel
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val feed by homeViewModel.videos.collectAsState()
    val homeSearchResults by homeViewModel.searchResults.collectAsState()
    val searchResults by searchViewModel.results.collectAsState()

    // The list this folder was opened from — same input, same deterministic key.
    val originList = when (source) {
        "search" -> searchResults
        "home-search" -> homeSearchResults
        else -> feed
    }

    // v1.1.21 PERF (low-end phones): grouping ran up to FOUR times per emission
    // (once per candidate list in the fallback chain), each pass re-clustering
    // the whole catalog. Each list is now grouped EXACTLY ONCE per emission and
    // the fallback chain scans the pre-computed results — with the year-bucketed
    // merge this is an order of magnitude less work on every recomposition.
    val groupedOrigin = remember(originList) { runCatching { groupVideos(originList) }.getOrDefault(emptyList()) }
    val groupedHome = remember(homeSearchResults) { runCatching { groupVideos(homeSearchResults) }.getOrDefault(emptyList()) }
    val groupedSearch = remember(searchResults) { runCatching { groupVideos(searchResults) }.getOrDefault(emptyList()) }
    val groupedFeed = remember(feed) { runCatching { groupVideos(feed) }.getOrDefault(emptyList()) }

    fun findFolder(entries: List<MediaGrouping.Entry<Video>>): MediaGrouping.Entry.Folder<Video>? =
        entries.firstOrNull {
            it is MediaGrouping.Entry.Folder && it.key == folderKey
        } as? MediaGrouping.Entry.Folder<Video>

    // v1.1.18 fallback chain: the origin first, then every other candidate list.
    val folder = remember(groupedOrigin, groupedHome, groupedSearch, groupedFeed, folderKey) {
        findFolder(groupedOrigin)
            ?: findFolder(groupedHome)
            ?: findFolder(groupedSearch)
            ?: findFolder(groupedFeed)
    }

    // v1.1.18: thumbnails for rows — search-pipeline videos carry thumbnail=null;
    // their feed twins (same id) usually have one.
    val feedById = remember(feed) { feed.associateBy { it.id } }

    val notStreamableHint = t("search_not_streamable")

    // v1.1.20: downloads start on tap for non-streamable files.
    fun play(video: Video) {
        Haptics.tap()
        if (video.isStreamable || video.isDownloaded) {
            navController.navigate(Screen.Player.createRoute(video.id))
        } else {
            homeViewModel.startDownload(video)
            android.widget.Toast.makeText(context, notStreamableHint, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // Long-press menu + info dialog state (the same components home uses).
    var menuVideo by remember { mutableStateOf<Video?>(null) }
    var infoVideo by remember { mutableStateOf<Video?>(null) }
    val videoInfo by homeViewModel.videoInfo.collectAsState()
    val videoInfoLoading by homeViewModel.videoInfoLoading.collectAsState()
    val savedIds by homeViewModel.savedIds.collectAsState()
    val forwardTargets by homeViewModel.forwardTargets.collectAsState()
    var forwardPickerFor by remember { mutableStateOf<Video?>(null) }

    // ── v1.1.20: the shared filter / sort state (every folder kind) ──────────
    val metas = remember(folder) {
        folder?.items?.associate { v ->
            v.id to MediaParse.parse(
                v.fileName.ifBlank { v.title }, v.caption.takeIf { it.isNotBlank() }
            )
        } ?: emptyMap()
    }
    val qualities = remember(metas) {
        metas.values.mapNotNull { it?.resolution }.distinct()
            .sortedBy { QUALITY_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }
    }
    // v1.1.20: hin ≡ hindi, tel ≡ telugu — ONE chip per language.
    val languages = remember(metas) {
        metas.values.flatMap { m -> m?.audioTags ?: emptyList() }
            .map { MediaParse.canonicalLanguage(it) }
            .distinct().sorted()
    }
    var qualityFilter by remember(folderKey) { mutableStateOf<String?>(null) }
    var languageFilter by remember(folderKey) { mutableStateOf<String?>(null) }
    var sortMode by remember(folderKey) { mutableStateOf(FolderSort.DEFAULT) }
    // Seasons the user COLLAPSED (dropdown state survives scrolling + config changes).
    var collapsedSeasons by rememberSaveable(folderKey) { mutableStateOf(setOf<String>()) }

    // v1.1.17 SRT: the folder's companion subtitle rows (below the variants).
    val folderSubtitles = remember(folder) {
        folder?.items?.mapNotNull { v ->
            v.subtitleFileName.takeIf { it.isNotBlank() }?.let { name ->
                SubtitleMatcher.baseName(name) to name
            }
        }?.distinctBy { it.first } ?: emptyList()
    }

    /** One flat, filtered + sorted list — used whenever a filter/sort is active. */
    fun flatVisible(items: List<Video>): List<Video> = items
        .filter { v ->
            val m = metas[v.id]
            val qOk = qualityFilter == null || m?.resolution == qualityFilter
            val lOk = languageFilter == null ||
                (m?.audioTags?.any { MediaParse.canonicalLanguage(it) == languageFilter } == true)
            qOk && lOk
        }
        .let { list ->
            when (sortMode) {
                FolderSort.DEFAULT -> list
                FolderSort.NEWEST -> list.sortedByDescending { it.uploadDate }
                FolderSort.OLDEST -> list.sortedBy { it.uploadDate }
                FolderSort.NAME -> list.sortedBy {
                    it.fileName.ifBlank { it.title }.lowercase()
                }
                FolderSort.SIZE_LARGE -> list.sortedByDescending { it.size }
                FolderSort.SIZE_SMALL -> list.sortedBy { it.size }
            }
        }

    val listState = rememberLazyListState()

    // v1.1.21: ONE row renderer for every folder list — the live download task
    // (pause/resume/stop parity with home) plus the ARCHIVE split. It is a
    // TOP-LEVEL composable (a local @Composable fun breaks kapt's Java stubs).
    val downloadTasksMap by homeViewModel.downloadTasks.collectAsState()

    if (folder == null) {
        Scaffold { padding ->
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    t("samuh_folder_gone"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        return
    }

    val anyFilterActive = qualityFilter != null || languageFilter != null || sortMode != FolderSort.DEFAULT

    Scaffold(
        // Edge-to-edge: the poster runs under the status bar (Prime look); the
        // hero and the pinned bar handle their own insets.
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            FastScrollerBox(listState = listState) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    // ── the HERO (Prime Video style) ─────────────────────────
                    item(key = "hero") {
                        FolderHeroHeader(folder = folder, listState = listState)
                    }

                    // ── filters + sort (every folder kind) ───────────────────
                    if (qualities.size >= 2 || languages.size >= 2 || folder.kind != MediaGrouping.FolderKind.MOVIE) {
                        item(key = "filters") {
                            FolderFilterSortBar(
                                qualities = qualities,
                                languages = languages,
                                qualityFilter = qualityFilter,
                                languageFilter = languageFilter,
                                sortMode = sortMode,
                                onQuality = { qualityFilter = it },
                                onLanguage = { languageFilter = it },
                                onSort = { sortMode = it }
                            )
                        }
                    }

                    val download: (Video) -> Unit = { homeViewModel.startDownload(it) }
                    val longPress: (Video) -> Unit = { menuVideo = it }

                    when {
                        // A filter/sort is active → one flat, filtered, sorted list
                        // (series grouping only makes sense in the default order).
                        anyFilterActive -> {
                            item(key = "flat_header") {
                                SectionLabel(
                                    t("samuh_versions"),
                                    flatVisible(folder.items).size
                                )
                            }
                            flatVisible(folder.items).forEach { video ->
                                item(key = "flat_${video.id}") {
                                    FolderFileRow(
                                        video = video,
                                        meta = metas[video.id],
                                        feedById = feedById,
                                        downloadTasks = downloadTasksMap,
                                        onPlay = { play(video) },
                                        onDownload = { homeViewModel.startDownload(video) },
                                        onLongPress = { menuVideo = video },
                                        onControl = { id, ctl ->
                                            when (ctl) {
                                                DownloadControl.PAUSE -> homeViewModel.pauseDownload(id)
                                                DownloadControl.RESUME -> homeViewModel.resumeDownload(id)
                                                DownloadControl.STOP -> homeViewModel.stopDownload(id)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        folder.kind == MediaGrouping.FolderKind.MOVIE -> {
                            item(key = "mv_header") {
                                SectionLabel(t("samuh_versions"), folder.fileCount)
                            }
                            folder.items.forEach { video ->
                                item(key = "mv_${video.id}") {
                                    FolderFileRow(
                                        video = video,
                                        meta = metas[video.id],
                                        feedById = feedById,
                                        downloadTasks = downloadTasksMap,
                                        onPlay = { play(video) },
                                        onDownload = { homeViewModel.startDownload(video) },
                                        onLongPress = { menuVideo = video },
                                        onControl = { id, ctl ->
                                            when (ctl) {
                                                DownloadControl.PAUSE -> homeViewModel.pauseDownload(id)
                                                DownloadControl.RESUME -> homeViewModel.resumeDownload(id)
                                                DownloadControl.STOP -> homeViewModel.stopDownload(id)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        folder.kind == MediaGrouping.FolderKind.SERIES -> {
                            item(key = "sv_header") {
                                SectionLabel(folder.displayTitle, folder.fileCount)
                            }
                            item(key = "sv_seasons") {
                                folder.series.firstOrNull()?.let { series ->
                                    SeasonsBlock(
                                        series = series,
                                        collapsedSeasons = collapsedSeasons,
                                        onToggleSeason = { key ->
                                            collapsedSeasons =
                                                if (key in collapsedSeasons) collapsedSeasons - key
                                                else collapsedSeasons + key
                                        },
                                        onPlay = { play(it) },
                                        onDownload = download,
                                        onLongPress = longPress,
                                        downloadTasks = downloadTasksMap,
                                        onDownloadControl = { id, ctl ->
                                            when (ctl) {
                                                DownloadControl.PAUSE -> homeViewModel.pauseDownload(id)
                                                DownloadControl.RESUME -> homeViewModel.resumeDownload(id)
                                                DownloadControl.STOP -> homeViewModel.stopDownload(id)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        else -> { // FRANCHISE
                            item(key = "fs_header") {
                                SectionLabel(folder.displayTitle, folder.fileCount)
                            }
                            folder.series.forEachIndexed { idx, series ->
                                item(key = "fs_$idx") {
                                    Column {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                "${series.title}  ·  ${series.itemCount}  ·  " +
                                                    t("samuh_seasons_count").replace("%1", series.seasonCount.toString()),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                            )
                                        }
                                        SeasonsBlock(
                                            series = series,
                                            collapsedSeasons = collapsedSeasons,
                                            onToggleSeason = { key ->
                                                collapsedSeasons =
                                                    if (key in collapsedSeasons) collapsedSeasons - key
                                                    else collapsedSeasons + key
                                            },
                                            onPlay = { play(it) },
                                            onDownload = download,
                                            onLongPress = longPress,
                                            downloadTasks = downloadTasksMap,
                                            onDownloadControl = { id, ctl ->
                                                when (ctl) {
                                                    DownloadControl.PAUSE -> homeViewModel.pauseDownload(id)
                                                    DownloadControl.RESUME -> homeViewModel.resumeDownload(id)
                                                    DownloadControl.STOP -> homeViewModel.stopDownload(id)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // v1.1.17 SRT: companion subtitle rows below the variants
                    // (computed ABOVE the LazyColumn — remember() cannot run in
                    // LazyListScope).
                    folderSubtitles.forEachIndexed { idx, (_, name) ->
                        item(key = "srt_$idx") { SubtitleFileRow(fileName = name) }
                    }
                }
            }

            // ── the X-(Twitter)-style pinned bar: blur arrives ON SCROLL ──────
            CollapsingPosterBar(
                folder = folder,
                listState = listState,
                onBack = { Haptics.tap(); navController.popBackStack() }
            )
        }
    }

    // ── the long-press action sheet + its dialogs (same as Home rows) ──
    menuVideo?.let { video ->
        VideoActionsSheet(
            video = video,
            isSaved = video.id in savedIds,
            downloadState = homeViewModel.downloadTasks.collectAsState().value[video.id]?.state,
            onDismiss = { menuVideo = null },
            onPlay = { menuVideo = null; play(video) },
            onInfo = { infoVideo = video; homeViewModel.loadVideoInfo(video) },
            onToggleSaved = { homeViewModel.toggleSaveForLater(video) },
            onDownload = { homeViewModel.startDownload(video) },
            onPauseDownload = { homeViewModel.pauseDownload(video.id) },
            onResumeDownload = { homeViewModel.resumeDownload(video.id) },
            onStopDownload = { homeViewModel.stopDownload(video.id) },
            onDeleteDownload = { homeViewModel.deleteDownload(video.id) },
            onForward = { homeViewModel.loadForwardTargets(); forwardPickerFor = video },
            onSaveToGallery = { saveVideoToGallery(context, video) }
        )
    }
    infoVideo?.let { iv ->
        VideoInfoDialog(
            video = iv,
            info = videoInfo,
            loading = videoInfoLoading,
            onDismiss = { infoVideo = null },
            onOpenUrl = { url ->
                runCatching {
                    context.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(url)
                        )
                    )
                }
            }
        )
    }
    // Forward picker — the shared home dialog (targets list + forward action).
    forwardPickerFor?.let { fp ->
        com.trixsearch.hasikit.ui.screens.home.ForwardPickerDialog(
            targets = forwardTargets,
            onDismiss = { forwardPickerFor = null },
            onPick = { target ->
                homeViewModel.forwardVideo(fp, target)
                forwardPickerFor = null
            }
        )
    }
}

// ── the hero ────────────────────────────────────────────────────────────────

/**
 * v1.1.20 — the Prime Video-style hero: a full-bleed poster with the title,
 * year, badges, the uploader's synopsis and the details (director / stars /
 * language…) written at the BOTTOM of the image over a scrim. No static blur —
 * the poster is clean at rest; [CollapsingPosterBar] brings the blur on scroll.
 */
@Composable
private fun FolderHeroHeader(
    folder: MediaGrouping.Entry.Folder<Video>,
    listState: androidx.compose.foundation.lazy.LazyListState
) {
    // v1.1.20: the uploader's structured details from the title message.
    val titleMessage = remember(folder.infoText) { TitleMessage.parse(folder.infoText) }
    val details = titleMessage?.details

    val imdbUrl = folder.imdbUrl
        ?: folder.items.firstNotNullOfOrNull { it.infoUrl?.takeIf { u -> ImdbPoster.imdbId(u) != null } }
    var imdbPoster by remember(imdbUrl) { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(imdbUrl) {
        if (imdbUrl != null) imdbPoster = ImdbPoster.fetchPoster(imdbUrl)
    }
    val posterItem = folder.posterItem
    val model = imdbPoster ?: posterItem?.thumbnail?.let { raw ->
        when {
            raw.startsWith("file://") || raw.startsWith("content://") || raw.startsWith("http") -> raw
            raw.startsWith("/") -> "file://$raw"
            else -> raw
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
    ) {
        if (model != null) {
            coil.compose.SubcomposeAsyncImage(
                model = model,
                contentDescription = folder.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Folder, null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(64.dp)
                    )
                }
            }
        }
        // The scrim keeps the bottom text readable (Prime's dark gradient).
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.25f),
                        0.35f to Color.Black.copy(alpha = 0.05f),
                        0.62f to Color.Black.copy(alpha = 0.55f),
                        1f to Color.Black.copy(alpha = 0.88f)
                    )
                )
        )
        // Everything the user needs, written UNDER the image over the scrim.
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    folder.displayTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                // v1.1.20: the members' year span ("2023-25" for a multi-year series).
                val years = folder.yearRange ?: folder.year?.toString()
                if (years != null) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            years,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            // Cert · runtime · genres · quality badges (one clean line).
            val contextBadges = listOfNotNull(
                details?.certification,
                details?.runtime,
                details?.genres
            )
            val badgeLine = (contextBadges + folder.badges.take(3)).distinct().take(6)
                .joinToString("  ·  ")
            if (badgeLine.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    badgeLine,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val synopsis = details?.synopsis
                ?: folder.items.firstNotNullOfOrNull { it.infoText?.takeIf { txt -> txt.isNotBlank() } }
            if (!synopsis.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    synopsis.lineSequence().firstOrNull { it.isNotBlank() } ?: synopsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // v1.1.20 (request: "what about the director name or actors name
            // which I sometimes put in the title message"): the details the
            // uploader writes — निर्देशक / लेखक / स्टार्स / Language / Release date.
            val detailRows = listOfNotNull(
                details?.director?.let { t("info_director") to it },
                details?.writers?.let { t("info_writers") to it },
                details?.stars?.let { t("info_stars") to it },
                details?.language?.let { t("info_language") to it },
                details?.releaseDate?.let { t("info_release") to it }
            )
            if (detailRows.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    detailRows.take(5).forEach { (label, value) ->
                        Row {
                            Text(
                                "$label: ",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.65f),
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                value,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.92f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                t("samuh_files_count").replace("%1", folder.fileCount.toString()) +
                    "  ·  " + Formatters.formatBytes(folder.totalSize),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f)
            )
        }
    }
}

/**
 * v1.1.21 (request: "first show the FULL header image — the blur starts when
 * someone scrolls and goes 0% to 100% with the scroll; the persistent bar
 * looks odd"): the pinned bar is now a TRUE glass strip — a blurred copy of
 * the poster PLUS a frosted fill + bottom hairline, all ramping from fully
 * transparent at rest to a solid frosted-glass bar at full scroll. At rest
 * the poster is perfectly clean; only the back button floats.
 */
@Composable
private fun CollapsingPosterBar(
    folder: MediaGrouping.Entry.Folder<Video>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onBack: () -> Unit
) {
    // 0f at rest → 1f once the hero is scrolled past ~140dp.
    val fraction by remember {
        derivedStateOf {
            val offset = if (listState.firstVisibleItemIndex > 0) 280
            else listState.firstVisibleItemScrollOffset
            (offset / 140f).coerceIn(0f, 1f)
        }
    }
    // Smooth the glass ramp (no jumpy first frame).
    val glass by animateFloatAsState(targetValue = fraction, label = "navGlass")
    val blurSupported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    val poster = folder.posterItem?.thumbnail?.let { raw ->
        when {
            raw.startsWith("file://") || raw.startsWith("content://") || raw.startsWith("http") -> raw
            raw.startsWith("/") -> "file://$raw"
            else -> raw
        }
    }

    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars)
            .height(58.dp)
    ) {
        if (glass > 0.01f) {
            androidx.compose.foundation.layout.Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = glass }
            ) {
                // The blurred poster behind the whole strip.
                if (poster != null && blurSupported) {
                    coil.compose.SubcomposeAsyncImage(
                        model = poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().blur(22.dp)
                    )
                }
                // The frosted fill + hairline — the actual "glass".
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.62f),
                                1f to Color.Black.copy(alpha = 0.78f)
                            )
                        )
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack, "Back",
                    tint = Color.White,
                    modifier = Modifier
                        .background(
                            if (glass < 0.5f) Color.Black.copy(alpha = 0.35f) else Color.Transparent,
                            CircleShape
                        )
                        .padding(2.dp)
                )
            }
            // The title rides the glass — fully readable once the bar settles.
            Text(
                folder.displayTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = glass }
            )
            Spacer(Modifier.width(48.dp))
        }
    }
}

// ── filters + sort ──────────────────────────────────────────────────────────

/**
 * v1.1.20 — the ONE filter/sort bar every folder kind shares: quality chips,
 * canonicalized language chips and the full sort row ("everything is sorted
 * and all types of filter should be there").
 */
@Composable
private fun FolderFilterSortBar(
    qualities: List<String>,
    languages: List<String>,
    qualityFilter: String?,
    languageFilter: String?,
    sortMode: FolderSort,
    onQuality: (String?) -> Unit,
    onLanguage: (String?) -> Unit,
    onSort: (FolderSort) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
    ) {
        if (qualities.size >= 2) {
            Text(
                t("folder_filter_quality"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = qualityFilter == null,
                    onClick = { Haptics.tap(); onQuality(null) },
                    label = { Text(t("folder_filter_all"), style = MaterialTheme.typography.labelSmall) }
                )
                qualities.forEach { q ->
                    FilterChip(
                        selected = qualityFilter == q,
                        onClick = { Haptics.tap(); onQuality(q) },
                        label = { Text(q.uppercase(), style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        if (languages.size >= 2) {
            Text(
                t("folder_filter_language"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = languageFilter == null,
                    onClick = { Haptics.tap(); onLanguage(null) },
                    label = { Text(t("folder_filter_all"), style = MaterialTheme.typography.labelSmall) }
                )
                languages.take(10).forEach { l ->
                    FilterChip(
                        selected = languageFilter == l,
                        onClick = { Haptics.tap(); onLanguage(l) },
                        label = {
                            Text(
                                l.replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        // The sort row — one chip per mode, the active one selected.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Sort, t("folder_sort"),
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            FolderSort.entries.forEach { mode ->
                FilterChip(
                    selected = sortMode == mode,
                    onClick = { Haptics.tap(); onSort(mode) },
                    label = { Text(t(mode.labelKey), style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

// ── seasons ─────────────────────────────────────────────────────────────────

/**
 * v1.1.20 — seasons as COLLAPSIBLE dropdowns (request: "inside the super
 * folder it shows Season 1, Season 2 — I want them like dropdown collapsible
 * so anybody can collapse them, which makes a cleaner UI"). Every season rides
 * behind a chevron header; episodes animate in/out.
 */
@Composable
private fun SeasonsBlock(
    series: MediaGrouping.SeriesInfo<Video>,
    collapsedSeasons: Set<String>,
    onToggleSeason: (String) -> Unit,
    onPlay: (Video) -> Unit,
    onDownload: (Video) -> Unit,
    onLongPress: (Video) -> Unit,
    downloadTasks: Map<String, com.trixsearch.hasikit.domain.model.DownloadTask> = emptyMap(),
    onDownloadControl: (String, DownloadControl) -> Unit = { _, _ -> }
) {
    Column(Modifier.fillMaxWidth()) {
        series.seasons.forEach { season ->
            val label = when (season.season) {
                null -> t("samuh_episodes_label")
                0 -> t("samuh_special_season")
                else -> t("samuh_season_label").replace("%1", season.season.toString())
            }
            val key = "${series.title}|${season.season}"
            val expanded = key !in collapsedSeasons
            SeasonHeader(
                title = label,
                count = season.episodeCount,
                expanded = expanded,
                onToggle = { Haptics.tap(); onToggleSeason(key) }
            )
            AnimatedVisibility(visible = expanded) {
                Column {
                    season.episodes.forEach { episode ->
                        EpisodeBlock(episode, onPlay, onDownload, onLongPress, downloadTasks, onDownloadControl)
                    }
                }
            }
        }
    }
}

/** One collapsible season header — title, episode count, rotating chevron. */
@Composable
private fun SeasonHeader(title: String, count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 3.dp)
            .clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Text(
                "· $count",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) t("season_collapse") else t("season_expand"),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * One episode (with its quality variants) inside a season. v1.1.21: carries the
 * per-row download task so episode rows pause/resume/stop like home cards.
 */
@Composable
private fun EpisodeBlock(
    episode: MediaGrouping.EpisodeGroup<Video>,
    onPlay: (Video) -> Unit,
    onDownload: (Video) -> Unit,
    onLongPress: (Video) -> Unit,
    downloadTasks: Map<String, com.trixsearch.hasikit.domain.model.DownloadTask> = emptyMap(),
    onDownloadControl: (String, DownloadControl) -> Unit = { _, _ -> }
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (episode.label.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Text(
                    episode.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        episode.items.forEach { video ->
            VariantRow(
                video = video,
                meta = null,
                label = null,
                onPlay = { onPlay(video) },
                onDownload = { if (!video.isDownloaded) onDownload(video) },
                onLongPress = { onLongPress(video) },
                downloadState = downloadTasks[video.id]?.state,
                onPauseDownload = { onDownloadControl(video.id, DownloadControl.PAUSE) },
                onResumeDownload = { onDownloadControl(video.id, DownloadControl.RESUME) },
                onStopDownload = { onDownloadControl(video.id, DownloadControl.STOP) }
            )
        }
    }
}

/** v1.1.21: the download control the row buttons ask the screen to perform. */
enum class DownloadControl { PAUSE, RESUME, STOP }

/** v1.1.21: archive extensions — the folder's downloadable "exception" rows. */
fun isArchiveName(fileName: String): Boolean {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return ext in setOf("zip", "rar", "7z", "tar", "gz", "tgz", "iso") ||
        Regex("^z\\d{2}$").matches(ext)
}

/** One section header with a count ("Season 1 · 24"). */
@Composable
private fun SectionLabel(title: String, count: Int) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        if (count > 0) {
            Spacer(Modifier.width(6.dp))
            Text(
                "· $count",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ── the file rows ───────────────────────────────────────────────────────────

/**
 * v1.1.21 — ONE row renderer for every flat folder list: the live download
 * task (pause/resume/stop, main-screen parity) plus the ARCHIVE split —
 * .zip/.rar files render as download-only exception rows.
 */
@Composable
private fun FolderFileRow(
    video: Video,
    meta: MediaParse.Meta?,
    feedById: Map<String, Video>,
    downloadTasks: Map<String, com.trixsearch.hasikit.domain.model.DownloadTask>,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onLongPress: () -> Unit,
    onControl: (String, DownloadControl) -> Unit
) {
    val task = downloadTasks[video.id]
    if (meta?.isArchive == true || isArchiveName(video.fileName)) {
        ArchiveRow(
            video = video,
            onDownload = onDownload,
            downloadState = task?.state,
            onPauseDownload = { onControl(video.id, DownloadControl.PAUSE) },
            onResumeDownload = { onControl(video.id, DownloadControl.RESUME) },
            onStopDownload = { onControl(video.id, DownloadControl.STOP) }
        )
    } else {
        VariantRow(
            video = feedById[video.id] ?: video,
            meta = meta,
            label = null,
            onPlay = onPlay,
            onDownload = onDownload,
            onLongPress = onLongPress,
            downloadState = task?.state,
            onPauseDownload = { onControl(video.id, DownloadControl.PAUSE) },
            onResumeDownload = { onControl(video.id, DownloadControl.RESUME) },
            onStopDownload = { onControl(video.id, DownloadControl.STOP) }
        )
    }
}

/**
 * v1.1.20 — one file row inside a folder:
 *  - the REAL title (from the caption / title message) ABOVE the full file
 *    name when the two differ ("match caption + video name — if both differ,
 *    put both of them in the name of the video"),
 *  - the FULL release name below it (never compromised),
 *  - the DURATION as a chip ON the thumbnail — long names can no longer make
 *    it look odd — plus quality / size / language / subtitle hints on their
 *    own meta line.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VariantRow(
    video: Video,
    meta: MediaParse.Meta?,
    label: String?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onLongPress: () -> Unit,
    // v1.1.21: live download controls — the button becomes pause/resume/stop
    // with a progress bar while a download runs (main-screen parity).
    downloadState: DownloadState? = null,
    onPauseDownload: () -> Unit = {},
    onResumeDownload: () -> Unit = {},
    onStopDownload: () -> Unit = {}
) {
    // v1.1.20: the caption's title — shown above the file name when different.
    val captionTitle = meta?.displayTitle
        ?: MediaParse.parse(
            video.fileName.ifBlank { video.title },
            video.caption.takeIf { it.isNotBlank() }
        )?.displayTitle
    val fileName = video.fileName.ifBlank { video.title }
    val showCaptionTitle = captionTitle != null &&
        MediaParse.normalizeTitle(captionTitle) != MediaParse.normalizeTitle(fileName) &&
        !fileName.contains(captionTitle!!, ignoreCase = true)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onPlay,
                onLongClick = { Haptics.tap(); onLongPress() }
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The thumbnail — same art the home cards show, with the duration chip.
        Box(
            modifier = Modifier
                .size(width = 104.dp, height = 58.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(10.dp)
                )
        ) {
            val thumbModel = video.thumbnail?.let { raw ->
                when {
                    raw.startsWith("file://") || raw.startsWith("content://") || raw.startsWith("http") -> raw
                    raw.startsWith("/") -> "file://$raw"
                    else -> raw
                }
            }
            if (thumbModel != null) {
                coil.compose.SubcomposeAsyncImage(
                    model = thumbModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.PlayArrow, null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            // v1.1.20: the duration rides ON the thumbnail — never squeezed.
            if (video.duration > 0) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp)
                ) {
                    Text(
                        Formatters.formatTime(video.duration),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
            if (video.isDownloaded) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp)
                ) {
                    Icon(
                        Icons.Default.DownloadDone, null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp).padding(1.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            if (showCaptionTitle && captionTitle != null) {
                // The REAL title from the caption / title message.
                Text(
                    captionTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // The FULL release name — every detail stays visible (2 lines).
            Text(
                fileName,
                style = MaterialTheme.typography.bodySmall,
                color = if (showCaptionTitle) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                softWrap = true,
                overflow = TextOverflow.Ellipsis
            )
            // Meta line: variant label · size · language · subtitle hint.
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!label.isNullOrBlank()) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                } else {
                    val res = meta?.resolution
                    if (res != null) {
                        Text(
                            res.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (video.size > 0) {
                    Text(
                        Formatters.formatBytes(video.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // v1.1.20: canonical languages ("hin" and "hindi" are ONE).
                val langs = meta?.audioTags
                    ?.map { MediaParse.canonicalLanguage(it) }
                    ?.distinct()
                    ?.take(2)
                    ?.joinToString(" + ")
                if (!langs.isNullOrBlank()) {
                    Text(
                        langs.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // v1.1.17 SRT: a companion subtitle rides with this download.
                if (video.subtitleFileName.isNotBlank()) {
                    val videoBase = SubtitleMatcher.baseName(fileName)
                    val srtBase = SubtitleMatcher.baseName(video.subtitleFileName)
                    Text(
                        if (videoBase == srtBase) t("subtitle_downloaded_with_video")
                        else t("subtitle_matched_by_duration"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        IconButton(onClick = { Haptics.tap(); onPlay() }) {
            Icon(Icons.Filled.PlayArrow, "Play", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        // v1.1.21: the same stateful download button the home cards use —
        // Download → Pause/Resume + Stop while it runs, done-check after.
        when {
            video.isDownloaded -> Icon(
                Icons.Default.DownloadDone, "Downloaded",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            downloadState != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    Haptics.tap()
                    when (downloadState) {
                        DownloadState.PAUSED -> onResumeDownload()
                        else -> onPauseDownload()
                    }
                }) {
                    Icon(
                        if (downloadState == DownloadState.PAUSED) Icons.Default.PlayArrow else Icons.Default.Pause,
                        if (downloadState == DownloadState.PAUSED) "Resume" else "Pause",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { Haptics.tap(); onStopDownload() }) {
                    Icon(
                        Icons.Default.Close, "Stop",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            else -> IconButton(onClick = { Haptics.tap(); onDownload() }) {
                Icon(
                    Icons.Default.Download, "Download",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * v1.1.21 (request: "leave .zip and .rar as exceptions, but mention them in
 * the folder so someone can download them"): the ARCHIVE exception row —
 * folder icon + name + an "archive" badge + download (no play — Hasikit
 * cannot play an archive).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArchiveRow(
    video: Video,
    onDownload: () -> Unit,
    downloadState: DownloadState?,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onStopDownload: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { Haptics.tap(); onDownload() },
                onLongClick = { Haptics.tap(); onDownload() }
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 104.dp, height = 58.dp)
                .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.FolderZip, null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                video.fileName.ifBlank { video.title },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                softWrap = true,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    t("archive_badge"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.SemiBold
                )
                if (video.size > 0) {
                    Text(
                        Formatters.formatBytes(video.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        when {
            video.isDownloaded -> Icon(
                Icons.Default.DownloadDone, null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            downloadState != null -> Row {
                IconButton(onClick = {
                    Haptics.tap()
                    when (downloadState) {
                        DownloadState.PAUSED -> onResumeDownload()
                        else -> onPauseDownload()
                    }
                }) {
                    Icon(
                        if (downloadState == DownloadState.PAUSED) Icons.Default.PlayArrow else Icons.Default.Pause, null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { Haptics.tap(); onStopDownload() }) {
                    Icon(Icons.Default.Close, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                }
            }
            else -> IconButton(onClick = { Haptics.tap(); onDownload() }) {
                Icon(Icons.Default.Download, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * v1.1.17 SRT: the "odd" subtitle-file row inside a Samuh folder — visually
 * distinct from the video variants (caption icon, tinted badge, no play button).
 */
@Composable
private fun SubtitleFileRow(fileName: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.ClosedCaption,
            null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                fileName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                t("subtitle_file_badge") + " · " + t("subtitle_downloaded_with_video"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

/**
 * v1.1.16 — the long-press popup for a collapsed folder row (search/home
 * lists). v1.1.20 (request: "it should show a little title about the folder
 * with its years like 2023-25, files number, total size, file names, the IMDb
 * poster and the info about the movie/series — so a person can detect the
 * series without opening it"): poster + year span + the uploader's details
 * (director / stars / synopsis) now ride above the file list.
 */
@Composable
fun SamuhFolderMenu(
    folder: MediaGrouping.Entry.Folder<Video>,
    onDownloadAll: (List<Video>) -> Unit,
    onDismiss: () -> Unit
) {
    val titleMessage = remember(folder.infoText) { TitleMessage.parse(folder.infoText) }
    val details = titleMessage?.details
    val imdbUrl = folder.imdbUrl
        ?: folder.items.firstNotNullOfOrNull { it.infoUrl?.takeIf { u -> ImdbPoster.imdbId(u) != null } }
    var posterUrl by remember(imdbUrl) { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(imdbUrl) {
        if (imdbUrl != null) posterUrl = ImdbPoster.fetchPoster(imdbUrl)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Folder, null) },
        title = {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                Text(folder.displayTitle, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val years = folder.yearRange ?: folder.year?.toString()
                if (years != null) {
                    Text(
                        years,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        text = {
            Column {
                Text(
                    t("samuh_files_count").replace("%1", folder.fileCount.toString()) +
                        "  •  " + t("samuh_total_size").replace("%1", Formatters.formatBytes(folder.totalSize)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // v1.1.20: the poster + the uploader's info about the movie.
                if (posterUrl != null) {
                    Spacer(Modifier.height(10.dp))
                    coil.compose.SubcomposeAsyncImage(
                        model = posterUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
                val infoBits = listOfNotNull(
                    details?.director?.let { "${t("info_director")}: $it" },
                    details?.stars?.let { "${t("info_stars")}: $it" },
                    details?.language?.let { "${t("info_language")}: $it" }
                )
                if (infoBits.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    infoBits.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val synopsis = details?.synopsis
                    ?: folder.items.firstNotNullOfOrNull { it.infoText?.takeIf { txt -> txt.isNotBlank() } }
                if (!synopsis.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        synopsis.lineSequence().firstOrNull { l -> l.isNotBlank() } ?: synopsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    t("samuh_files_inside"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                // Every file name inside — scrollable, capped so huge folders stay light.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((folder.items.size.coerceAtMost(40) * 30).coerceAtMost(320).dp)
                ) {
                    LazyColumn {
                        items(folder.items.size) { i ->
                            val v = folder.items[i]
                            Text(
                                v.fileName.ifBlank { v.title },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(onClick = {
                Haptics.tap()
                onDownloadAll(folder.items.filter { !it.isDownloaded })
                onDismiss()
            }) {
                Icon(Icons.Default.Download, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("samuh_download_all"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("cancel")) }
        }
    )
}
