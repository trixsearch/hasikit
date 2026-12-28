package com.trixsearch.hasikit.auto

import android.content.Intent
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.ui.screens.settings.AndroidAutoStore
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * v1.1.18 — Android Auto (request: "copy Android Auto and Chromecast features
 * from Metrolist/VLC; both default DISABLED").
 *
 * A media3 MediaLibraryService exposing the DOWNLOADED videos as a browse tree
 * ("Hasikit Downloads" → one item per file) so Android Auto head units can
 * browse and play them while driving (video plays as audio — that is what Auto
 * allows). The in-app HasikitPlayer session is untouched: the service builds
 * its OWN player, used only while the car UI is connected.
 *
 * The toggle (Settings → Player → Android Auto, DEFAULT OFF) gates onGetSession:
 * disabled → null session, Auto sees nothing.
 */
@AndroidEntryPoint
class AndroidAutoService : MediaLibraryService() {

    @Inject lateinit var repository: VideoRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var player: ExoPlayer? = null

    companion object {
        private const val TAG = "AndroidAutoService"
        private const val ROOT_ID = "downloads_root"
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        // The DEFAULT-OFF gate — Auto can only connect when the user opted in.
        val enabled = AndroidAutoStore.blockingEnabled(this)
        if (!enabled) {
            Log.d(TAG, "Android Auto disabled — no session")
            return null
        }
        return MediaLibrarySession.Builder(this, ensurePlayer(), AutoLibraryCallback())
            .setSessionActivity(
                android.app.PendingIntent.getActivity(
                    this, 0,
                    packageManager.getLaunchIntentForPackage(packageName),
                    android.app.PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
    }

    private fun ensurePlayer(): ExoPlayer =
        player ?: ExoPlayer.Builder(this).build().also {
            player = it
            it.addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Log.w(TAG, "Auto playback error: ${error.errorCodeName}")
                }
            })
        }

    private inner class AutoLibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            LibraryResult.ofItem(
                MediaItem.Builder()
                    .setMediaId(ROOT_ID)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Hasikit Downloads")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            .build()
                    )
                    .build(),
                params
            )
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            serviceScope.future {
                val videos = runCatching {
                    repository.getDownloadedVideos().first().filter { !it.localPath.isNullOrBlank() }
                }.getOrDefault(emptyList())
                val items = videos.map { v ->
                    MediaItem.Builder()
                        .setMediaId(v.id)
                        .setUri(android.net.Uri.parse(v.localPath ?: ""))
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(v.title.ifBlank { v.fileName })
                                .setArtist(v.sourceLabel)
                                .setIsBrowsable(false)
                                .setIsPlayable(true)
                                .build()
                        )
                        .build()
                }
                LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
            }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> =
            serviceScope.future {
                // Resolve fresh playback URIs from Room (the browse items may be
                // stale; the DB holds the real file path).
                mediaItems.map { item ->
                    val video = runCatching { repository.getVideoById(item.mediaId) }.getOrNull()
                    val uri = video?.localPath?.takeIf { it.isNotBlank() }
                        ?: item.localConfiguration?.uri?.toString()
                        ?: return@future emptyList<MediaItem>()
                    item.buildUpon()
                        .setUri(android.net.Uri.parse(uri))
                        .build()
                }
            }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        player?.let { if (!it.playWhenReady || it.mediaItemCount == 0) stopSelf() }
    }

    override fun onDestroy() {
        player?.release()
        player = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
