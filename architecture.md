# Hasikit Architecture

**Project:** Hasikit  
**Developer:** @trixsearch  
**Platform:** Android (Kotlin, Jetpack Compose, Media3, TDLib, Hilt, Room)

---

## Tech Stack

| Technology | Version | Purpose |
|---|---|---|
| Kotlin | 2.1.21 | Primary language |
| Jetpack Compose + Material 3 | BOM 2025.02.00 | UI layer |
| TDLib (libtdjni.so) | bundled | Telegram integration |
| Media3 ExoPlayer | 1.5.1 | Video playback engine |
| Hilt | 2.57.1 | Dependency injection |
| Room | 2.8.4 | Local database |
| DataStore Preferences | 1.1.1 | Settings persistence |
| WorkManager | 2.10.1 | Background downloads |
| Coil | 2.7.0 | Image loading |
| Kotlin Coroutines | 1.10.1 | Async operations |
| Navigation Compose | 2.8.8 | In-app navigation |
| Firebase Remote Config | 33.10.0 | Updates (planned) |

**Min SDK:** 26 | **Target SDK:** 35 | **Compile SDK:** 35 | **JVM Target:** 21

---

## High-Level Architecture

Hasikit follows Clean Architecture with three layers:

```
┌─────────────────────────────────────────┐
│           Presentation Layer            │
│  Jetpack Compose UI + ViewModels        │
│  Navigation Compose (NavGraph/Screen)   │
└────────────────────┬────────────────────┘
                     │
┌────────────────────▼────────────────────┐
│             Domain Layer                │
│  Repository Interfaces                  │
│  Domain Models (Video, DownloadTask,    │
│  WatchProgress, TelegramMedia)          │
└────────────────────┬────────────────────┘
                     │
┌────────────────────▼────────────────────┐
│              Data Layer                 │
│  Room (local DB)                        │
│  TDLib (Telegram)                       │
│  WorkManager (downloads)                │
│  DataStore (settings)                   │
└─────────────────────────────────────────┘
```

No traditional backend server. Telegram is the content delivery layer.

---

## Project Structure

```
app/src/main/java/com/trixsearch/hasikit/
│
├── data/
│   ├── local/
│   │   ├── dao/
│   │   │   └── VideoDao.kt               # Room DAO for all tables
│   │   ├── entities/
│   │   │   ├── VideoEntity.kt
│   │   │   ├── DownloadEntity.kt
│   │   │   ├── WatchProgressEntity.kt
│   │   │   ├── FavoriteEntity.kt
│   │   │   ├── WatchLaterEntity.kt
│   │   │   └── WatchHistoryEntity.kt
│   │   └── HasikitDatabase.kt            # Room database definition
│   └── repository/
│       └── VideoRepositoryImpl.kt        # VideoRepository implementation
│
├── domain/
│   ├── model/
│   │   ├── Video.kt                      # Core video domain model
│   │   ├── DownloadTask.kt               # Download state model
│   │   └── WatchProgress.kt             # Watch position model
│   └── repository/
│       ├── VideoRepository.kt            # Video data interface
│       └── TelegramRepository.kt         # Telegram data interface
│
├── telegram/
│   ├── config/
│   │   └── TelegramSourceConfig.kt       # Source definitions, ALLOW_USER_SOURCES flag
│   ├── data/
│   │   ├── repository/
│   │   │   ├── TelegramAuthRepositoryImpl.kt
│   │   │   ├── TelegramChannelRepositoryImpl.kt
│   │   │   └── TelegramMediaRepositoryImpl.kt
│   │   └── session/
│   │       └── TelegramSessionManager.kt # TDLib session lifecycle
│   ├── domain/
│   │   ├── model/
│   │   │   ├── TelegramMedia.kt
│   │   │   ├── TelegramMediaItem.kt
│   │   │   └── TelegramModels.kt
│   │   └── repository/
│   │       ├── TelegramAuthRepository.kt
│   │       ├── TelegramChannelRepository.kt
│   │       └── TelegramMediaRepository.kt
│   └── service/
│       └── TelegramClientService.kt      # TDLib client lifecycle, auth state machine
│
├── search/
│   └── SearchEngine.kt                   # Pure Kotlin search engine: parseIntent, normalize, score, rank, levenshtein
│
├── player/
│   └── HasikitPlayer.kt                  # Media3 ExoPlayer singleton
│
├── download/
│   ├── DownloadWorker.kt                 # WorkManager worker
│   └── HasikitDownloadManager.kt         # Download orchestration and state
│
├── ui/
│   ├── components/
│   │   ├── FastScroller.kt
│   │   └── ShimmerComponents.kt
│   ├── navigation/
│   │   ├── NavGraph.kt                   # Navigation graph definition
│   │   └── Screen.kt                     # Typed screen sealed class
│   ├── screens/
│   │   ├── auth/                         # AuthScreen, AuthViewModel
│   │   ├── home/                         # HomeScreen, HomeViewModel
│   │   ├── library/                      # LibraryScreen (4-tab: Downloads, Favorites, Watch Later, History)
│   │   ├── player/                       # PlayerScreen
│   │   ├── request/                      # RequestContentScreen
│   │   ├── search/                       # SearchScreen
│   │   └── settings/                     # SettingsScreen, AdvancedSettingsScreen, LanguageScreen, StorageManagementScreen
│   └── theme/
│       ├── Color.kt
│       ├── Theme.kt
│       └── Type.kt
│
├── di/
│   ├── telegram/
│   │   └── TelegramModule.kt             # Hilt module for Telegram dependencies
│   ├── DatabaseModule.kt                 # Hilt module for Room
│   └── RepositoryModule.kt               # Hilt module for repository bindings
│
├── util/
│   ├── LanguageManager.kt
│   └── SampleData.kt
│
├── HasikitApp.kt                         # Application class, @HiltAndroidApp
└── MainActivity.kt                       # Single activity, theme + navigation host
```

---

## Database

Room database: `HasikitDatabase`  
DataStore: `hasikit_settings`

### Tables

#### `videos`
Stores all video metadata fetched from Telegram.

| Field | Type | Notes |
|---|---|---|
| id | String (PK) | TDLib fileId |
| title | String | Cleaned title |
| fileId | Long | TDLib file identifier |
| localPath | String? | Path if downloaded |
| isDownloaded | Boolean | |
| isStreamable | Boolean | MessageVideo = true, MessageDocument = false |
| size | Long | File size in bytes |
| duration | Long | Duration in ms |
| thumbnailPath | String? | Local thumbnail path |
| chatId | Long | Source channel chatId |
| messageId | Long | TDLib message ID |

#### `downloads`
Tracks download tasks managed by WorkManager.

| Field | Type | Notes |
|---|---|---|
| videoId | String (PK) | References videos.id |
| state | DownloadState | DOWNLOADING, PAUSED, DOWNLOADED, FAILED |
| progress | Int | 0–100 |
| localPath | String? | Destination file path |
| workerId | String? | WorkManager work ID |

#### `watch_progress`
Stores last playback position per video.

| Field | Type | Notes |
|---|---|---|
| videoId | String (PK) | |
| position | Long | Last position in ms |
| duration | Long | Total duration in ms |
| updatedAt | Long | Timestamp |

#### `favorites`
Legacy save rows. v1.1.6: no longer written by the UI — the single रक्षणम् (Save For Later) action writes to `watch_later`; existing rows are read into the merged Library Saved list (favorites ∪ watch_later, deduped by videoId).

| Field | Type | Notes |
|---|---|---|
| videoId | String (PK) | |
| addedAt | Long | Timestamp |

#### `watch_later`
रक्षणम् (Save For Later) rows — written by the ONE save action (Home + Library sheets).

| Field | Type | Notes |
|---|---|---|
| videoId | String (PK) | |
| addedAt | Long | Timestamp |

#### `watch_history`
Full viewing history.

| Field | Type | Notes |
|---|---|---|
| videoId | String (PK) | |
| watchedAt | Long | Timestamp |

---

## Download Architecture

Downloads are managed by `HasikitDownloadManager` (Hilt singleton) using WorkManager.

```
User triggers download
        ↓
HasikitDownloadManager.startDownload()
        ↓
WorkManager enqueues DownloadWorker (unique name per video, KEEP policy)
        ↓
DownloadWorker calls TDLib DownloadFile (ACTIVE_DOWNLOAD priority)
        ↓
Progress event-fed and written to Room (downloads table, throttled ~2/s)
        ↓
On completion: videos.isDownloaded = true, localPath set,
               SAME notification flips to "Downloaded: …"
        ↓
Queue pump re-checks QUEUED rows → next download starts
```

State model: `QUEUED` → `DOWNLOADING` → `COMPLETED` | `PAUSED` | `FAILED`

Rules:
- Download path always read from `customDownloadPath` at enqueue time (never cached)
- **Sequential queue by default** (`DownloadGate`, fair mutex): one transfer at a time with the whole bandwidth; the gate releases on completion and the next QUEUED worker starts
- **v1.1.6 queue pump**: a Room observer in `HasikitDownloadManager.init` re-enqueues every QUEUED row with no live WorkManager job (ExistingWorkPolicy.KEEP — never duplicates) — heals process death, service kills and the "next download never started" bug (issue #13)
- **Per-video notification slots (v1.1.6)**: every worker's foreground notification uses `downloadNotificationId(videoId)` — one notification per transfer. On completion the SAME id is re-posted as "Downloaded: …" (Metrolist-style in-place update). The old single shared id let a completing worker's cancel tear down the foreground service and kill the queued worker
- Parallel mode (Advanced Settings): all transfers ungated simultaneously
- Stall detection: FAILED after 5 consecutive inactive polls
- Exponential backoff retry: 30s base
- Pause: cancels WorkManager worker + TDLib CancelDownloadFile
- Resume: re-enqueues WorkManager worker
- No hidden video cache — only explicit user downloads
- `deleteFilesOnDelete` flag (default true): ON = immediate file delete, OFF = move to `.trash/` folder
- `restoreFromTrash(title)` called by `startDownload` before enqueuing — restores instantly if match found in `.trash/`
- Trash folder: `<Movies parent>/.trash/` created on demand
- reconcileStaleDownloads on startup: FAILED-but-downloaded rows heal to COMPLETED; dead DOWNLOADING rows reset to PAUSED; QUEUED rows are left to the queue pump
- **v1.1.8 (issue #17) — series-cancel stability**: `DownloadWorker.copyToDestination` NEVER records TDLib's volatile cache path as the permanent `localPath` (a failed copy retries honestly instead); `verifyDownloadedFiles` treats any localPath inside `filesDir/tdlib` as invalid and heals it; `stopDownload` on an already-COMPLETED task is a DB no-op. Root cause fixed: canceling E3–E5 evicted E1/E2's cache-backed rows and the DB↔disk reconciliation loop then reset them to not-downloaded — "canceling E3-E5 also deleted E1 and E2"

---

## Playback Architecture

`HasikitPlayer` is a Hilt singleton wrapping Media3 ExoPlayer 1.5.1.

**v1.1.8 (issue #17) — VLC parity:** the player screen's extra sheets live in `ui/screens/player/VlcPlayerSheets.kt` — the ONE merged Audio+Subtitles sheet (VLC merged the two buttons), the Jump-to-time dialog (mm:ss / hh:mm:ss) and the Equalizer sheet (presets + per-band sliders) driven by `player/EqualizerController.kt`, which attaches `android.media.audiofx.Equalizer` to the ExoPlayer audio session and never breaks playback on unsupported sessions. The seekbar row follows VLC: LEFT clock = current position (+ buffered %), RIGHT clock = total duration, tap to flip to −time-left. While locked, a horizontal swipe anywhere unlocks (VLC's swipe-to-unlock). `util/DiagLog.kt` keeps an in-memory ring buffer of the playback pipeline's key events (HasikitPlayer → PlayerViewModel.resolvePlayUrl → TdlibStreamDataSource) which — together with the stack trace and the relevant source excerpts in `PlaybackCodeMap` — is written into the debug-report TEXT FILE (`util/FeedbackReporter.kt`) that the maintainer chat auto-attaches as a Telegram document.

```
User selects video
        ↓
PlayerScreen receives Video domain model
        ↓
HasikitPlayer.play(uri)
        ↓
If local file exists → play from file
If streamable → play from Telegram stream URL
If document-only → download required first
If gallery/external (content://, file://) → played directly, no DB writes
        ↓
Watch progress auto-saved every 5s and on exit (skipped for external_ ids)
        ↓
Resume position restored on re-open
```

Surface: TextureView via XML inflation (`player_view_texture.xml`) — eliminates black screen on first open.

Supported formats: MP4, MKV, WebM, MOV, M4V, 3GP

MediaSession active during playback for lock screen, notifications, Bluetooth, Android Auto.

### v1.1.6 player behavior (issue #12)
- **Immersive mode**: system bars hide together with the controls (`WindowInsetsControllerCompat`, swipe-reveal)
- **Lock screen**: unlock button (white / black border / grey shadow) auto-hides 2 s after locking; any tap on the locked layer toggles it back
- **Gestures**: stale-lambda fix via `rememberUpdatedState` (double-tap resume now works), hold-to-2x on BOTH sides, multi-touch guard so pinch-zoom no longer triggers brightness (black screen during scaling)
- **Progress bar**: plain Material3 slider, tap-anywhere-to-seek, stays visible while held, dual timestamps (current ➜ target) while scrubbing
- **Subtitles**: Media3's built-in subtitle view is hidden; `HasikitPlayer.cues` (CueGroup listener) feeds a Compose `SubtitleOverlay` styled by the user's SubtitleAppearance config (background/color/opacity/radius/border/shadow/text color/font scale) — the same `SubtitleSurface` widget renders the Advanced Settings live preview, so preview == playback
- **End of video**: with a queue, auto-advance on the actual end; without, playback stops with an EndedOverlay Play Again button
- **Orientation**: `PlayerOrientationGuard` keeps SENSOR_LANDSCAPE across player→player navigation — no portrait flash between videos
- **External videos**: Home's folder button (SAF picker) and ACTION_VIEW intents navigate to `player/external_<uri>`; the uri rides inside the route (URL-encoded)

---

## Telegram Architecture

TDLib is integrated via `TelegramClientService` which manages the TDLib client lifecycle.

### Authentication Flow
```
App start
    ↓
TelegramClientService initializes TDLib
    ↓
AuthorizationStateWaitPhoneNumber → AuthScreen shown
    ↓
User enters phone → OTP sent
    ↓
User enters OTP → AuthorizationStateReady
    ↓
Auto-redirect to HomeScreen
```

Session is persisted by TDLib in the app's files directory. On relaunch, if session is valid, auth is skipped.

### Source Resolution (4-step fallback)
1. `GetChat` — TDLib cache lookup
2. `GetChats` — search accessible chats
3. `CreateSupergroupChat` — force-load by supergroup ID
4. Invite link fallback — `CheckChatInviteLink` / `JoinChatByInviteLink`

Resolved chatIds are cached in memory to avoid re-resolution on every resume.

### Media Fetch
- `MessageVideo` → streamable, thumbnail available from TDLib
- `MessageDocument` (MKV, large MP4) → download required, no stream
- Title cleaning: strips resolution tags, codec names, dots/underscores → readable title
- Thumbnails fetched in background after feed loads; in-memory cache keyed by TDLib fileId

### Search
- Stage A: `SearchChatMessages` with video type filter
- Stage A2: `SearchChatMessages` with document type filter
- Stage B: full channel history scan — `SearchEngine.normalize()` + `score()` applied to file names, titles, captions

### Smart Search V4 Pipeline

```
User types query
        ↓
SearchEngine.parseIntent(query)
  → movieName, year, audioLanguage, subtitleLanguage, audioType, quality
        ↓
Stage 1: Room search on Dispatchers.IO — emitted immediately
        ↓
Stage 2: searchChannelMediaMulti(chatId, queryVariants, 100)
  → each variant sent as separate TDLib SearchChatMessages call
        ↓
Stage 3: SearchEngine.scoreVideo() on all candidates
  → score < 50 filtered, remainder sorted descending
        ↓
_searchResults emitted — UI updates
```

**SearchEngine scoring tiers:**

| Score | Match type |
|---|---|
| 100 | Exact match |
| 90 | Starts with query |
| 80 | Contains query |
| 78 | All query words found in candidate |
| 60–79 | Levenshtein fuzzy — full-string or word-level similarity ≥ 0.6 |
| < 50 | Filtered out |

---

## Continue Watching

Stores `videoId` + `position` in `watch_progress` table.

Does not store hidden downloads. Validates file existence before showing resume option. Dead entries (missing file + not streamable) are cleaned up on Home load.

---

## Thumbnail System

1. Feed loads immediately with placeholder thumbnails
2. Background coroutine fetches thumbnails from TDLib per fileId
3. In-memory `_thumbnailCache` (Map<fileId, path>) updated as thumbnails resolve
4. On cache clear: `thumbnailCacheVersion` signal incremented in `HasikitDownloadManager`; `HomeViewModel` observes and calls `invalidateAndReloadThumbnails()` — no app restart required

---

## Settings Architecture

Settings stored in DataStore (`hasikit_settings`). Shared across `SettingsViewModel` and `PlayerScreen`.

**v1.1.8 (issue #17) — Metrolist navigation structure:** the main Settings screen renders one ROW per category; every category is a dedicated Navigation Compose destination that reuses the SAME section composables (`ui/screens/settings/SettingsSubScreens.kt`) — one implementation, two layouts. New keys below.

| Key | Type | Default | Purpose |
|---|---|---|---|
| theme | String | "system" | Light / Dark / System |
| autoPlay | Boolean | true | Auto-play next video |
| resumeAfterCall | Boolean | true | Resume playback after phone call |
| pauseOnHeadphoneRemoval | Boolean | true | |
| pauseOnScreenOff | Boolean | false | |
| videoEndAction | String | "next" | "next" or "repeat" |
| wifiOnlyDownloads | Boolean | false | |
| customDownloadPath | String | "" | SAF URI for download folder |
| galleryVisible | Boolean | false | MediaScanner visibility |
| customAspectRatios | String | "" | JSON list of W:H strings |
| subtitle_show_background | Boolean | true | v1.1.6 — subtitle background on/off |
| subtitle_background_color | Long | 0xFF000000 | v1.1.6 — subtitle background color |
| subtitle_background_opacity | Float | 0.75 | v1.1.6 — background opacity |
| subtitle_corner_radius | Int | 2 | v1.1.6 — background corner radius (dp) |
| subtitle_show_border | Boolean | false | v1.1.6 — border on/off |
| subtitle_border_width | Int | 1 | v1.1.6 — border width (dp) |
| subtitle_use_shadow | Boolean | false | v1.1.6 — drop shadow instead of background |
| subtitle_text_color | Long | 0xFFFFFFFF | v1.1.6 — subtitle text color |
| subtitle_font_scale | Float | 1.0 | v1.1.6 — font size scale (0.75–2.0) |
| parallel_downloads | Boolean | false | Sequential (default) / parallel transfers |
| player_control_layout | String | default set | Which player top-bar controls are enabled |
| use_external_player | Boolean | false | v1.1.8 — videos open in the chosen external player app |
| external_player_package | String | "" | v1.1.8 — pinned external player package ("" = ask every time) |

---

## Theme System

Three modes: System / Light / Dark  
Stored in DataStore, applied at `MainActivity` level.  
Dark theme is the default design target.

---

## Storage Architecture

| Type | Location |
|---|---|
| TDLib session + files | `filesDir/tdlib/` |
| Downloaded videos | User-selected SAF folder (or app default) |
| Thumbnail cache | TDLib managed, clearable via Advanced Settings |
| ExoPlayer buffer cache | `cacheDir/exoplayer/`, clearable via Advanced Settings |
| Room database | `databases/hasikit_database` |
| DataStore | `datastore/hasikit_settings.preferences_pb` |

---

## Build Troubleshooting

### R.jar File Lock (Windows) — Root Cause

**Error:** `The process cannot access the file because it is being used by another process.`  
**File:** `app/build/intermediates/compile_and_runtime_not_namespaced_r_class_jar/debug/processDebugResources/R.jar`

**The R.jar lock is a symptom, not the root cause.**

The actual failure chain (confirmed by `.kotlin/errors/` logs):

```
Kotlin compile daemon runs out of heap
        ↓
Daemon crashes mid-compile ("Could not connect to Kotlin compile daemon" after 4 retries)
        ↓
Crashed daemon's JVM process stays alive on Windows
        ↓
Open file handles on R.jar and shrunk-classpath-snapshot.bin are not released
        ↓
Next build tries to write R.jar → "process cannot access the file"
```

**Why the Kotlin daemon crashes:**

With `-Xmx2048m` on the Gradle daemon and no explicit Kotlin daemon heap, all three JVM processes compete for memory:
- Gradle daemon (task orchestration)
- Kotlin compile daemon (Compose compiler + incremental compilation)
- KAPT worker (Hilt + Room + HiltWorker = 3 annotation processing rounds)

The Kotlin daemon defaults to 700m heap. The Compose compiler alone needs ~500m for this project. Under memory pressure it crashes, leaving handles open.

**Fixes Applied:**

| Setting | Before | After | Reason |
|---|---|---|---|
| `org.gradle.jvmargs` | `-Xmx2048m` | `-Xmx4096m -XX:MaxMetaspaceSize=1024m` | Gradle daemon no longer starves other processes |
| `kotlin.daemon.jvm.options` | unset (defaults to 700m) | `-Xmx2048m -XX:MaxMetaspaceSize=512m` | Kotlin daemon gets dedicated heap; no longer crashes mid-compile |
| `org.gradle.configuration-cache` | `true` | `false` | CC held additional file handles that compounded the lock on Windows |
| `kapt.use.worker.api` | unset | `true` | KAPT runs in isolated worker process, not competing with daemon heap |
| `kapt.incremental.apt` | unset | `false` | Prevents stale snapshot conflicts after daemon crash recovery |
| `org.gradle.daemon.idletimeout` | unset | `900000` (15 min) | Kills lingering crashed daemon processes that hold file handles |

**Recovery if it still occurs:**

Run `clean-rebuild.bat` from the project root. This stops all daemons (releasing all handles), removes build outputs, and rebuilds clean.

**Windows Defender Exclusion (strongly recommended):**  
Add to Windows Security → Virus & threat protection → Exclusions:
- `E:\trixproj\hasikit\app\build`
- `E:\trixproj\hasikit\.gradle`
- `%USERPROFILE%\.gradle\caches`

Defender scanning build outputs mid-compile is a secondary cause of daemon crashes on Windows.

---

## Architecture Decisions

### 2026-12-11 — v1.1.6: रक्षणम् consolidation, download queue healing, player pass

- **One save action**: "Add to Favorites" and "Add to Watch Later" were duplicate features — replaced by a single रक्षणम् (Save For Later) sheet action (exact title) everywhere; the Library Saved tab renders favorites ∪ watch_later as one deduped list. Room schema unchanged — old rows keep working
- **Download queue auto-advance (issue #13)**: per-video foreground notification ids stop the shared-notification teardown that killed the queued worker; a queue pump (Room observer) re-enqueues dead QUEUED rows; completion flips the SAME notification to "Downloaded: …" (Metrolist-style)
- **Player pass (issue #12)**: rememberUpdatedState in GestureLayer (fixes double-tap resume + stale callbacks), both-side hold-to-2x, multi-touch guard (pinch no longer blacks the screen), immersive system bars tied to controls visibility, unlock button 2 s auto-hide + tap toggle, plain slider with tap-to-seek + dual scrub timestamps, scrollable subtitle dropdown, end-of-video Play Again overlay, orientation guard across auto-advance, external/gallery playback via `external_<uri>` routes
- **Subtitle appearance system**: SubtitleAppearance config in DataStore → shared SubtitleSurface widget renders BOTH the settings live preview and the in-player overlay (WYSIWYG); Media3's built-in subtitle view hidden; HasikitPlayer exposes a CueGroup-driven cues StateFlow
- **Update policy re-verified**: the checker reads `releases/latest` — updates always jump straight to the newest release (1.1.6 → any later version, no intermediate hops)

### 2026-07-24 — Critical Search + Startup + Storage Fixes

- Search isolation: `OnNearBottom` prefetch suppressed when `searchQuery` is not blank — `loadMore()` no longer bleeds feed content into search results
- Fuzzy match false positives fixed: `score()` word-all-match filters candidate words shorter than 3 chars — prevents `"poshpa".contains("a")` matching unrelated titles via single-char words
- Startup skeleton during retry: `isLoading` stays `true` during 2-second cold-start retry; `isLoadingAllSources` reset before retry; skeleton visible until full feed ready
- View Info dialog: replaced toast with `AlertDialog` showing full video metadata (Title, Channel, Size, Duration, Streamable, Downloaded, Local Path, Telegram Link)
- Download Location dependency: picker disabled when Show In Gallery is OFF; explanation text shown
- `deleteFilesOnDelete` flag added to `HasikitDownloadManager` (default true); synced from `SettingsViewModel` via DataStore key `delete_files_on_delete`
- Trash system: `trashDir()` returns `<Movies parent>/.trash/`; `deleteDownload()` moves files there when flag is OFF; `restoreFromTrash(title)` called by `startDownload()` before enqueuing WorkManager job
- `deleteFilesOnDelete` setting added to Downloads section in `SettingsScreen`

### 2026-07-24 — Core Bug Fix Pass

- Home feed startup undercount fixed: `loadAllSources(isStartup)` detects TDLib cold-start returning < PAGE_SIZE videos and retries after 2s; `startupRetryScheduled` flag prevents duplicate retries
- `telegramLink` field added to `Video` domain model — computed from `channelId` + `messageId` as `https://t.me/c/{positiveChannelId}/{messageId}`
- Share reworked: `FileProvider` shares actual video file when downloaded; Telegram link fallback; title+channel text fallback
- `FileProvider` declared in `AndroidManifest.xml`; `file_provider_paths.xml` created in `res/xml/`
- Library Favorites/Watch Later/History tabs: Play, Share, Remove actions added; History sorted newest-first
- Long-press menu standardized: Play added at top; Copy Telegram Link added

### 2026-07-21 — Smart Search V4

- `SearchEngine` added as pure Kotlin object in `search/` — no Android dependencies, fully unit-testable
- `parseIntent()` extracts structured fields (movie name, year, audio language, subtitle language, audio type, quality) from raw query
- `toTelegramQueryVariants()` expands intent into multiple Telegram queries for broader coverage
- `normalize()` strips codecs, resolution tags, language tokens for fuzzy file-name matching
- Levenshtein edit distance with O(n) space (rolling array) — early-exit removed (it broke multi-word title matching)
- `stringSimilarity()` private helper wraps levenshtein as 0.0–1.0 ratio
- Repeated-letter collapsing in `normalize()`: runs of 2+ identical letters collapsed to 1 (baahubali→bahubali, pushpaa→pushpa, kantaraa→kantara)
- Word-level fuzzy scoring: query words matched against individual candidate words at threshold 0.6 (fixes "poshpa" matching "Pushpa The Rise")
- Scoring tiers: exact (100), startsWith (90), contains (80), word-all-match (78), fuzzy 60–79, filtered below 50
- `HomeViewModel.searchTelegram` wired to 3-stage pipeline: Room → Telegram multi-query → rank
- Search intent chips added to HomeScreen — rendered from `searchIntent` StateFlow when query has structured fields
- `searchIntent` StateFlow exposed from `HomeViewModel` for UI consumption

### 2026-07-21 — Stability Fix Pass

- Search: 300ms debounce + Job cancellation added to `HomeViewModel.searchTelegram`; Room and Telegram search moved to `Dispatchers.IO`
- Long-press context menu added to `HorizontalVideoCard` via `combinedClickable`; wired to `addFavorite`, `removeFavorite`, `addWatchLater`, `removeWatchLater` in `HomeViewModel`
- `StorageManagementScreen` created at `Screen.StorageManagement` route; entry point added to `AdvancedSettingsScreen`
- Black screen fix: `playerInitialized` flag triggers null-then-re-attach of player to `PlayerView` after `initialize()` completes
- Login flash fix: `AuthState.Loading` spinner in `AuthScreen` prevents login form from showing during session restore; `NavGraph` only navigates on `Authenticated`
- `[AUTH_RESTORE]` debug logs added to `TelegramAuthRepositoryImpl.restoreSession`
- `[SEARCH]` timing and cancellation logs added to `HomeViewModel.searchTelegram`
- `favoriteIds` and `watchLaterIds` StateFlows added to `HomeViewModel` for per-video menu state

### 2025-07-xx — Initial Architecture

- Clean Architecture with Presentation / Domain / Data layers
- Hilt for DI throughout — ViewModels, Repositories, DownloadManager, Player
- Room with 6 tables: videos, downloads, watch_progress, favorites, watch_later, watch_history
- WorkManager for background downloads (survives app kill and reboot)
- TDLib bundled as local AAR (`app/libs/tdlib.aar`) with native libs in `app/jniLibs/`
- Media3 ExoPlayer singleton (`HasikitPlayer`) — survives screen navigation
- TextureView surface via XML inflation — fixes black screen on first open
- DataStore for settings — replaces SharedPreferences
- Navigation Compose with typed `Screen` sealed class
- `ALLOW_USER_SOURCES` build config flag — controls user source management per build
- No traditional backend server — Telegram is the content delivery layer
- No hidden video cache — only explicit user downloads tracked in Room
- Continue Watching tracks positions only, not hidden downloads
- Thumbnail cache invalidation via signal pattern — no app restart required
- Seek deferred when player is in BUFFERING/IDLE state — queued until STATE_READY
- Volume gesture uses delta from gesture-start base — prevents aggressive accumulation
- Axis lock after 20px threshold — prevents diagonal gesture conflicts
