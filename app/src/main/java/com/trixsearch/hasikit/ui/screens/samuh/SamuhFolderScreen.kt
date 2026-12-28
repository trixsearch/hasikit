package com.trixsearch.hasikit.ui.screens.samuh

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.ui.components.FastScrollerBox
import com.trixsearch.hasikit.ui.navigation.Screen
import com.trixsearch.hasikit.util.Formatters
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.MediaGrouping
import com.trixsearch.hasikit.util.Samuh
import com.trixsearch.hasikit.util.SubtitleMatcher
import com.trixsearch.hasikit.util.t

/**
 * v1.1.16 — the ONE shared MediaGrouping input set for [Video] items.
 * Home, Search and the folder screen all group through this, so the same file
 * lands in the SAME folder everywhere (DRY — one field mapping, no drift).
 */
val videoInputs = object : MediaGrouping.Inputs<Video> {
    override fun nameOf(item: Video): String = item.fileName.ifBlank { item.title }
    override fun captionOf(item: Video): String? = item.caption.takeIf { it.isNotBlank() }
    override fun infoTextOf(item: Video): String? = item.infoText
    override fun infoUrlOf(item: Video): String? = item.infoUrl
    override fun uploadDateOf(item: Video): Int = item.uploadDate
    override fun sizeOf(item: Video): Long = item.size
    override fun hasThumbnail(item: Video): Boolean = !item.thumbnail.isNullOrBlank()
}

/** Group videos through the shared inputs (the single grouping call used app-wide). */
fun groupVideos(items: List<Video>): List<MediaGrouping.Entry<Video>> =
    Samuh.group(items, videoInputs)

/**
 * v1.1.16 — the समूह folder SCREEN, opened OVER the search/home screen
 * (user spec: "clicking in samuh will open it as a folder which is opening it
 * in a screen over the search screen, after clicking back will take us back").
 *
 * Shows the folder's full hierarchy:
 *  - Movie folders → every quality/version variant
 *  - Series folders → seasons (S1, S2, …, Special Season, plain Episodes)
 *    → episodes → quality variants
 *  - Franchise folders (Dragon Ball ⊃ Z / Super) → sub-series → seasons → …
 *
 * The folder is RE-DERIVED deterministically from the same list the caller
 * grouped (feed or search results), so the route only carries [source] + [key]
 * and survives process death.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val searchResults by searchViewModel.results.collectAsState()
    // The list this folder was opened from — same input, same deterministic key.
    val originList = remember(feed, searchResults, source) {
        if (source == "search") searchResults else feed
    }
    val entries = remember(originList) { groupVideos(originList) }
    val folder = entries.firstOrNull { it is MediaGrouping.Entry.Folder && it.key == folderKey }
        as? MediaGrouping.Entry.Folder<Video>

    val notStreamableHint = t("search_not_streamable")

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

        fun play(video: Video) {
            Haptics.tap()
            if (video.isStreamable || video.isDownloaded) {
                navController.navigate(Screen.Player.createRoute(video.id))
            } else {
                android.widget.Toast.makeText(context, notStreamableHint, android.widget.Toast.LENGTH_SHORT).show()
            }
        }

        val listState = rememberLazyListState()
        FastScrollerBox(listState = listState) {
            LazyColumn(
                state = listState,
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                when (folder.kind) {
                    MediaGrouping.FolderKind.MOVIE -> {
                        item(key = "mv_header") { SectionLabel(t("samuh_versions"), folder.fileCount) }
                        folder.items.forEach { video ->
                            item(key = "mv_${video.id}") {
                                VariantRow(
                                    video = video,
                                    label = null,
                                    onPlay = { play(video) },
                                    onDownload = { homeViewModel.startDownload(video) }
                                )
                            }
                        }
                        // v1.1.17 SRT (request: "it also shows the .srt as a subtitle
                        // file — an odd row"): the folder's companion .srt documents
                        // render as distinct subtitle rows below the movie variants.
                        val folderSubtitles = folder.items
                            .mapNotNull { v ->
                                v.subtitleFileName.takeIf { it.isNotBlank() }?.let { name ->
                                    SubtitleMatcher.baseName(name) to name
                                }
                            }
                            .distinctBy { it.first }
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
                                SeasonsBlock(series = series) { video -> play(video) }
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
                                    SeasonsBlock(series = series) { video -> play(video) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Season sections of one series: "Season 1 / Special Season / Episodes" → episodes → variants. */
@Composable
private fun SeasonsBlock(series: MediaGrouping.SeriesInfo<Video>, onPlay: (Video) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        series.seasons.forEach { season ->
            val label = when (season.season) {
                null -> t("samuh_episodes_label")
                0 -> t("samuh_special_season")
                else -> t("samuh_season_label").replace("%1", season.season.toString())
            }
            SectionLabel(label, season.episodeCount)
            season.episodes.forEach { episode ->
                EpisodeBlock(episode, onPlay)
            }
        }
    }
}

/** One episode (with its quality variants) inside a season. */
@Composable
private fun EpisodeBlock(
    episode: MediaGrouping.EpisodeGroup<Video>,
    onPlay: (Video) -> Unit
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
                onDownload = { }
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

/** One file row inside a folder: name, variant label, size, play + download actions. */
@Composable
private fun VariantRow(
    video: Video,
    label: String?,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPlay() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                video.fileName.ifBlank { video.title },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                // v1.1.17 SRT: the subtitle hint may be long — let the meta row wrap
                // instead of pushing the play/download buttons off-screen.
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
