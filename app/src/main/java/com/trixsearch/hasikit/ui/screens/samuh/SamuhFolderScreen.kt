package com.trixsearch.hasikit.ui.screens.samuh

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.trixsearch.hasikit.util.Samuh
import com.trixsearch.hasikit.util.SubtitleMatcher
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
 * v1.1.16 — the समूह folder SCREEN, opened OVER the search/home screen.
 *
 * v1.1.18 (Netflix/Hotstar parity, request: "if someone opens a folder, the
 * folder shows the About Info of the movie/series at the top like Netflix /
 * Hotstar"): the screen now opens with a HERO header — poster (IMDb art or the
 * Telegram thumbnail), title + year + badges, and the channel's About text —
 * followed by the file rows, which now carry THUMBNAILS like the home cards and
 * a full LONG-PRESS menu (play/save/download/forward/info, the same sheet as
 * home).
 *
 * v1.1.18 FIX (the "jinn wedding folder shows no files" bug): folders opened
 * from the HOME screen's SEARCH RESULTS used to arrive with src="home", so the
 * screen re-derived the folder from the FEED — which never contains deep
 * history hits — and came up empty. The origin now says "home-search" and, as a
 * belt-and-braces fallback, a folder missing from its origin list is looked up
 * in the OTHER lists (search results / Search-screen results / feed) before
 * giving up.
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
    // v1.1.18: "home-search" = a folder opened from the HOME screen's search
    // results (its key was computed over homeViewModel.searchResults).
    val originList = when (source) {
        "search" -> searchResults
        "home-search" -> homeSearchResults
        else -> feed
    }

    fun findFolder(list: List<Video>): MediaGrouping.Entry.Folder<Video>? =
        groupVideos(list).firstOrNull {
            it is MediaGrouping.Entry.Folder && it.key == folderKey
        } as? MediaGrouping.Entry.Folder<Video>

    // v1.1.18 fallback chain: the origin first, then every other candidate list —
    // a live search re-emission (Stage 2 landing) used to leave the screen empty.
    val folder = remember(originList, feed, homeSearchResults, searchResults, folderKey) {
        findFolder(originList)
            ?: findFolder(homeSearchResults)
            ?: findFolder(searchResults)
            ?: findFolder(feed)
    }

    // v1.1.18: thumbnails for rows — search-pipeline videos carry thumbnail=null;
    // their feed twins (same id) usually have one.
    val feedById = remember(feed) { feed.associateBy { it.id } }

    val notStreamableHint = t("search_not_streamable")

    // v1.1.18: hoisted OUT of the Scaffold body — the long-press action sheet
    // (rendered after it) shares the same play logic.
    fun play(video: Video) {
        Haptics.tap()
        if (video.isStreamable || video.isDownloaded) {
            navController.navigate(Screen.Player.createRoute(video.id))
        } else {
            android.widget.Toast.makeText(context, notStreamableHint, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // v1.1.18: long-press menu + info dialog state (the same components home uses).
    var menuVideo by remember { mutableStateOf<Video?>(null) }
    var infoVideo by remember { mutableStateOf<Video?>(null) }
    val videoInfo by homeViewModel.videoInfo.collectAsState()
    val videoInfoLoading by homeViewModel.videoInfoLoading.collectAsState()
    val savedIds by homeViewModel.savedIds.collectAsState()
    val forwardTargets by homeViewModel.forwardTargets.collectAsState()
    var forwardPickerFor by remember { mutableStateOf<Video?>(null) }
    val downloadTasks by homeViewModel.downloadTasks.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            folder?.displayTitle ?: t("samuh_folder_title"),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (folder != null) {
                            Text(
                                t("samuh_files_count").replace("%1", folder.fileCount.toString()) +
                                    "  •  " + Formatters.formatBytes(folder.totalSize),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { Haptics.tap(); navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (folder == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    t("samuh_folder_gone"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            return@Scaffold
        }

        // ── v1.1.19: the SUPER-FOLDER filter state (hoisted ABOVE the LazyColumn —
        // LazyListScope content is not a composable context) ────────────────────
        // "under this we can categorise things as per quality, language and size
        // (filters)" — chips for quality and audio language + a size sort toggle,
        // derived from each file's parsed Meta (cached by MediaParse).
        val metas = remember(folder) {
            folder.items.associate { v ->
                v.id to com.trixsearch.hasikit.util.MediaParse.parse(
                    v.fileName.ifBlank { v.title }, v.caption.takeIf { it.isNotBlank() }
                )
            }
        }
        val qualities = remember(metas) {
            metas.values.mapNotNull { it?.resolution }.distinct()
                .sortedBy { QUALITY_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }
        }
        val languages = remember(metas) {
            metas.values.flatMap { m -> m?.audioTags ?: emptyList() }.distinct().sorted()
        }
        var qualityFilter by remember(folder.key) { mutableStateOf<String?>(null) }
        var languageFilter by remember(folder.key) { mutableStateOf<String?>(null) }
        var largeFirst by remember(folder.key) { mutableStateOf(false) }
        val visibleItems = remember(folder, qualityFilter, languageFilter, largeFirst) {
            folder.items
                .filter { v ->
                    val m = metas[v.id]
                    val qOk = qualityFilter == null || m?.resolution == qualityFilter
                    val lOk = languageFilter == null ||
                        (m?.audioTags?.any { it.equals(languageFilter, ignoreCase = true) } == true)
                    qOk && lOk
                }
                .let { list -> if (largeFirst) list.sortedByDescending { it.size } else list }
        }
        // v1.1.17 SRT: the folder's companion subtitle rows (below the variants).
        val folderSubtitles = remember(folder) {
            folder.items
                .mapNotNull { v ->
                    v.subtitleFileName.takeIf { it.isNotBlank() }?.let { name ->
                        SubtitleMatcher.baseName(name) to name
                    }
                }
                .distinctBy { it.first }
        }

        val listState = rememberLazyListState()
        FastScrollerBox(listState = listState) {
            LazyColumn(
                state = listState,
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                // ── v1.1.18: the Netflix/Hotstar HERO header ─────────────────────
                item(key = "hero") {
                    FolderHeroHeader(folder = folder)
                }
                when (folder.kind) {
                    MediaGrouping.FolderKind.MOVIE -> {
                        item(key = "mv_header") {
                            SectionLabel(
                                t("samuh_versions"),
                                if (visibleItems.size != folder.fileCount) visibleItems.size else folder.fileCount
                            )
                        }
                        if (qualities.size >= 2 || languages.size >= 2) {
                            item(key = "mv_filters") {
                                MovieFolderFilterBar(
                                    qualities = qualities,
                                    languages = languages,
                                    qualityFilter = qualityFilter,
                                    languageFilter = languageFilter,
                                    largeFirst = largeFirst,
                                    onQuality = { qualityFilter = it },
                                    onLanguage = { languageFilter = it },
                                    onToggleSize = { largeFirst = !largeFirst }
                                )
                            }
                        }
                        visibleItems.forEach { video ->
                            item(key = "mv_${video.id}") {
                                VariantRow(
                                    video = feedById[video.id] ?: video,
                                    label = null,
                                    onPlay = { play(video) },
                                    onDownload = { homeViewModel.startDownload(video) },
                                    onLongPress = { menuVideo = video }
                                )
                            }
                        }
                        // v1.1.17 SRT (request: "it also shows the .srt as a subtitle
                        // file — an odd row"): the companion .srt documents render as
                        // distinct subtitle rows below the movie variants.
                        folderSubtitles.forEachIndexed { idx, (_, name) ->
                            item(key = "mv_srt_$idx") { SubtitleFileRow(fileName = name) }
                        }
                    }
                    MediaGrouping.FolderKind.SERIES -> {
                        item(key = "sv_header") { SectionLabel(folder.displayTitle, folder.fileCount) }
                        item(key = "sv_seasons") {
                            // v1.1.17: firstOrNull guard — an (impossible-by-construction)
                            // empty series list must not crash the folder screen.
                            folder.series.firstOrNull()?.let { series ->
                                SeasonsBlock(series = series, onPlay = { play(it) }, onLongPress = { menuVideo = it })
                            }
                        }
                    }
                    MediaGrouping.FolderKind.FRANCHISE -> {
                        item(key = "fs_header") { SectionLabel(folder.displayTitle, folder.fileCount) }
                        folder.series.forEachIndexed { idx, series ->
                            item(key = "fs_$idx") {
                                Column {
                                    // Sub-series banner (e.g. "Dragon Ball Z · 290 files").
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
                                    SeasonsBlock(series = series, onPlay = { play(it) }, onLongPress = { menuVideo = it })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── v1.1.18: the long-press action sheet + its dialogs (same as Home rows) ──
    menuVideo?.let { video ->
        VideoActionsSheet(
            video = video,
            isSaved = video.id in savedIds,
            downloadState = downloadTasks[video.id]?.state,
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

/**
 * v1.1.18 — the Netflix/Hotstar-style hero header for a Samuh folder: a 16:9
 * poster backdrop (IMDb art from the channel info link, falling back to the
 * Telegram thumbnail), the title + year + badges over a gradient scrim, the
 * About text from the channel's info message, and a View-Info button.
 */
@Composable
private fun FolderHeroHeader(
    folder: MediaGrouping.Entry.Folder<Video>
) {
    // Best info text among members (the channel's movie description).
    val aboutText = folder.items.firstNotNullOfOrNull { it.infoText?.takeIf { it.isNotBlank() } }
    val imdbUrl = folder.items.firstNotNullOfOrNull { it.infoUrl?.takeIf { u -> ImdbPoster.imdbId(u) != null } }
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
    // v1.1.19: the About info writes ON the image's bottom over a frosted/blurred
    // band (request: "the info of it should be written below the image with a
    // little blur over the image") — the View Info button is gone; the text is
    // right there. Real blur needs API 31+; older Androids keep the scrim.
    val blurSupported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .height(230.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
    ) {
        if (model != null) {
            coil.compose.SubcomposeAsyncImage(
                model = model,
                contentDescription = folder.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // No art at all — the folder icon on a tonal backdrop.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Folder, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(56.dp)
                )
            }
        }
        // The frosted band: a blurred COPY of the same artwork (API 31+) with a
        // scrim on top — Netflix-subtitle-glass legibility for the About text.
        if (model != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(120.dp)
                    .then(
                        if (blurSupported) Modifier.blur(22.dp) else Modifier
                    )
            ) {
                coil.compose.SubcomposeAsyncImage(
                    model = model,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(120.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.15f),
                        1f to Color.Black.copy(alpha = 0.72f)
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp)
        ) {
            Text(
                folder.displayTitle + (folder.year?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (folder.badges.isNotEmpty()) {
                Text(
                    folder.badges.take(4).joinToString("  ·  "),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!aboutText.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    aboutText,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

/** v1.1.19: display order for the quality filter chips (best first). */
private val QUALITY_ORDER = listOf(
    "2160p", "1440p", "1080p", "720p", "576p", "540p", "480p", "432p", "360p", "240p"
)

/**
 * v1.1.19: the super-folder FILTER BAR — quality chips, language chips and a
 * size sort toggle (request: "categorise things as per quality, language and
 * size (filters)").
 */
@Composable
private fun MovieFolderFilterBar(
    qualities: List<String>,
    languages: List<String>,
    qualityFilter: String?,
    languageFilter: String?,
    largeFirst: Boolean,
    onQuality: (String?) -> Unit,
    onLanguage: (String?) -> Unit,
    onToggleSize: () -> Unit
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
                languages.take(8).forEach { l ->
                    FilterChip(
                        selected = languageFilter.equals(l, ignoreCase = true),
                        onClick = { Haptics.tap(); onLanguage(l) },
                        label = { Text(l.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        FilterChip(
            selected = largeFirst,
            onClick = { Haptics.tap(); onToggleSize() },
            leadingIcon = {
                Icon(
                    if (largeFirst) Icons.Default.SwapVert else Icons.Default.Sort,
                    null,
                    modifier = Modifier.size(14.dp)
                )
            },
            label = {
                Text(
                    t("folder_filter_size") + " · " +
                        t(if (largeFirst) "folder_sort_large_first" else "folder_sort_small_first"),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        )
        Spacer(Modifier.height(4.dp))
    }
}

/** Season sections of one series: "Season 1 / Special Season / Episodes" → episodes → variants. */
@Composable
private fun SeasonsBlock(
    series: MediaGrouping.SeriesInfo<Video>,
    onPlay: (Video) -> Unit,
    onLongPress: (Video) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        series.seasons.forEach { season ->
            val label = when (season.season) {
                null -> t("samuh_episodes_label")
                0 -> t("samuh_special_season")
                else -> t("samuh_season_label").replace("%1", season.season.toString())
            }
            SectionLabel(label, season.episodeCount)
            season.episodes.forEach { episode ->
                EpisodeBlock(episode, onPlay, onLongPress)
            }
        }
    }
}

/** One episode (with its quality variants) inside a season. */
@Composable
private fun EpisodeBlock(
    episode: MediaGrouping.EpisodeGroup<Video>,
    onPlay: (Video) -> Unit,
    onLongPress: (Video) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        episode.metas.firstOrNull()?.let { head ->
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
        }
        episode.items.forEachIndexed { i, video ->
            VariantRow(
                video = video,
                label = episode.metas.getOrNull(i)?.variantLabel?.takeIf { it.isNotBlank() },
                onPlay = { onPlay(video) },
                onDownload = { },
                onLongPress = { onLongPress(video) }
            )
        }
    }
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

/**
 * One file row inside a folder: THUMBNAIL (v1.1.18 — same art as the home
 * cards), name, variant label, size, play + download actions — and a full
 * LONG-PRESS menu (v1.1.18 request).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VariantRow(
    video: Video,
    label: String?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onLongPress: () -> Unit
) {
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
        // v1.1.18: the thumbnail — same art the home cards show (Telegram
        // thumbnail / downloaded-file path), 16:9 rounded, 96×54.
        Box(
            modifier = Modifier
                .size(width = 96.dp, height = 54.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(8.dp)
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
            if (video.isDownloaded) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp)
                ) {
                    Icon(
                        Icons.Default.DownloadDone, null,
                        tint = Color.White,
                        modifier = Modifier.size(11.dp).padding(1.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                video.fileName.ifBlank { video.title },
                style = MaterialTheme.typography.bodyMedium,
                // v1.1.19 (request: "folder names should show as FULL, not
                // compromised — they have useful details"): the complete release
                // name wraps up to 3 lines instead of one ellipsized line.
                maxLines = 3,
                softWrap = true,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!label.isNullOrBlank()) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                if (video.size > 0) {
                    Text(
                        Formatters.formatBytes(video.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (video.duration > 0) {
                    Text(
                        Formatters.formatTime(video.duration),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // v1.1.17 SRT: a companion subtitle rides along with this download —
                // exact name match shows the plain hint, a same-runtime variant
                // (the tamil-tel 720p case) says WHY it applies.
                if (video.subtitleFileName.isNotBlank()) {
                    val videoBase = SubtitleMatcher.baseName(video.fileName.ifBlank { video.title })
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
        IconButton(onClick = { Haptics.tap(); if (!video.isDownloaded) onDownload() }) {
            Icon(
                if (video.isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                "Download",
                tint = if (video.isDownloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * v1.1.17 SRT: the "odd" subtitle-file row inside a Samuh folder — visually
 * distinct from the video variants (caption icon, tinted badge, no play button):
 * "Pushpa2020 hin 1080p.srt — उपशीर्षक". The .srt downloads automatically
 * together with the matching movie (DownloadWorker companion download).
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
 * v1.1.16 — the long-press popup for a collapsed folder row (search/home lists):
 * Download-all, the name of EVERY file inside, and the total size.
 */
@Composable
fun SamuhFolderMenu(
    folder: MediaGrouping.Entry.Folder<Video>,
    onDownloadAll: (List<Video>) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Folder, null) },
        title = {
            Text(folder.displayTitle, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column {
                Text(
                    t("samuh_files_count").replace("%1", folder.fileCount.toString()) +
                        "  •  " + t("samuh_total_size").replace("%1", Formatters.formatBytes(folder.totalSize)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
