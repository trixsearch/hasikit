package com.trixsearch.hasikit.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.trixsearch.hasikit.ui.components.CurvyLoader
import com.trixsearch.hasikit.ui.theme.AccentTint
import com.trixsearch.hasikit.ui.theme.AccentPalette
import com.trixsearch.hasikit.BuildConfig
import com.trixsearch.hasikit.domain.repository.VideoRepository
import com.trixsearch.hasikit.download.HasikitDownloadManager
import com.trixsearch.hasikit.themeDataStore
import com.trixsearch.hasikit.ui.components.WavySlider
import com.trixsearch.hasikit.util.HapticLevel
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.ui.theme.AppTheme
import com.trixsearch.hasikit.ui.theme.ThemeStyle
import com.trixsearch.hasikit.ACCENT_KEY
import com.trixsearch.hasikit.THEME_KEY
import com.trixsearch.hasikit.THEME_STYLE_KEY
import com.trixsearch.hasikit.telegram.config.TelegramSource
import com.trixsearch.hasikit.telegram.config.TelegramSourceConfig
import com.trixsearch.hasikit.telegram.domain.model.TelegramUser
import com.trixsearch.hasikit.telegram.domain.repository.TelegramAuthRepository
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.util.t
import com.trixsearch.hasikit.ui.navigation.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.TdApi
import javax.inject.Inject
import kotlin.coroutines.resume

private const val TAG = "SettingsScreen"
// FIX #14 — Exposed as internal so PlayerScreen can read the same DataStore instance without creating a duplicate
internal val Context.settingsDataStore by preferencesDataStore(name = "hasikit_settings")
private val KEY_WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
private val KEY_AUTO_PLAY = booleanPreferencesKey("auto_play")
private val KEY_STREAMING_QUALITY = stringPreferencesKey("streaming_quality")
private val KEY_GALLERY_VISIBLE = booleanPreferencesKey("gallery_visible")
private val KEY_DOWNLOAD_PATH = stringPreferencesKey("download_path")
// Added resume playback after phone calls setting
private val KEY_RESUME_AFTER_CALL = booleanPreferencesKey("resume_after_call")
// Added pause on headphone removal setting
private val KEY_PAUSE_ON_HEADPHONE_REMOVAL = booleanPreferencesKey("pause_on_headphone_removal")
// Added background audio (continue when screen locked) setting
private val KEY_BACKGROUND_AUDIO = booleanPreferencesKey("background_audio")
// Added custom aspect ratios stored as comma-separated W:H strings
private val KEY_CUSTOM_ASPECT_RATIOS = stringPreferencesKey("custom_aspect_ratios")
// Autoplay next video after completion — true = auto play next, false = repeat same
private val KEY_AUTOPLAY_NEXT = booleanPreferencesKey("autoplay_next_video")
// Delete files when deleted in app — true = delete immediately, false = move to trash
private val KEY_DELETE_FILES_ON_DELETE = booleanPreferencesKey("delete_files_on_delete")

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: VideoRepository,
    // FIX #7/#9 — Inject download manager to access custom download path during storage clear
    private val downloadManager: HasikitDownloadManager,
    private val telegramAuthRepository: TelegramAuthRepository,
    private val telegramSourceConfig: TelegramSourceConfig,
    // Injected for fetching user's joined Telegram chats
    private val telegramClientService: TelegramClientService
) : ViewModel() {

    // Theme — stored in the same DataStore as MainActivity reads
    val appTheme: StateFlow<AppTheme> = context.themeDataStore.data
        .map { prefs -> runCatching { AppTheme.valueOf(prefs[THEME_KEY] ?: AppTheme.DARK.name) }.getOrDefault(AppTheme.DARK) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppTheme.DARK)

    fun setTheme(theme: AppTheme) {
        viewModelScope.launch {
            context.themeDataStore.edit { it[THEME_KEY] = theme.name }
            Log.d(TAG, "theme=$theme")
        }
    }

    // v1.1.3: accent tint — Settings → Appearance → Accent Color (MovieDex
    // setAccentColor pattern). MainActivity reads the same key and rebuilds the
    // whole Material color scheme from the selected tint.
    val accentTint: StateFlow<AccentTint> = context.themeDataStore.data
        .map { prefs -> AccentTint.fromKey(prefs[ACCENT_KEY]) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AccentTint.PURPLE)

    fun setAccentTint(tint: AccentTint) {
        viewModelScope.launch {
            context.themeDataStore.edit { it[ACCENT_KEY] = tint.key }
            Log.d(TAG, "accent=$tint")
        }
    }

    // v1.1.4: theme style — EXPRESSIVE (M3 spec default) or GLASS (v1.1.3 look)
    val themeStyle: StateFlow<ThemeStyle> = context.themeDataStore.data
        .map { prefs -> ThemeStyle.fromKey(prefs[THEME_STYLE_KEY]) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeStyle.EXPRESSIVE)

    fun setThemeStyle(style: ThemeStyle) {
        viewModelScope.launch {
            context.themeDataStore.edit { it[THEME_STYLE_KEY] = style.key }
            Log.d(TAG, "themeStyle=$style")
        }
    }

    // Settings
    val wifiOnly: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_WIFI_ONLY] ?: false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val autoPlay: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_AUTO_PLAY] ?: true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val streamingQuality: StateFlow<String> = context.settingsDataStore.data
        .map { it[KEY_STREAMING_QUALITY] ?: "Auto" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "Auto")

    fun setWifiOnly(v: Boolean) = viewModelScope.launch { context.settingsDataStore.edit { it[KEY_WIFI_ONLY] = v } }
    fun setAutoPlay(v: Boolean) = viewModelScope.launch { context.settingsDataStore.edit { it[KEY_AUTO_PLAY] = v } }
    fun setStreamingQuality(v: String) = viewModelScope.launch { context.settingsDataStore.edit { it[KEY_STREAMING_QUALITY] = v } }

    // Added resume after call preference
    val resumeAfterCall: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_RESUME_AFTER_CALL] ?: true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    // Added pause on headphone removal preference
    val pauseOnHeadphoneRemoval: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_PAUSE_ON_HEADPHONE_REMOVAL] ?: true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    // Added background audio (continue when screen locked) preference
    val backgroundAudio: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_BACKGROUND_AUDIO] ?: true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    // Added custom aspect ratios stored as comma-separated W:H strings
    val customAspectRatios: StateFlow<List<String>> = context.settingsDataStore.data
        .map { prefs ->
            val raw = prefs[KEY_CUSTOM_ASPECT_RATIOS] ?: ""
            if (raw.isBlank()) emptyList() else raw.split(",").filter { it.isNotBlank() }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setResumeAfterCall(v: Boolean) = viewModelScope.launch { context.settingsDataStore.edit { it[KEY_RESUME_AFTER_CALL] = v } }
    fun setPauseOnHeadphoneRemoval(v: Boolean) = viewModelScope.launch { context.settingsDataStore.edit { it[KEY_PAUSE_ON_HEADPHONE_REMOVAL] = v } }
    fun setBackgroundAudio(v: Boolean) = viewModelScope.launch { context.settingsDataStore.edit { it[KEY_BACKGROUND_AUDIO] = v } }

    // Autoplay next video preference — default true (auto play next after completion)
    val autoplayNext: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_AUTOPLAY_NEXT] ?: true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    fun setAutoplayNext(v: Boolean) = viewModelScope.launch { context.settingsDataStore.edit { it[KEY_AUTOPLAY_NEXT] = v } }

    // Delete files when deleted in app — default ON (immediate delete)
    val deleteFilesOnDelete: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_DELETE_FILES_ON_DELETE] ?: true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    fun setDeleteFilesOnDelete(v: Boolean) = viewModelScope.launch { context.settingsDataStore.edit { it[KEY_DELETE_FILES_ON_DELETE] = v } }

    fun addCustomAspectRatio(ratio: String) {
        viewModelScope.launch {
            val current = customAspectRatios.value.toMutableList()
            if (!current.contains(ratio.trim())) {
                current.add(ratio.trim())
                context.settingsDataStore.edit { it[KEY_CUSTOM_ASPECT_RATIOS] = current.joinToString(",") }
            }
        }
    }

    fun removeCustomAspectRatio(ratio: String) {
        viewModelScope.launch {
            val updated = customAspectRatios.value.filter { it != ratio }
            context.settingsDataStore.edit { it[KEY_CUSTOM_ASPECT_RATIOS] = updated.joinToString(",") }
        }
    }

    val galleryVisible: StateFlow<Boolean> = context.settingsDataStore.data
        .map { it[KEY_GALLERY_VISIBLE] ?: false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val downloadPath: StateFlow<String> = context.settingsDataStore.data
        .map { it[KEY_DOWNLOAD_PATH] ?: "" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    init {
        // Sync persisted download path to download manager on startup
        viewModelScope.launch {
            downloadPath.collect { path ->
                if (path.isNotBlank()) downloadManager.customDownloadPath.value = path
            }
        }
        // FIX: Sync galleryVisible to download manager so copyToMoviesDir uses correct storage logic
        viewModelScope.launch {
            galleryVisible.collect { visible ->
                downloadManager.galleryVisible.value = visible
                Log.d(TAG, "galleryVisible synced to downloadManager: $visible")
            }
        }
        // Sync deleteFilesOnDelete preference to download manager on startup
        viewModelScope.launch {
            deleteFilesOnDelete.collect { v ->
                downloadManager.deleteFilesOnDelete.value = v
            }
        }
    }

    fun setGalleryVisible(v: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[KEY_GALLERY_VISIBLE] = v }
            if (v) scanDownloadedFilesIntoGallery()
        }
    }

    fun setDownloadPath(uri: String) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[KEY_DOWNLOAD_PATH] = uri }
            downloadManager.customDownloadPath.value = uri
        }
    }

    // FIX: scanDownloadedFilesIntoGallery — scan both default Movies dir and custom SAF folder
    private fun scanDownloadedFilesIntoGallery() {
        viewModelScope.launch(Dispatchers.IO) {
            val paths = mutableListOf<String>()
            // Scan default app Movies dir
            context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.let { dir ->
                dir.listFiles()?.filter { it.isFile }?.forEach { paths.add(it.absolutePath) }
            }
            // Also scan custom download folder if set (SAF path → resolve to real path if possible)
            val customUriStr = downloadManager.customDownloadPath.value
            if (customUriStr.isNotBlank()) {
                try {
                    val uri = android.net.Uri.parse(customUriStr)
                    val docDir = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)
                    docDir?.listFiles()?.filter { it.isFile }?.forEach { doc ->
                        // DocumentFile URI — pass as content URI string for MediaScanner
                        doc.uri.path?.let { paths.add(it) }
                    }
                    Log.d(TAG, "scanDownloadedFilesIntoGallery — custom folder scanned uri=$customUriStr")
                } catch (e: Exception) {
                    Log.w(TAG, "scanDownloadedFilesIntoGallery — custom folder scan failed", e)
                }
            }
            if (paths.isEmpty()) {
                Log.d(TAG, "scanDownloadedFilesIntoGallery — no files to scan")
                return@launch
            }
            Log.d(TAG, "scanDownloadedFilesIntoGallery — scanning ${paths.size} files")
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { path, uri ->
                Log.d(TAG, "MediaScanner scanned: $path uri=$uri")
            }
        }
    }

    // Storage stats
    private val _cacheSize = MutableStateFlow(0L)
    val cacheSize: StateFlow<Long> = _cacheSize

    private val _storageUsed = MutableStateFlow(0L)
    val storageUsed: StateFlow<Long> = _storageUsed

    private val _downloadCount = MutableStateFlow(0)
    val downloadCount: StateFlow<Int> = _downloadCount

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            _cacheSize.value = calcCacheSize()
            _storageUsed.value = calcDownloadStorage()
            _downloadCount.value = countDownloadedFiles()
        }
    }

    // Bug fix #4: Clear thumbnail cache and signal HomeViewModel to reload thumbnails
    fun clearThumbnailCache() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val coilDir = java.io.File(context.cacheDir, "image_cache")
                if (coilDir.exists()) coilDir.deleteRecursively()
                context.externalCacheDir?.let { ext ->
                    java.io.File(ext, "image_cache").takeIf { it.exists() }?.deleteRecursively()
                }
                Log.d(TAG, "FIX #7 — Thumbnail cache cleared")
                // Bug fix #4: increment version so HomeViewModel observes and re-fetches thumbnails
                downloadManager.thumbnailCacheVersion.value++
                Log.d(TAG, "[THUMBNAIL] thumbnailCacheVersion incremented to ${downloadManager.thumbnailCacheVersion.value}")
                refreshStorageStats()
            } catch (e: Exception) {
                Log.e(TAG, "FIX #7 — Failed to clear thumbnail cache", e)
            }
        }
    }

    // P2 W13 fix: "Clear Player Cache" used to delete cacheDir/exoplayer — a directory
    // this app never writes (no CacheDataSource/SimpleCache anywhere), i.e. a no-op
    // dressed as a feature. The real player cache is TDLib's downloaded-files cache
    // (filesDir/tdlib/files): streaming partials and completed-but-uncopied files.
    // Now the setting deletes that, which is what the label promises. Completed
    // downloads are NOT touched (they live in the user's download folder).
    fun clearPlayerCache() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val exoDir = java.io.File(context.cacheDir, "exoplayer")
                if (exoDir.exists()) exoDir.deleteRecursively()
                val exoDirAlt = java.io.File(context.cacheDir, "media3")
                if (exoDirAlt.exists()) exoDirAlt.deleteRecursively()

                // TDLib streaming cache — the actual bytes "cached by the player"
                val tdlibFiles = java.io.File(context.filesDir, "tdlib/files")
                if (tdlibFiles.exists()) {
                    var deleted = 0
                    tdlibFiles.listFiles()?.forEach { f -> if (f.delete()) deleted++ }
                    Log.d(TAG, "clearPlayerCache — removed $deleted TDLib cache files from ${tdlibFiles.absolutePath}")
                }
                Log.d(TAG, "FIX #7 — Player cache cleared")
                // v1.1.7 (issue #15 pt.11): physical files were deleted — heal the DB
                // immediately so a re-download works instead of "already downloaded".
                downloadManager.reconcileNow()
                refreshStorageStats()
            } catch (e: Exception) {
                Log.e(TAG, "FIX #7 — Failed to clear player cache", e)
            }
        }
    }

    // FIX: clearCache — physically delete every cache location and verify with before/after size logs
    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val sizeBefore = calcCacheSize()
                Log.d(TAG, "clearCache — before size=${sizeBefore} bytes")

                var deletedFiles = 0
                var deletedBytes = 0L

                // Helper: delete a directory recursively and count deleted files/bytes
                fun deleteDir(dir: java.io.File?) {
                    if (dir == null || !dir.exists()) return
                    dir.walkTopDown().filter { it.isFile }.forEach { f ->
                        deletedBytes += f.length()
                        if (f.delete()) deletedFiles++
                        else Log.w(TAG, "clearCache — could not delete ${f.absolutePath}")
                    }
                    dir.deleteRecursively()
                }

                // 1. Coil thumbnail/image cache
                deleteDir(java.io.File(context.cacheDir, "image_cache"))
                deleteDir(java.io.File(context.cacheDir, "coil_image_cache"))
                context.externalCacheDir?.let {
                    deleteDir(java.io.File(it, "image_cache"))
                    deleteDir(java.io.File(it, "coil_image_cache"))
                }
                Log.d(TAG, "clearCache — Coil cache deleted")

                // 2. ExoPlayer / Media3 buffer cache
                deleteDir(java.io.File(context.cacheDir, "exoplayer"))
                deleteDir(java.io.File(context.cacheDir, "media3"))
                deleteDir(java.io.File(context.cacheDir, "video"))
                Log.d(TAG, "clearCache — ExoPlayer cache deleted")

                // 3. TDLib temporary files (NOT the session db — only the temp subdir)
                deleteDir(java.io.File(context.filesDir, "tdlib/temp"))
                deleteDir(java.io.File(context.filesDir, "tdlib/thumbnails"))
                Log.d(TAG, "clearCache — TDLib temp deleted")

                // 4. Entire internal cache dir (catches any remaining temp files)
                deleteDir(context.cacheDir)
                context.cacheDir.mkdirs() // recreate so app can write again

                // 5. Entire external cache dir
                deleteDir(context.externalCacheDir)
                context.externalCacheDir?.mkdirs()

                val sizeAfter = calcCacheSize()
                Log.d(TAG, "clearCache — done: deletedFiles=$deletedFiles deletedBytes=$deletedBytes sizeAfter=$sizeAfter bytes")
                _cacheSize.value = sizeAfter
                // v1.1.7 (issue #15 pt.11): clear-cache deleted physical files —
                // reconcile the download rows NOW so re-download works instead of the
                // app "recognising it not to download" (phantom already-downloaded).
                downloadManager.reconcileNow()
                refreshStorageStats()
            } catch (e: Exception) {
                Log.e(TAG, "clearCache — failed", e)
            }
        }
    }

    // FIX: clearAllStorage — delete downloads + caches ONLY; DO NOT touch TDLib session/db so user stays logged in
    fun clearAllStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                var deletedFiles = 0
                var deletedBytes = 0L

                // Helper: delete a file and accumulate stats
                fun deleteFile(f: java.io.File) {
                    if (!f.exists()) return
                    deletedBytes += f.length()
                    if (f.delete()) deletedFiles++
                    else Log.w(TAG, "clearAllStorage — could not delete ${f.absolutePath}")
                }

                // Helper: delete directory contents recursively, accumulate stats
                fun deleteDir(dir: java.io.File?) {
                    if (dir == null || !dir.exists()) return
                    dir.walkTopDown().filter { it.isFile }.forEach { deleteFile(it) }
                    dir.deleteRecursively()
                }

                Log.d(TAG, "clearAllStorage — starting")

                // 1. Delete files from custom SAF download folder if one is set
                val customUriStr = downloadManager.customDownloadPath.value
                if (customUriStr.isNotBlank()) {
                    try {
                        val uri = android.net.Uri.parse(customUriStr)
                        val docFile = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)
                        docFile?.listFiles()?.forEach { doc ->
                            val size = doc.length()
                            if (doc.delete()) { deletedFiles++; deletedBytes += size }
                        }
                        Log.d(TAG, "clearAllStorage — custom SAF folder cleared uri=$customUriStr")
                    } catch (e: Exception) {
                        Log.w(TAG, "clearAllStorage — custom folder delete failed", e)
                    }
                }

                // 2. Delete all downloaded video files from default app Movies dir
                context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.let { dir ->
                    dir.listFiles()?.forEach { deleteFile(it) }
                    dir.mkdirs()
                    Log.d(TAG, "clearAllStorage — Movies dir cleared")
                }

                // 3. FIX: DO NOT delete TDLib session db — only delete TDLib temp/thumbnails subdirs
                // Deleting the full tdlib dir logs the user out — that is incorrect behavior
                deleteDir(java.io.File(context.filesDir, "tdlib/temp"))
                deleteDir(java.io.File(context.filesDir, "tdlib/thumbnails"))
                Log.d(TAG, "clearAllStorage — TDLib temp/thumbnails cleared (session preserved)")

                // 4. Delete Telegram cached media from external files dir (excluding Movies subdir)
                context.getExternalFilesDir(null)?.let { dir ->
                    dir.listFiles()?.filter { it.name != "Movies" }?.forEach { deleteDir(it) }
                    Log.d(TAG, "clearAllStorage — external files (non-Movies) cleared")
                }

                // 5. Delete all cache dirs (Coil, ExoPlayer, temp)
                deleteDir(context.cacheDir)
                context.cacheDir.mkdirs()
                deleteDir(context.externalCacheDir)
                context.externalCacheDir?.mkdirs()
                Log.d(TAG, "clearAllStorage — cache dirs cleared")

                // 6. Clear DB download records, video metadata, watch progress — session NOT touched
                repository.clearAllStorage()

                Log.d(TAG, "clearAllStorage — complete: deletedFiles=$deletedFiles deletedBytes=$deletedBytes; Telegram session preserved")
                downloadManager.reconcileNow()
                refreshStorageStats()
            } catch (e: Exception) {
                Log.e(TAG, "clearAllStorage — failed", e)
            }
        }
    }

    // FIX: calcCacheSize — scan ALL cache locations: internal, external, TDLib temp, Coil, ExoPlayer
    private fun calcCacheSize(): Long {
        var size = 0L
        // Internal app cache dir (Coil thumbnails, ExoPlayer buffers, temp files)
        size += context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        Log.d(TAG, "calcCacheSize internal cacheDir=${context.cacheDir.absolutePath} size=$size")
        // External cache dir (additional thumbnails, temp)
        context.externalCacheDir?.let { ext ->
            val extSize = ext.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            size += extSize
            Log.d(TAG, "calcCacheSize externalCacheDir=${ext.absolutePath} extSize=$extSize")
        }
        // TDLib temp files stored inside filesDir/tdlib (not the session db, just temp media)
        val tdlibTemp = java.io.File(context.filesDir, "tdlib/temp")
        if (tdlibTemp.exists()) {
            val tdSize = tdlibTemp.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            size += tdSize
            Log.d(TAG, "calcCacheSize tdlibTemp=${tdlibTemp.absolutePath} tdSize=$tdSize")
        }
        Log.d(TAG, "calcCacheSize total=$size bytes")
        return size
    }

    private fun calcDownloadStorage(): Long {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun countDownloadedFiles(): Int {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return 0
        return dir.listFiles()?.count { it.isFile } ?: 0
    }

    // Telegram account
    val currentUser: StateFlow<com.trixsearch.hasikit.telegram.domain.model.TelegramUser?> =
        telegramAuthRepository.authState
            .map { state ->
                if (state is com.trixsearch.hasikit.telegram.domain.model.AuthState.Authenticated) state.user
                else null
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun logout() {
        viewModelScope.launch {
            Log.d(TAG, "logout")
            telegramAuthRepository.logout()
        }
    }

    fun forceDeleteSession() {
        viewModelScope.launch {
            Log.d(TAG, "forceDeleteSession")
            telegramAuthRepository.forceDeleteSession()
        }
    }

    // Telegram sources
    val officialSources = telegramSourceConfig.officialSources

    val userSources: StateFlow<List<TelegramSource>> = telegramSourceConfig.userSourcesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addUserSource(identifier: String, displayName: String) {
        viewModelScope.launch {
            telegramSourceConfig.addUserSource(
                TelegramSource(identifier = identifier.trim(), displayName = displayName.trim())
            )
        }
    }

    fun removeUserSource(identifier: String) {
        viewModelScope.launch {
            telegramSourceConfig.removeUserSource(identifier)
        }
    }

    // Import from Telegram — fetch user's joined channels, groups, supergroups
    data class TelegramChatEntry(val chatId: Long, val title: String, val type: String)

    private val _joinedChats = MutableStateFlow<List<TelegramChatEntry>>(emptyList())
    val joinedChats: StateFlow<List<TelegramChatEntry>> = _joinedChats

    private val _isLoadingChats = MutableStateFlow(false)
    val isLoadingChats: StateFlow<Boolean> = _isLoadingChats

    // Fetch all joined channels/groups/supergroups from TDLib
    fun fetchJoinedChats() {
        viewModelScope.launch {
            _isLoadingChats.value = true
            _joinedChats.value = emptyList()
            try {
                val chats = suspendCancellableCoroutine<TdApi.Chats?> { cont ->
                    telegramClientService.send(TdApi.GetChats(TdApi.ChatListMain(), 500)) { result ->
                        cont.resume(if (result is TdApi.Chats) result else null)
                    }
                    cont.invokeOnCancellation {}
                } ?: return@launch

                // Convert LongArray to List before mapNotNull — LongArray has no mapNotNull extension
                val entries = chats.chatIds.toList().mapNotNull { chatId ->
                    suspendCancellableCoroutine<TelegramChatEntry?> { cont ->
                        telegramClientService.send(TdApi.GetChat(chatId)) { result ->
                            if (result is TdApi.Chat) {
                                val type = when (val t = result.type) {
                                    is TdApi.ChatTypeSupergroup -> if (t.isChannel) "Channel" else "Supergroup"
                                    is TdApi.ChatTypeBasicGroup -> "Group"
                                    else -> null
                                }
                                // Only include channels, groups, supergroups — skip private chats
                                if (type != null) cont.resume(TelegramChatEntry(chatId, result.title, type))
                                else cont.resume(null)
                            } else cont.resume(null)
                        }
                        cont.invokeOnCancellation {}
                    }
                }
                _joinedChats.value = entries.sortedBy { entry -> entry.title }
            } catch (e: Exception) {
                Log.e(TAG, "fetchJoinedChats error", e)
            } finally {
                _isLoadingChats.value = false
            }
        }
    }

    // Add multiple sources at once from the import dialog
    fun addUserSourcesFromChats(selected: List<TelegramChatEntry>) {
        viewModelScope.launch {
            selected.forEach { chat ->
                telegramSourceConfig.addUserSource(
                    TelegramSource(identifier = chat.chatId.toString(), displayName = chat.title)
                )
            }
        }
    }
}

// ─── Section model for search filtering ───────────────────────────────────────

private data class SettingsSection(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val keywords: List<String>
)

// Settings section order: Account, Sources, Player, Downloads, Appearance, Language, Advanced, Request, About, Sign Out
// v1.1.2: composable provider so section titles go through the in-app translation layer.
@Composable
private fun allSections(): List<SettingsSection> = listOf(
    SettingsSection("account", t("settings_account"), Icons.Default.AccountCircle, listOf("account", "telegram", "login", "profile", "phone", "user")),
    SettingsSection("sources", t("settings_sources"), Icons.Default.Subscriptions, listOf("source", "channel", "telegram", "media", "content")),
    SettingsSection("player", t("settings_player"), Icons.Default.PlayCircle, listOf("player", "playback", "auto", "quality", "speed", "stream", "call", "headphone", "background", "audio", "lock")),
    // v1.1.5: whole-app touch vibration — Sanskrit intensity levels निम्न/मध्यम/उच्च/अति-उच्च
    SettingsSection("haptics", t("settings_haptics"), Icons.Default.Vibration, listOf("haptic", "vibration", "touch", "feedback", "nimna", "madhyam", "uchch", "ati")),
    SettingsSection("downloads", t("settings_downloads"), Icons.Default.Download, listOf("download", "wifi", "network", "location", "folder")),
    SettingsSection("appearance", t("settings_appearance"), Icons.Default.Palette, listOf("appearance", "theme", "dark", "light", "color")),
    SettingsSection("language", t("settings_language"), Icons.Default.Language, listOf("language", "hindi", "english", "locale", "translation")),
    // v1.1.7 (issue #15 pt.22): STORAGE is now a FIRST-LEVEL section (Metrolist
    // structure): stats + save-to-gallery toggle + Storage Management entry — the
    // old split (gallery toggle in Downloads, management in Advanced) is gone.
    SettingsSection("storage", t("settings_storage"), Icons.Default.Storage, listOf("storage", "cache", "gallery", "save", "space", "clear")),
    // v1.1.7 (issue #15 pt.20): Metrolist-style Updates section (check + changelog);
    // NO nightly-builds option because Hasikit has no nightly builds (request).
    SettingsSection("updates", t("settings_updates"), Icons.Default.Update, listOf("update", "version", "changelog", "release", "whats new")),
    // Advanced settings section — dangerous options moved here from main settings
    SettingsSection("advanced", t("settings_advanced"), Icons.Default.Tune, listOf("advanced", "cache", "clear", "delete", "telegram", "reset", "aspect", "ratio", "custom")),
    SettingsSection("request", t("settings_request"), Icons.Default.MovieFilter, listOf("request", "movie", "anime", "series", "content", "bot")),
    SettingsSection("about", t("settings_about"), Icons.Default.Info, listOf("about", "version", "developer", "github", "website", "trixsearch", "update")),
    // Sign Out moved to bottom — users rarely need it
    SettingsSection("signout", t("settings_sign_out"), Icons.AutoMirrored.Filled.ExitToApp, listOf("logout", "sign out", "exit", "session"))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val appTheme by viewModel.appTheme.collectAsState()
    val wifiOnly by viewModel.wifiOnly.collectAsState()
    val autoPlay by viewModel.autoPlay.collectAsState()
    val streamingQuality by viewModel.streamingQuality.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val userSources by viewModel.userSources.collectAsState()
    val officialSources = viewModel.officialSources
    // Import from Telegram joined chats state
    val joinedChats by viewModel.joinedChats.collectAsState()
    val isLoadingChats by viewModel.isLoadingChats.collectAsState()
    val galleryVisible by viewModel.galleryVisible.collectAsState()
    // v1.1.7 (issue #15 pt.21/22): storage stats for the first-level Storage section
    val cacheSize by viewModel.cacheSize.collectAsState()
    val storageUsed by viewModel.storageUsed.collectAsState()
    val downloadCount by viewModel.downloadCount.collectAsState()
    val downloadPath by viewModel.downloadPath.collectAsState()
    val resumeAfterCall by viewModel.resumeAfterCall.collectAsState()
    val pauseOnHeadphoneRemoval by viewModel.pauseOnHeadphoneRemoval.collectAsState()
    val backgroundAudio by viewModel.backgroundAudio.collectAsState()
    // Autoplay next video preference
    val autoplayNext by viewModel.autoplayNext.collectAsState()
    // Delete files when deleted in app preference
    val deleteFilesOnDelete by viewModel.deleteFilesOnDelete.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshStorageStats() }

    val sections = allSections()
    val visibleSections = remember(sections, searchQuery) {
        if (searchQuery.isBlank()) sections
        else sections.filter { section ->
            section.keywords.any { it.contains(searchQuery.trim(), ignoreCase = true) } ||
                section.title.contains(searchQuery.trim(), ignoreCase = true)
        }
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    // Title Top Padding — reduce to tighten header spacing
                    .padding(top = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                ) {
                    Icon(Icons.Default.Settings, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(t("nav_settings"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(t("settings_search_hint"), style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Clear, "Clear", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
                )
            }
        }
    ) { padding ->
        if (visibleSections.isEmpty()) {
            Box(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.SearchOff, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(t("no_settings_found").replace("%1", searchQuery), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(visibleSections, key = { it.id }) { section ->
                    when (section.id) {
                        "account" -> AccountSection(currentUser)
                        // Sources section — only shows user-added sources; official sources work internally
                        "sources" -> TelegramSourcesSection(
                            officialSources = officialSources,
                            userSources = userSources,
                            onAddSource = viewModel::addUserSource,
                            onRemoveSource = viewModel::removeUserSource,
                            joinedChats = joinedChats,
                            isLoadingChats = isLoadingChats,
                            onFetchChats = viewModel::fetchJoinedChats,
                            onAddFromChats = viewModel::addUserSourcesFromChats
                        )
                        "player" -> PlayerSection(
                            autoPlay = autoPlay,
                            quality = streamingQuality,
                            onAutoPlay = viewModel::setAutoPlay,
                            // Reserved for future adaptive quality support
                            onQualityClick = {},
                            resumeAfterCall = resumeAfterCall,
                            onResumeAfterCall = viewModel::setResumeAfterCall,
                            pauseOnHeadphoneRemoval = pauseOnHeadphoneRemoval,
                            onPauseOnHeadphoneRemoval = viewModel::setPauseOnHeadphoneRemoval,
                            backgroundAudio = backgroundAudio,
                            onBackgroundAudio = viewModel::setBackgroundAudio,
                            // Autoplay next video after completion setting
                            autoplayNext = autoplayNext,
                            onAutoplayNext = viewModel::setAutoplayNext
                        )
                        // v1.1.5: touch-vibration section — enable/disable + Sanskrit levels
                        "haptics" -> HapticsSection()
                        // v1.1.7 (issue #15 pt.22): gallery toggle moved to Storage —
                        // Downloads keeps ONLY download semantics (wifi / location /
                        // delete behaviour); no two similar settings remain.
                        "downloads" -> DownloadsSection(
                            wifiOnly = wifiOnly,
                            onWifiOnly = viewModel::setWifiOnly,
                            downloadPath = downloadPath,
                            onPickFolder = viewModel::setDownloadPath,
                            deleteFilesOnDelete = deleteFilesOnDelete,
                            onDeleteFilesOnDelete = viewModel::setDeleteFilesOnDelete,
                            galleryVisible = galleryVisible
                        )
                        // v1.1.7 (issue #15 pt.22): first-level Storage section — stats,
                        // save-to-gallery toggle, and the Storage Management entry
                        "storage" -> StorageSection(
                            downloadCount = downloadCount,
                            storageUsed = storageUsed,
                            cacheSize = cacheSize,
                            galleryVisible = galleryVisible,
                            onGalleryVisible = viewModel::setGalleryVisible,
                            onManageStorage = { navController.navigate(Screen.StorageManagement.route) }
                        )
                        // v1.1.7 (issue #15 pt.20): Updates — check-now + changelog
                        "updates" -> UpdatesSection()
                        "appearance" -> AppearanceSection(appTheme, onThemeClick = { showThemeDialog = true })
                        "language" -> LanguageSection(onClick = { navController.navigate(Screen.Language.route) })
                        // Advanced settings navigates to dedicated sub-screen
                        "advanced" -> AdvancedSection(onClick = { navController.navigate(Screen.AdvancedSettings.route) })
                        "request" -> RequestSection(onClick = { navController.navigate(Screen.RequestContent.route) })
                        "about" -> AboutSection(onOpenChat = { navController.navigate(Screen.MaintainerChat.route) })
                        // Sign Out section — placed at bottom so users don’t tap it accidentally
                        "signout" -> SignOutSection(onLogout = { showLogoutDialog = true })
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }

    // Theme dialog — v1.1.3: mode (dark/light/system) + ACCENT COLOR swatches
    // (MovieDex ThemeProvider.setAccentColor pattern: the selected tint re-derives
    // the whole Material color scheme live).
    if (showThemeDialog) {
        val accentTint by viewModel.accentTint.collectAsState()
        val themeStyle by viewModel.themeStyle.collectAsState()
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            icon = { Icon(Icons.Default.Palette, null) },
            title = { Text(t("app_theme")) },
            text = {
                Column {
                    listOf(AppTheme.SYSTEM to t("theme_system"), AppTheme.LIGHT to t("theme_light"), AppTheme.DARK to t("theme_dark")).forEach { (theme, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { viewModel.setTheme(theme) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = appTheme == theme, onClick = { viewModel.setTheme(theme) })
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    // v1.1.4: theme style — Expressive (M3 spec default) / Glass (v1.1.3 look)
                    Text(
                        t("theme_style"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    listOf(ThemeStyle.EXPRESSIVE to t("theme_style_expressive"), ThemeStyle.GLASS to t("theme_style_glass")).forEach { (style, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { viewModel.setThemeStyle(style) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = themeStyle == style, onClick = { viewModel.setThemeStyle(style) })
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Text(
                        t("accent_color"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        t("accent_color_hint"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    // Accent color swatches — pick any of the 9 tints + RANDOM
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
                    ) {
                        com.trixsearch.hasikit.ui.theme.AccentTint.entries.take(5).forEach { tint ->
                            AccentSwatch(
                                tint = tint,
                                selected = accentTint == tint,
                                onClick = { viewModel.setAccentTint(tint) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
                    ) {
                        com.trixsearch.hasikit.ui.theme.AccentTint.entries.drop(5).filter { it != com.trixsearch.hasikit.ui.theme.AccentTint.RANDOM }.forEach { tint ->
                            AccentSwatch(
                                tint = tint,
                                selected = accentTint == tint,
                                onClick = { viewModel.setAccentTint(tint) }
                            )
                        }
                        // v1.1.7 (issue #15 pt.18): RANDOM — Metrolist-style per-video
                        // dynamic theming; the app re-themes on every video open.
                        AccentSwatch(
                            tint = com.trixsearch.hasikit.ui.theme.AccentTint.RANDOM,
                            selected = accentTint == com.trixsearch.hasikit.ui.theme.AccentTint.RANDOM,
                            onClick = { viewModel.setAccentTint(com.trixsearch.hasikit.ui.theme.AccentTint.RANDOM) }
                        )
                    }
                    if (accentTint == com.trixsearch.hasikit.ui.theme.AccentTint.RANDOM) {
                        Text(
                            t("theme_random"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeDialog = false }) { Text(t("ok")) } }
        )
    }

    // Logout dialog
    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            icon = { Icon(Icons.AutoMirrored.Filled.ExitToApp, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(t("sign_out_title")) },
            text = { Text(t("sign_out_confirm")) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.logout()
                        showLogoutDialog = false
                        navController.navigate(com.trixsearch.hasikit.ui.navigation.Screen.Auth.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(t("sign_out_title")) }
            },
            dismissButton = { TextButton(onClick = { showLogoutDialog = false }) { Text(t("cancel")) } }
        )
    }
}

// ─── Section composables ──────────────────────────────────────────────────────

@Composable
private fun TelegramSourcesSection(
    officialSources: List<com.trixsearch.hasikit.telegram.config.TelegramSource>,
    userSources: List<com.trixsearch.hasikit.telegram.config.TelegramSource>,
    onAddSource: (identifier: String, displayName: String) -> Unit,
    onRemoveSource: (identifier: String) -> Unit,
    // Import from Telegram joined chats
    joinedChats: List<SettingsViewModel.TelegramChatEntry>,
    isLoadingChats: Boolean,
    onFetchChats: () -> Unit,
    onAddFromChats: (List<SettingsViewModel.TelegramChatEntry>) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var newIdentifier by remember { mutableStateOf("") }
    var newDisplayName by remember { mutableStateOf("") }
    // Multi-select state for import dialog — copy-on-write set, avoids SnapshotStateSet classpath issues
    var selectedChats by remember { mutableStateOf(setOf<Long>()) }

    SettingsGroup(t("my_sources"), Icons.Default.Subscriptions) {
        // Official sources work internally but are NOT displayed here
        // They are always active in the background for content fetching

        // User-added sources only
        if (userSources.isEmpty()) {
            ListItem(
                headlineContent = { Text(t("no_sources_yet"), style = MaterialTheme.typography.bodyMedium) },
                supportingContent = { Text(t("add_channels_hint"), style = MaterialTheme.typography.bodySmall) },
                leadingContent = { Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        } else {
            userSources.forEach { source ->
                ListItem(
                    headlineContent = { Text(source.displayName, fontWeight = FontWeight.Medium) },
                    supportingContent = { Text(source.identifier, style = MaterialTheme.typography.bodySmall) },
                    leadingContent = { Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    trailingContent = {
                        IconButton(onClick = { onRemoveSource(source.identifier) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Delete, "Remove", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        }
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
        }

        if (BuildConfig.ALLOW_USER_SOURCES) {
            // Import from Telegram — fetch joined channels/groups for multi-select
            SettingsClickRow(
                icon = Icons.Default.ImportExport,
                title = t("import_from_telegram"),
                subtitle = t("import_hint"),
                onClick = {
                    selectedChats = emptySet()
                    onFetchChats()
                    showImportDialog = true
                }
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            // Manual add by identifier
            SettingsClickRow(
                icon = Icons.Default.Add,
                title = t("add_manually"),
                subtitle = t("add_manually_hint"),
                onClick = { showAddDialog = true }
            )
        }
    }

    // FIX #1 — Add Source Search: search query state for filtering joined chats in import dialog
    var chatSearchQuery by remember { mutableStateOf("") }

    // Import from Telegram dialog — multi-select list of joined chats
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false; chatSearchQuery = "" },
            icon = { Icon(Icons.Default.ImportExport, null) },
            title = { Text(t("import_from_telegram")) },
            text = {
                Column {
                    if (isLoadingChats) {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CurvyLoader(modifier = Modifier.size(32.dp))
                                Spacer(Modifier.height(8.dp))
                                Text(t("loading_chats"), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else if (joinedChats.isEmpty()) {
                        Text(t("no_chats_found"), style = MaterialTheme.typography.bodySmall)
                    } else {
                        // FIX #1 — Search bar filters channels/groups/supergroups by name instantly
                        OutlinedTextField(
                            value = chatSearchQuery,
                            onValueChange = { chatSearchQuery = it },
                            placeholder = { Text(t("search_chats_hint"), style = MaterialTheme.typography.bodySmall) },
                            leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (chatSearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { chatSearchQuery = "" }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Clear, "Clear", modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            singleLine = true
                        )
                        Spacer(Modifier.height(8.dp))
                        // FIX #1 — Filter joined chats by name; include channels, groups, supergroups
                        val filteredChats = remember(joinedChats, chatSearchQuery) {
                            if (chatSearchQuery.isBlank()) joinedChats
                            else joinedChats.filter { it.title.contains(chatSearchQuery.trim(), ignoreCase = true) }
                        }
                        if (filteredChats.isEmpty()) {
                            Text(t("no_results_query").replace("%1", chatSearchQuery), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Text(
                                t("select_chats_to_add"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                                items(filteredChats.size) { idx ->
                                    val chat = filteredChats[idx]
                                    val isChecked = chat.chatId in selectedChats
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                // Copy-on-write toggle
                                                selectedChats = if (isChecked) selectedChats - chat.chatId else selectedChats + chat.chatId
                                            }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = {
                                                // Copy-on-write toggle
                                                selectedChats = if (it) selectedChats + chat.chatId else selectedChats - chat.chatId
                                            }
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(chat.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                            Text(chat.type, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toAdd = joinedChats.filter { it.chatId in selectedChats }
                        onAddFromChats(toAdd)
                        showImportDialog = false
                    },
                    enabled = selectedChats.isNotEmpty() && !isLoadingChats
                ) {
                    // Use local val to avoid size() parse ambiguity in string template
                    val selSize = selectedChats.size
                    val addLabel = if (selectedChats.isEmpty()) t("add") else t("add_count").replace("%1", selSize.toString())
                    Text(addLabel)
                }
            },
            dismissButton = { TextButton(onClick = { showImportDialog = false; chatSearchQuery = "" }) { Text("Cancel") } }
        )
    }

    // Manual add dialog
    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false; newIdentifier = ""; newDisplayName = "" },
            icon = { Icon(Icons.Default.Add, null) },
            title = { Text(t("add_manually")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newIdentifier,
                        onValueChange = { newIdentifier = it },
                        label = { Text(t("channel_group_label")) },
                        placeholder = { Text("@channel, -1001234567890, or t.me/+link") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )
                    OutlinedTextField(
                        value = newDisplayName,
                        onValueChange = { newDisplayName = it },
                        label = { Text(t("display_name_label")) },
                        placeholder = { Text(t("my_channel_placeholder")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newIdentifier.isNotBlank() && newDisplayName.isNotBlank()) {
                            onAddSource(newIdentifier, newDisplayName)
                            showAddDialog = false
                            newIdentifier = ""
                            newDisplayName = ""
                        }
                    },
                    enabled = newIdentifier.isNotBlank() && newDisplayName.isNotBlank()
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false; newIdentifier = ""; newDisplayName = "" }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AccountSection(
    user: com.trixsearch.hasikit.telegram.domain.model.TelegramUser?
) {
    SettingsGroup(t("settings_account"), Icons.Default.AccountCircle) {
        if (user != null) {
            ListItem(
                headlineContent = { Text(user.displayName, fontWeight = FontWeight.SemiBold) },
                supportingContent = {
                    Column {
                        if (user.phoneNumber.isNotBlank()) Text(user.phoneNumber, style = MaterialTheme.typography.bodySmall)
                        user.username?.let { Text("@$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    }
                },
                leadingContent = {
                    // Profile photo: load from Telegram if available, fallback to initials avatar
                    if (!user.profilePhotoUrl.isNullOrBlank()) {
                        coil.compose.AsyncImage(
                            model = if (user.profilePhotoUrl.startsWith("/")) "file://${user.profilePhotoUrl}" else user.profilePhotoUrl,
                            contentDescription = null,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                user.firstName.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            )
        } else {
            ListItem(
                headlineContent = { Text(t("not_signed_in"), fontWeight = FontWeight.Medium) },
                leadingContent = { Icon(Icons.Default.AccountCircle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(44.dp)) }
            )
        }
    }
}

// Sign Out section — placed at bottom of settings list so users don’t tap it accidentally
@Composable
private fun SignOutSection(onLogout: () -> Unit) {
    SettingsGroup(t("sign_out_title"), Icons.AutoMirrored.Filled.ExitToApp) {
        SettingsClickRow(
            icon = Icons.AutoMirrored.Filled.ExitToApp,
            title = t("sign_out_title"),
            subtitle = t("sign_out_hint"),
            onClick = onLogout,
            tintColor = MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun LanguageSection(onClick: () -> Unit) {
    SettingsGroup(t("settings_language"), Icons.Default.Language) {
        SettingsClickRow(
            icon = Icons.Default.Translate,
            title = t("app_language"),
            subtitle = t("change_display_language"),
            onClick = onClick
        )
    }
}

@Composable
private fun RequestSection(onClick: () -> Unit) {
    SettingsGroup(t("settings_request"), Icons.Default.MovieFilter) {
        SettingsClickRow(
            icon = Icons.Default.Send,
            title = t("request_row"),
            subtitle = t("request_via_bot"),
            onClick = onClick
        )
    }
}

@Composable
private fun AppearanceSection(appTheme: AppTheme, onThemeClick: () -> Unit) {
    SettingsGroup(t("settings_appearance"), Icons.Default.Palette) {
        SettingsClickRow(
            icon = Icons.Default.DarkMode,
            title = t("theme"),
            subtitle = when (appTheme) {
                AppTheme.DARK -> t("theme_dark")
                AppTheme.LIGHT -> t("theme_light")
                AppTheme.SYSTEM -> t("theme_system")
            },
            onClick = onThemeClick
        )
    }
}

@Composable
private fun PlayerSection(
    autoPlay: Boolean,
    quality: String,
    onAutoPlay: (Boolean) -> Unit,
    onQualityClick: () -> Unit,
    // Added resume after call toggle
    resumeAfterCall: Boolean,
    onResumeAfterCall: (Boolean) -> Unit,
    // Added pause on headphone removal toggle
    pauseOnHeadphoneRemoval: Boolean,
    onPauseOnHeadphoneRemoval: (Boolean) -> Unit,
    // Added background audio (continue when screen locked) toggle
    backgroundAudio: Boolean,
    onBackgroundAudio: (Boolean) -> Unit,
    // Autoplay next video after completion — radio group: auto play next vs repeat same
    autoplayNext: Boolean,
    onAutoplayNext: (Boolean) -> Unit
) {
    SettingsGroup(t("settings_player"), Icons.Default.PlayCircle) {
        SettingsToggleRow(Icons.Default.PlayArrow, t("auto_play"), t("auto_play_hint"), autoPlay, onAutoPlay)
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Added resume playback after phone calls setting
        SettingsToggleRow(Icons.Default.Phone, t("resume_after_calls"), t("resume_after_calls_hint"), resumeAfterCall, onResumeAfterCall)
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Added pause on headphone removal setting
        SettingsToggleRow(Icons.Default.HeadsetOff, t("pause_on_headphone_removal"), t("pause_on_headphone_removal_hint"), pauseOnHeadphoneRemoval, onPauseOnHeadphoneRemoval)
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Added background audio (continue when screen locked) setting
        SettingsToggleRow(Icons.Default.ScreenLockPortrait, t("background_audio"), t("background_audio_hint"), backgroundAudio, onBackgroundAudio)
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Autoplay settings — radio group: Auto Play Next Video vs Repeat Same Video
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SkipNext, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(16.dp))
                Text(t("after_video_ends"), fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(6.dp))
            // Radio option: Auto Play Next Video After Completion
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onAutoplayNext(true) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = autoplayNext, onClick = { onAutoplayNext(true) })
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(t("autoplay_next"), style = MaterialTheme.typography.bodyMedium)
                    Text(t("autoplay_next_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Radio option: Repeat Same Video
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onAutoplayNext(false) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = !autoplayNext, onClick = { onAutoplayNext(false) })
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(t("repeat_same"), style = MaterialTheme.typography.bodyMedium)
                    Text(t("repeat_same_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// Added Advanced Settings entry point — dangerous options moved here from main settings
@Composable
private fun AdvancedSection(onClick: () -> Unit) {
    SettingsGroup(t("settings_advanced"), Icons.Default.Tune) {
        SettingsClickRow(
            icon = Icons.Default.Tune,
            title = t("settings_advanced"),
            subtitle = t("storage_hint"),
            onClick = onClick
        )
    }
}

@Composable
private fun DownloadsSection(
    wifiOnly: Boolean,
    onWifiOnly: (Boolean) -> Unit,
    downloadPath: String,
    onPickFolder: (String) -> Unit,
    // Delete files when deleted in app — true = immediate delete, false = move to trash
    deleteFilesOnDelete: Boolean,
    onDeleteFilesOnDelete: (Boolean) -> Unit,
    // v1.1.7 (issue #15 pt.22): read-only interlock — the Save-to-Gallery toggle
    // itself now lives in the STORAGE section (Metrolist structure, request:
    // "maybe save to gallery option is not inside Storage option same as
    // Metrolist … there must not be two of similar settings").
    galleryVisible: Boolean = false
) {
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let { onPickFolder(it.toString()) }
    }
    val displayPath = when {
        downloadPath.isBlank() -> t("download_location_default")
        else -> try { Uri.parse(downloadPath).lastPathSegment ?: downloadPath } catch (e: Exception) { downloadPath }
    }
    SettingsGroup(t("settings_downloads"), Icons.Default.Download) {
        SettingsToggleRow(Icons.Default.Wifi, t("wifi_only"), t("wifi_only_hint"), wifiOnly, onWifiOnly)
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Download Location is only enabled when Show In Gallery is ON.
        // When gallery is OFF, files go to app-private storage which cannot be user-selected.
        ListItem(
            headlineContent = {
                Text(
                    t("download_location"),
                    fontWeight = FontWeight.Medium,
                    color = if (galleryVisible) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                )
            },
            supportingContent = {
                Text(
                    if (galleryVisible) displayPath
                    else t("download_location_locked"),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (galleryVisible) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
            },
            leadingContent = {
                Icon(
                    Icons.Default.FolderOpen, null,
                    tint = if (galleryVisible) MaterialTheme.colorScheme.onSurfaceVariant
                           else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                )
            },
            trailingContent = {
                Icon(
                    Icons.Default.ChevronRight, null,
                    tint = if (galleryVisible) MaterialTheme.colorScheme.onSurfaceVariant
                           else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                )
            },
            modifier = if (galleryVisible) Modifier.clickable { folderPickerLauncher.launch(null) } else Modifier
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Delete files when deleted in app — ON = immediate delete, OFF = move to trash folder
        SettingsToggleRow(
            icon = Icons.Default.DeleteForever,
            title = t("delete_files_when_deleted"),
            subtitle = if (deleteFilesOnDelete) t("delete_files_immediately")
                       else t("delete_files_trash"),
            checked = deleteFilesOnDelete,
            onCheckedChange = onDeleteFilesOnDelete
        )
    }
}

// v1.1.7 (issue #15 pt.21 + pt.22): Storage is a Metrolist-style section — stats,
// the Save-to-Gallery toggle (moved here from Downloads) and the ONE entry to
// Storage Management (the old duplicate entry in Advanced Settings is removed).
@Composable
private fun StorageSection(
    downloadCount: Int,
    storageUsed: Long,
    cacheSize: Long,
    galleryVisible: Boolean,
    onGalleryVisible: (Boolean) -> Unit,
    onManageStorage: () -> Unit
) {
    SettingsGroup(t("settings_storage"), Icons.Default.Storage) {
        SettingsInfoRow(Icons.Default.VideoFile, "Downloaded Videos", "$downloadCount file" + if (downloadCount != 1) "s" else "")
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SettingsInfoRow(Icons.Default.Download, "Downloads Used", formatBytes(storageUsed))
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SettingsInfoRow(Icons.Default.Cached, "Cache Size", formatBytes(cacheSize))
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // v1.1.7 (issue #15 pt.22): Save-to-Gallery toggle — lives HERE now
        // ("maybe save to gallery option is not inside Storage option same as
        // Metrolist"), not in Downloads. One place, no duplicates.
        SettingsToggleRow(
            icon = Icons.Default.PhotoLibrary,
            title = t("show_in_gallery"),
            subtitle = t("show_in_gallery_hint"),
            checked = galleryVisible,
            onCheckedChange = onGalleryVisible
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // ONE entry to Storage Management (cache thumbnails / player cache /
        // downloads clearing with sizes — the Metrolist-style storage manager)
        ListItem(
            headlineContent = { Text(t("manage_storage"), fontWeight = FontWeight.Medium) },
            supportingContent = { Text(t("storage_management_hint"), style = MaterialTheme.typography.bodySmall) },
            leadingContent = { Icon(Icons.Default.Storage, null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = { Icon(Icons.Default.ChevronRight, null) },
            modifier = Modifier.clickable { Haptics.tap(); onManageStorage() }
        )
    }
}

/**
 * v1.1.5: whole-app TOUCH VIBRATION section (request: "add vibration in the whole
 * app, and the vibration is by default set on low, but there sould be an option to
 * disable touch vibration in the whole app … in the option make a progress bar
 * someone can select how much vibration he needs Nimna, Madhyam, Uchch, ati-uccha
 * … when someone select give a response back with same amount of vibration he
 * selects with icons low = half moon, medium is full moon, high is sun, very high
 * is Angry sun … make sure the sanskrit names are always be there").
 *
 *  - Toggle: touch vibration ON/OFF (whole app; default ON at निम्न).
 *  - Wavy M3-Expressive slider with the four Sanskrit levels — every selection
 *    answers with exactly that much vibration.
 */
@Composable
private fun HapticsSection() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf<Boolean?>(null) }
    var level by remember { mutableStateOf<HapticLevel?>(null) }
    LaunchedEffect(Unit) {
        context.settingsDataStore.data.collect { prefs ->
            if (enabled == null) enabled = prefs[Haptics.KEY_ENABLED] ?: true
            if (level == null) level = HapticLevel.fromKey(prefs[Haptics.KEY_LEVEL])
        }
    }
    val on = enabled ?: true
    val currentLevel = level ?: HapticLevel.NIMNA

    fun pick(l: HapticLevel) {
        level = l
        // Response back with the SAME amount of vibration the user selects
        Haptics.perform(l)
        Haptics.setLevel(context, l)
    }

    SettingsGroup(t("settings_haptics"), Icons.Default.Vibration) {
        SettingsToggleRow(
            icon = Icons.Default.Vibration,
            title = t("haptics_touch"),
            subtitle = t("haptics_touch_hint"),
            checked = on,
            onCheckedChange = { v ->
                Haptics.tap()
                enabled = v
                Haptics.setEnabled(context, v)
            }
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        ListItem(
            headlineContent = { Text(t("haptics_level"), fontWeight = FontWeight.Medium) },
            supportingContent = { Text(t("haptics_level_hint"), style = MaterialTheme.typography.bodySmall) },
            leadingContent = { Icon(currentLevel.icon, null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = {
                // Sanskrit name ALWAYS present — "निम्न (Nimna)" style
                Text(currentLevel.label, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
        )
        // The intensity "progress bar" — the M3 Expressive WAVY slider, 4 steps
        WavySlider(
            value = currentLevel.ordinal.toFloat(),
            onValueChange = { v ->
                val snapped = HapticLevel.entries[v.toInt().coerceIn(0, HapticLevel.entries.lastIndex)]
                if (snapped != level) pick(snapped)
            },
            onValueChangeFinished = { level?.let { Haptics.setLevel(context, it) } },
            valueRange = 0f..HapticLevel.entries.lastIndex.toFloat(),
            steps = HapticLevel.entries.size - 2,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        // The four levels as icon chips — half moon / full moon / sun / angry sun
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HapticLevel.entries.forEach { l ->
                FilterChip(
                    selected = l == currentLevel,
                    onClick = { pick(l) },
                    label = { Text(l.devanagari, style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = { Icon(l.icon, null, Modifier.size(16.dp)) }
                )
            }
        }
    }
}

/**
 * v1.1.7 (issue #15 pt.20): Metrolist-style UPDATES section.
 *
 * Request: "Metrolist put Changelogs too in there Update session, copy there
 * Updates session of Settings too, the thing is that we don't have nightly
 * builds yet so don't put that option, keep rest of the things as it is".
 *
 *  - current version row
 *  - "Check for Updates" — explicit tap (checks run automatically 12x/day)
 *  - "What's new (changelog)" — the latest release notes from GitHub
 *  - NO nightly-builds row (Hasikit has none)
 */
@Composable
private fun UpdatesSection() {
    val context = LocalContext.current
    var update by remember { mutableStateOf<com.trixsearch.hasikit.update.AppUpdate?>(null) }
    var checking by remember { mutableStateOf(false) }
    var upToDate by remember { mutableStateOf(false) }
    var changelogVersion by remember { mutableStateOf<String?>(null) }
    var changelogNotes by remember { mutableStateOf<String?>(null) }
    var showChangelog by remember { mutableStateOf(false) }
    var loadingChangelog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val runCheck: () -> Unit = {
        if (!checking) {
            scope.launch {
                checking = true
                val checker = com.trixsearch.hasikit.update.AppUpdateChecker(context)
                checker.markCheckedNow()
                update = checker.checkForUpdate()
                checking = false
                if (update == null) upToDate = true
            }
        }
    }

    update?.let { u ->
        com.trixsearch.hasikit.update.UpdateDialog(update = u, onDismiss = { update = null })
    }
    if (upToDate) {
        com.trixsearch.hasikit.update.UpToDateDialog(onDismiss = { upToDate = false })
    }
    if (showChangelog) {
        AlertDialog(
            onDismissRequest = { showChangelog = false },
            icon = { Icon(Icons.Default.NewReleases, null) },
            title = { Text("${t("whats_new")} — v${changelogVersion ?: BuildConfig.VERSION_NAME}") },
            text = {
                if (loadingChangelog) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) { com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(28.dp), strokeWidth = 2.dp) }
                } else {
                    Text(changelogNotes ?: t("changelog_empty"), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showChangelog = false }) { Text(t("ok")) } }
        )
    }

    SettingsGroup(t("settings_updates"), Icons.Default.Update) {
        // Current version
        SettingsInfoRow(Icons.Default.Info, t("current_version"), "v${BuildConfig.VERSION_NAME}")
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Check now — the explicit tap the request keeps ("when clicked to check")
        ListItem(
            headlineContent = {
                Text(
                    if (checking) t("checking_updates")
                    else if (update == null) t("update_check_now")
                    else t("update_available_short").replace("%1", update!!.versionName),
                    fontWeight = FontWeight.Medium,
                    color = if (update != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            },
            supportingContent = { Text(t("updates_hint"), style = MaterialTheme.typography.bodySmall) },
            leadingContent = {
                if (checking) com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Update, null, tint = if (update != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            },
            trailingContent = { Icon(Icons.Default.ChevronRight, null) },
            modifier = Modifier.clickable { Haptics.tap(); runCheck() }
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // Changelog row — fetches the latest release notes (Metrolist's "What's new")
        ListItem(
            headlineContent = { Text(t("update_changelog_row"), fontWeight = FontWeight.Medium) },
            supportingContent = { Text(t("changelog_hint"), style = MaterialTheme.typography.bodySmall) },
            leadingContent = { Icon(Icons.Default.NewReleases, null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = { Icon(Icons.Default.ChevronRight, null) },
            modifier = Modifier.clickable {
                Haptics.tap()
                showChangelog = true
                if (changelogNotes == null) {
                    scope.launch {
                        loadingChangelog = true
                        val info = com.trixsearch.hasikit.update.AppUpdateChecker(context).fetchLatestReleaseInfo()
                        changelogVersion = info?.first
                        changelogNotes = info?.second
                        loadingChangelog = false
                    }
                }
            }
        )
    }
}

@Composable
private fun AboutSection(onOpenChat: () -> Unit) {
    val context = LocalContext.current
    // v1.1.7 (issue #15 pt.20): the update-check row moved to the dedicated
    // UPDATES section (Metrolist-style); About keeps the app info + links + chat.
    SettingsGroup(t("settings_about"), Icons.Default.Info) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {}
                Icon(Icons.Default.PlayCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Hasikit", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                Text(t("version_by").replace("%1", BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    t("by_developer"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/trixsearch")))
                    }
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SettingsLinkRow(
            icon = Icons.Default.Code,
            title = t("github_row"),
            subtitle = "github.com/trixsearch/hasikit",
            url = "https://github.com/trixsearch/hasikit"
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SettingsLinkRow(
            icon = Icons.Default.Language,
            title = t("website_row"),
            subtitle = "trixsearch.github.io/",
            url = "https://trixsearch.github.io/"
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        // v1.1.3: FULL IN-APP CHAT with @hasikit_m_bot — opens the chat screen
        // (like Request a Movie) instead of leaving the app for a t.me link.
        SettingsClickRow(
            icon = Icons.Default.ChatBubble,
            title = t("chat_maintainer"),
            subtitle = t("chat_maintainer_hint"),
            onClick = onOpenChat
        )
    }
}

// ─── Reusable row components ──────────────────────────────────────────────────

@Composable
// Changed from private to internal so AdvancedSettingsScreen in the same module can access it
internal fun SettingsGroup(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Row(modifier = Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
        Card(shape = RoundedCornerShape(14.dp), elevation = CardDefaults.cardElevation(1.dp), modifier = Modifier.fillMaxWidth()) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingsToggleRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = { v -> Haptics.tap(); onCheckedChange(v) })
        }
    )
}

@Composable
private fun SettingsClickRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tintColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
        leadingContent = { Icon(icon, null, tint = tintColor) },
        trailingContent = { Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable { Haptics.tap(); onClick() }
    )
}

@Composable
private fun SettingsInfoRow(icon: ImageVector, title: String, subtitle: String) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    )
}

@Composable
private fun SettingsLinkRow(icon: ImageVector, title: String, subtitle: String, url: String) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = { Icon(Icons.Default.OpenInNew, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp)) },
        modifier = Modifier.clickable {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    )
}

@Composable
private fun AccentSwatch(
    tint: AccentTint,
    selected: Boolean,
    onClick: () -> Unit
) {
    // v1.1.7 (issue #15 pt.18): the RANDOM swatch shows a Shuffle icon over a
    // multi-color sweep — it is a MODE, not a single color.
    val isRandom = tint == AccentTint.RANDOM
    val color = if (isRandom) androidx.compose.ui.graphics.Color(0xFF6750A4) else AccentPalette.primary(tint)
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .size(34.dp)
            .clickable { Haptics.tap(); onClick() }
            .background(
                if (isRandom) androidx.compose.ui.graphics.Brush.sweepGradient(
                    listOf(
                        androidx.compose.ui.graphics.Color(0xFFEC407A),
                        androidx.compose.ui.graphics.Color(0xFFFF7043),
                        androidx.compose.ui.graphics.Color(0xFFFFCA28),
                        androidx.compose.ui.graphics.Color(0xFF66BB6A),
                        androidx.compose.ui.graphics.Color(0xFF29B6F6),
                        androidx.compose.ui.graphics.Color(0xFF5C6BC0),
                        androidx.compose.ui.graphics.Color(0xFFEC407A)
                    )
                ) else androidx.compose.ui.graphics.SolidColor(color),
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isRandom) {
            Icon(
                Icons.Default.Shuffle,
                contentDescription = t("theme_random"),
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(16.dp)
            )
        } else if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
