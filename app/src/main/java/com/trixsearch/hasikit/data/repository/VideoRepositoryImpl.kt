package com.trixsearch.hasikit.data.repository

import com.trixsearch.hasikit.data.local.dao.VideoDao
import com.trixsearch.hasikit.data.local.entities.FavoriteEntity
import com.trixsearch.hasikit.data.local.entities.VideoEntity
import com.trixsearch.hasikit.data.local.entities.WatchHistoryEntity
import com.trixsearch.hasikit.data.local.entities.WatchLaterEntity
import com.trixsearch.hasikit.data.local.entities.toDomain
import com.trixsearch.hasikit.data.local.entities.toEntity
import com.trixsearch.hasikit.domain.model.DownloadTask
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.domain.model.WatchProgress
import com.trixsearch.hasikit.domain.repository.VideoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class VideoRepositoryImpl @Inject constructor(
    private val videoDao: VideoDao
) : VideoRepository {

    override fun getAllVideos(): Flow<List<Video>> =
        videoDao.getAllVideos().map { it.map { e -> e.toDomain() } }

    override fun getDownloadedVideos(): Flow<List<Video>> =
        videoDao.getDownloadedVideos().map { it.map { e -> e.toDomain() } }

    override suspend fun getVideoById(id: String): Video? =
        videoDao.getVideoById(id)?.toDomain()

    // Merge-preserve upsert: a REPLACE that would wipe DB-only facts (download state,
    // indexed fileName/caption/uploadDate) keeps them instead — prevents feed refreshes
    // and favorites from destroying indexed/downloaded metadata.
    override suspend fun insertVideo(video: Video) {
        val existing = videoDao.getVideoById(video.id)
        videoDao.insertVideo(mergeWithExisting(video.toEntity(), existing))
    }

    // W5: batch feed indexing — upserts a page of feed items into videos (the FTS
    // table follows via Room's sync triggers). Runs off the UI thread.
    override suspend fun indexFeedVideos(videos: List<Video>) {
        if (videos.isEmpty()) return
        val merged = videos.map { v ->
            mergeWithExisting(v.toEntity(), videoDao.getVideoById(v.id))
        }
        videoDao.insertVideos(merged)
    }

    private fun mergeWithExisting(newRow: VideoEntity, existing: VideoEntity?): VideoEntity {
        if (existing == null) return newRow
        return newRow.copy(
            localPath = newRow.localPath ?: existing.localPath,
            isDownloaded = newRow.isDownloaded || existing.isDownloaded,
            downloadProgress = maxOf(newRow.downloadProgress, existing.downloadProgress),
            fileName = if (newRow.fileName.isBlank()) existing.fileName else newRow.fileName,
            caption = if (newRow.caption.isBlank()) existing.caption else newRow.caption,
            uploadDate = if (newRow.uploadDate != 0) newRow.uploadDate else existing.uploadDate,
            thumbnail = newRow.thumbnail ?: existing.thumbnail,
            videoUrl = if (newRow.videoUrl.isNotBlank()) newRow.videoUrl else existing.videoUrl,
            // v1.1.15: never wipe DB-only facts on re-index —
            //  - duration: a probed real duration (documents index as 0) survives;
            //  - infoText/infoUrl: the name-gated channel info survives a page that
            //    no longer carries it (info only rides the feed once);
            //  - sourceLabel: an incoming RESOLVED chat title wins over the stored
            //    placeholder, and a blank incoming value keeps the stored one.
            duration = if (newRow.duration > 0) newRow.duration else existing.duration,
            infoText = newRow.infoText ?: existing.infoText,
            infoUrl = newRow.infoUrl ?: existing.infoUrl,
            sourceLabel = if (newRow.sourceLabel.isNotBlank()) newRow.sourceLabel else existing.sourceLabel,
            // v1.1.17 SRT: companion subtitle facts are DB-precious — the channel
            // feed may stop carrying the .srt document on a later page, and the
            // downloaded subtitlePath only ever exists here. Never wipe them.
            subtitleFileId = if (newRow.subtitleFileId.isNotBlank()) newRow.subtitleFileId else existing.subtitleFileId,
            subtitleFileName = if (newRow.subtitleFileName.isNotBlank()) newRow.subtitleFileName else existing.subtitleFileName,
            subtitlePath = newRow.subtitlePath ?: existing.subtitlePath
        )
    }

    override suspend fun updateVideo(video: Video) =
        videoDao.updateVideo(video.toEntity())

    override suspend fun deleteVideo(video: Video) =
        videoDao.deleteVideo(video.toEntity())

    // Stage 1 local search — SQL LIKE on title and sourceLabel (FTS fallback)
    override fun searchVideos(query: String): Flow<List<Video>> =
        videoDao.searchVideos(query).map { it.map { e -> e.toDomain() } }

    // W5: FTS4-backed Stage-1 search. Raw user text is sanitized to alphanumeric
    // prefix tokens (`pushpa 1080p` → `pushpa* 1080p*`) so MATCH is both typo-safe
    // (no FTS query syntax errors) and prefix-matching like users expect.
    override fun searchVideosFts(rawQuery: String): Flow<List<Video>> {
        val matchQuery = buildFtsMatchQuery(rawQuery)
        if (matchQuery.isBlank()) return flowOf(emptyList())
        return videoDao.searchVideosFts(matchQuery).map { it.map { e -> e.toDomain() } }
    }

    private fun buildFtsMatchQuery(rawQuery: String): String =
        rawQuery.split(Regex("[^a-zA-Z0-9]+"))
            .filter { it.isNotBlank() && it.length > 1 }
            .map { "$it*" }
            .take(8)
            .joinToString(" ")

    // Search within downloaded videos only (Library Downloads tab)
    override fun searchDownloadedVideos(query: String): Flow<List<Video>> =
        videoDao.searchDownloadedVideos(query).map { it.map { e -> e.toDomain() } }

    // SQL-level sort variants for Library Downloads tab (Metrolist pattern)
    override fun downloadedByNameAsc(): Flow<List<Video>> =
        videoDao.downloadedByNameAsc().map { it.map { e -> e.toDomain() } }

    override fun downloadedByDateDesc(): Flow<List<Video>> =
        videoDao.downloadedByDateDesc().map { it.map { e -> e.toDomain() } }

    override fun downloadedBySizeDesc(): Flow<List<Video>> =
        videoDao.downloadedBySizeDesc().map { it.map { e -> e.toDomain() } }

    override fun downloadedByDurationDesc(): Flow<List<Video>> =
        videoDao.downloadedByDurationDesc().map { it.map { e -> e.toDomain() } }

    override fun downloadedByChannel(): Flow<List<Video>> =
        videoDao.downloadedByChannel().map { it.map { e -> e.toDomain() } }

    // Continue Watching — SQL JOIN with watch_progress, ordered by most recently watched
    override fun getVideosWithProgress(): Flow<List<Video>> =
        videoDao.getVideosWithProgress().map { it.map { e -> e.toDomain() } }

    // P2: single JOIN — video + progress pairs, capped in SQL
    override fun getContinueWatching(limit: Int): Flow<List<Pair<Video, WatchProgress>>> =
        videoDao.getContinueWatching(limit).map { rows ->
            rows.map { row -> row.video.toDomain() to row.progress.toDomain() }
        }

    // Storage stats — SQL aggregates
    override suspend fun countDownloadedVideos(): Int =
        videoDao.countDownloadedVideos()

    override suspend fun totalDownloadedSize(): Long =
        videoDao.totalDownloadedSize()

    // ── Watch Progress ────────────────────────────────────────────────────────

    override suspend fun getWatchProgress(videoId: String): WatchProgress? =
        videoDao.getWatchProgress(videoId)?.toDomain()

    override suspend fun saveWatchProgress(progress: WatchProgress) =
        videoDao.saveWatchProgress(progress.toEntity())

    override fun getAllWatchProgress(): Flow<List<WatchProgress>> =
        videoDao.getAllWatchProgress().map { it.map { e -> e.toDomain() } }

    // Delete watch progress for a specific video — used to clean up invalid Continue Watching entries
    override suspend fun deleteWatchProgress(videoId: String) =
        videoDao.deleteWatchProgress(videoId)

    // ── Downloads ─────────────────────────────────────────────────────────────

    override fun getAllDownloads(): Flow<List<DownloadTask>> =
        videoDao.getAllDownloads().map { it.map { e -> e.toDomain() } }

    // One-shot snapshot for startup reconciliation (W8)
    override suspend fun getAllDownloadsOnce(): List<DownloadTask> =
        videoDao.getAllDownloads().first().map { it.toDomain() }

    // Active downloads only (DOWNLOADING, QUEUED, PAUSED) — SQL filter, not Kotlin filter
    override fun getActiveDownloads(): Flow<List<DownloadTask>> =
        videoDao.getActiveDownloads().map { it.map { e -> e.toDomain() } }

    override suspend fun getDownload(videoId: String): DownloadTask? =
        videoDao.getDownload(videoId)?.toDomain()

    override suspend fun saveDownload(download: DownloadTask) {
        // v1.1.7 (issue #15 pt.2): merge-preserve queuedAt — the worker REWRITES the
        // task row on every progress tick with a fresh DownloadTask(queuedAt=0); if
        // that REPLACE wiped queuedAt the queue would lose its selection order. The
        // first write stamps "now" only when the row is genuinely new.
        val existing = videoDao.getDownload(download.videoId)
        val row = if (existing != null && download.queuedAt == 0L) {
            download.copy(queuedAt = existing.queuedAt)
        } else if (download.queuedAt == 0L) {
            download.copy(queuedAt = System.currentTimeMillis())
        } else {
            download
        }
        videoDao.saveDownload(row.toEntity())
    }

    override suspend fun deleteDownload(videoId: String) =
        videoDao.deleteDownload(videoId)

    override suspend fun clearAllStorage() {
        videoDao.deleteAllDownloads()
        videoDao.deleteAllVideos()
        videoDao.deleteAllWatchProgress()
    }

    /**
     * v1.1.9: the FULL local wipe behind "Force Telegram Reset" — every user-generated
     * table is emptied so sign-out + sign-in starts truly clean (the old reset only
     * killed the TDLib dir: the app's watch history, search history and saved lists
     * survived it, which is exactly the reported "history is still there" bug).
     */
    override suspend fun wipeLocalUserData() {
        videoDao.deleteAllDownloads()
        videoDao.deleteAllVideos()
        videoDao.deleteAllWatchProgress()
        videoDao.deleteAllFavorites()
        videoDao.deleteAllWatchLater()
        videoDao.deleteAllWatchHistory()
    }

    // ── Local videos (v1.1.7, issue #15 pt.26) ────────────────────────────────

    override fun getLocalVideos(): Flow<List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>> =
        videoDao.getLocalVideos()

    override suspend fun insertLocalVideos(videos: List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>) {
        if (videos.isEmpty()) return
        videoDao.insertLocalVideos(videos)
    }

    override suspend fun deleteLocalVideo(id: Long) = videoDao.deleteLocalVideo(id)

    override suspend fun clearLocalVideos() = videoDao.clearLocalVideos()

    override suspend fun updateLocalVideoUri(oldUri: String, newUri: String) =
        videoDao.updateLocalVideoUri(oldUri, newUri)

    // ── Favorites ─────────────────────────────────────────────────────────────

    // SQL JOIN returns full Video objects — no separate getVideoById lookup per item
    override fun getFavoriteVideos(): Flow<List<Video>> =
        videoDao.getFavoriteVideos().map { it.map { e -> e.toDomain() } }

    override fun getAllFavorites(): Flow<List<FavoriteEntity>> =
        videoDao.getAllFavorites()

    override suspend fun isFavorite(videoId: String): Boolean =
        videoDao.isFavorite(videoId) > 0

    override suspend fun addFavorite(favorite: FavoriteEntity) =
        videoDao.addFavorite(favorite)

    override suspend fun removeFavorite(videoId: String) =
        videoDao.removeFavorite(videoId)

    // ── Watch Later ───────────────────────────────────────────────────────────

    // SQL JOIN returns full Video objects
    override fun getWatchLaterVideos(): Flow<List<Video>> =
        videoDao.getWatchLaterVideos().map { it.map { e -> e.toDomain() } }

    override fun getAllWatchLater(): Flow<List<WatchLaterEntity>> =
        videoDao.getAllWatchLater()

    override suspend fun isInWatchLater(videoId: String): Boolean =
        videoDao.isInWatchLater(videoId) > 0

    override suspend fun addToWatchLater(item: WatchLaterEntity) =
        videoDao.addToWatchLater(item)

    override suspend fun removeFromWatchLater(videoId: String) =
        videoDao.removeFromWatchLater(videoId)

    // ── Watch History ─────────────────────────────────────────────────────────

    // SQL JOIN returns full Video objects — latest watch at top
    override fun getHistoryVideos(): Flow<List<Video>> =
        videoDao.getHistoryVideos().map { it.map { e -> e.toDomain() } }

    override fun getAllWatchHistory(): Flow<List<WatchHistoryEntity>> =
        videoDao.getAllWatchHistory()

    override suspend fun addToWatchHistory(item: WatchHistoryEntity) =
        videoDao.addToWatchHistory(item)

    override suspend fun touchWatchHistory(videoId: String) =
        videoDao.touchWatchHistory(videoId, System.currentTimeMillis())

    override suspend fun removeFromWatchHistory(videoId: String) =
        videoDao.removeFromWatchHistory(videoId)
}
