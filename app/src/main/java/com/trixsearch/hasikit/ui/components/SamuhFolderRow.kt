package com.trixsearch.hasikit.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LocalMovies
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.ImdbPoster
import com.trixsearch.hasikit.util.MediaGrouping
import com.trixsearch.hasikit.util.t

/**
 * v1.1.16 — समूह folder row, upgraded: real poster art (IMDb poster from the
 * nearby info text when available, the member's Telegram thumbnail otherwise),
 * the file count, the TOTAL SIZE of everything inside, quality badges and the
 * folder KIND icon (movie / series / series group). Tapping opens the folder
 * SCREEN (over the search/home screen — back returns); long-press opens the
 * folder popup (Download all + file list + total size).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SamuhFolderRow(
    displayName: String,
    fileCount: Int,
    kind: MediaGrouping.FolderKind,
    totalSizeText: String? = null,
    badges: List<String> = emptyList(),
    imdbUrl: String? = null,
    thumbnailUrl: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .combinedClickable(
                onClick = { Haptics.tap(); onClick() },
                onLongClick = onLongClick?.let { cb -> { Haptics.tap(); cb() } }
            ),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FolderPoster(
                imdbUrl = imdbUrl,
                thumbnailUrl = thumbnailUrl,
                kind = kind,
                modifier = Modifier.size(width = 72.dp, height = 48.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.size(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            t("samuh_files_count").replace("%1", fileCount.toString()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (!totalSizeText.isNullOrBlank()) {
                        Text(
                            totalSizeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    badges.take(3).forEach { badge ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Poster art for a folder: IMDb poster (async-fetched from the info-text link)
 * → member Telegram thumbnail → kind-colored folder icon.
 */
@Composable
fun FolderPoster(
    imdbUrl: String?,
    thumbnailUrl: String?,
    kind: MediaGrouping.FolderKind,
    modifier: Modifier = Modifier
) {
    var imdbPoster by remember(imdbUrl) { mutableStateOf<String?>(null) }
    LaunchedEffect(imdbUrl) {
        if (imdbUrl != null) imdbPoster = ImdbPoster.fetchPoster(imdbUrl)
    }
    val model = imdbPoster ?: thumbnailUrl?.let { raw ->
        when {
            raw.startsWith("file://") || raw.startsWith("content://") || raw.startsWith("http") -> raw
            raw.startsWith("/") -> "file://$raw"
            else -> raw
        }
    }
    Box(
        modifier = modifier.clip(RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (model != null) {
            SubcomposeAsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val (icon, tint) = when (kind) {
                MediaGrouping.FolderKind.MOVIE ->
                    Icons.Default.LocalMovies to MaterialTheme.colorScheme.primary
                MediaGrouping.FolderKind.SERIES ->
                    Icons.Default.Tv to MaterialTheme.colorScheme.tertiary
                MediaGrouping.FolderKind.FRANCHISE ->
                    Icons.Default.Folder to MaterialTheme.colorScheme.secondary
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxSize()
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp))
                }
            }
        }
    }
}
