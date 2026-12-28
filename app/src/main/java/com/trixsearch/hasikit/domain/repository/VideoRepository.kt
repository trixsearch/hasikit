package com.trixsearch.hasikit.domain.repository

import com.trixsearch.hasikit.data.local.entities.FavoriteEntity
import com.trixsearch.hasikit.data.local.entities.VideoEntity
import com.trixsearch.hasikit.data.local.entities.WatchHistoryEntity
import com.trixsearch.hasikit.data.local.entities.WatchLaterEntity
import com.trixsearch.hasikit.domain.model.DownloadTask
import com.trixsearch.hasikit.domain.model.Video
import com.trixsearch.hasikit.domain.model.WatchProgress
import kotlinx.coroutines.flow.Flow

interface VideoRepository {
    fun getAllVideos(): Flow<List<Video>>
    fun getDownloadedVideos(): Flow<List<Video>>
    suspend fun getVideoById(id: String): Video?
    suspend fun insertVideo(video: Video)
    // W5: batch feed indexing — upserts a page of feed items into videos + FTS
    suspend fun indexFeedVideos(videos: List<Video>)
    suspend fun updateVideo(video: Video)
    suspend fun deleteVideo(video: Video)

    // Stage 1 local search — instant results from Room before Telegram search completes
    fun searchVideos(query: String): Flow<List<Video>>
    // W5: FTS4-backed instant search (inverted index; microseconds even on 100k rows)
    fun searchVideosFts(query: String): Flow<List<Video>>
    // Search within downloaded videos only (Library Downloads tab)
    fun searchDownloadedVideos(query: String): Flow<List<Video>>

    // SQL-level sort variants for Library Downloads tab (Metrolist pattern)
    fun downloadedByNameAsc(): Flow<List<Video>>
    fun downloadedByDateDesc(): Flow<List<Video>>
    fun downloadedBySizeDesc(): Flow<List<Video>>
    fun downloadedByDurationDesc(): Flow<List<Video>>
    fun downloadedByChannel(): Flow<List<Video>>

    // Continue Watching — SQL JOIN with watch_progress, ordered by most recently watched
    fun getVideosWithProgress(): Flow<List<Video>>
    // P2: single JOIN query returning video+progress pairs (fixes the N+1 read pattern)
    fun getContinueWatching(limit: Int): Flow<List<Pair<Video, WatchProgress>>>

    // Storage stats — SQL aggregates, no full table scan in Kotlin
    suspend fun countDownloadedVideos(): Int
    suspend fun totalDownloadedSize(): Long

    // ── Watch Progress ────────────────────────────────────────────────────────
    suspend fun getWatchProgress(videoId: String): WatchProgress?
    suspend fun saveWatchProgress(progress: WatchProgress)
    fun getAllWatchProgress(): Flow<List<WatchProgress>>
    suspend fun deleteWatchProgress(videoId: String)

    // ── Downloads ─────────────────────────────────────────────────────────────
    fun getAllDownloads(): Flow<List<DownloadTask>>
    // One-shot list — used by startup reconciliation (W8)
    suspend fun getAllDownloadsOnce(): List<DownloadTask>
    fun getActiveDownloads(): Flow<List<DownloadTask>>
    suspend fun getDownload(videoId: String): DownloadTask?
    suspend fun saveDownload(download: DownloadTask)
    suspend fun deleteDownload(videoId: String)
    // Clear all downloaded files and DB entries — does NOT remove login session
    suspend fun clearAllStorage()
    // v1.1.9: the FULL local wipe behind "Force Telegram Reset" — clears EVERY
    // user-generated row (watch history, watch progress, favorites, watch-later,
    // video metadata, download rows) so a sign-out+sign-in starts truly clean
    // ("after force-deleting, app history and search history are still there").
    suspend fun wipeLocalUserData()

    // ── Local videos (v1.1.7, issue #15 pt.26) ────────────────────────────────
    // Imported device videos — reference URIs, VLC-style import (no copying)
    fun getLocalVideos(): Flow<List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>>
    suspend fun insertLocalVideos(videos: List<com.trixsearch.hasikit.data.local.entities.LocalVideoEntity>)
    suspend fun deleteLocalVideo(id: Long)
    suspend fun clearLocalVideos()
    /** v1.1.16: replace a broken local-video URI with a re-selected (fresh grant) one. */
    suspend fun updateLocalVideoUri(oldUri: String, newUri: String)

    // ── Favorites ─────────────────────────────────────────────────────────────
    // Returns full Video objects joined from videos table — no separate lookup needed
    fun getFavoriteVideos(): Flow<List<Video>>
    fun getAllFavorites(): Flow<List<FavoriteEntity>>
    suspend fun isFavorite(videoId: String): Boolean
    suspend fun addFavorite(favorite: FavoriteEntity)
    suspend fun removeFavorite(videoId: String)

    // ── Watch Later ───────────────────────────────────────────────────────────
    // Returns full Video objects joined from videos table
    fun getWatchLaterVideos(): Flow<List<Video>>
    fun getAllWatchLater(): Flow<List<WatchLaterEntity>>
    suspend fun isInWatchLater(videoId: String): Boolean
    suspend fun addToWatchLater(item: WatchLaterEntity)
    suspend fun removeFromWatchLater(videoId: String)

    // ── Watch History ─────────────────────────────────────────────────────────
    // Returns full Video objects joined from videos table — latest watch at top
    fun getHistoryVideos(): Flow<List<Video>>
    fun getAllWatchHistory(): Flow<List<WatchHistoryEntity>>
    suspend fun addToWatchHistory(item: WatchHistoryEntity)
    // v1.1.2: bump watchedAt on an existing history row (Library History ordering)
    suspend fun touchWatchHistory(videoId: String)
    suspend fun removeFromWatchHistory(videoId: String)
}
