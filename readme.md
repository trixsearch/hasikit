# Hasikit

> **Open-source Android OTT streaming platform powered by Telegram.**

**Developer:** [@trixsearch](https://github.com/trixsearch)  
**GitHub:** [github.com/trixsearch/hasikit](https://github.com/trixsearch/hasikit)  
**Website:** [trixsearch.github.io](https://trixsearch.github.io)

---

## What is Hasikit?

Hasikit turns Telegram channels and groups into a full-featured streaming platform. Instead of expensive cloud infrastructure, it uses Telegram as the content delivery layer while providing a Netflix-inspired browsing experience and a VLC-level media player on Android.

**Browse like Netflix. Stream from Telegram. Play like VLC.**

---

## Why Hasikit?

- No server costs — Telegram is the backend
- Works with public and private channels you already have access to
- Full offline support — download once, watch anywhere
- Advanced player with gesture controls, subtitle support, multi-audio, and PiP
- Clean Architecture with a maintainable, contributor-friendly codebase

---

## Screenshots

> *Screenshots coming soon.*

---

## Project Status

| Feature | Status |
|---|---|
| Telegram Authentication | ✅ Done |
| OTT Feed with Infinite Scroll | ✅ Done |
| Telegram Search (TDLib) | ✅ Done |
| Advanced Media Player | ✅ Done |
| Gesture Controls | ✅ Done |
| Downloads (WorkManager) | ✅ Done |
| Offline Playback | ✅ Done |
| Continue Watching | ✅ Done |
| Library (रक्षणम् Saved, History, Downloads) | ✅ Done |
| Picture-in-Picture | ✅ Done |
| Theme System (Light / Dark / System) | ✅ Done |
| Subtitle Customization (background, radius, border, shadow, color, size) | ✅ Done |
| Play Device/Gallery Videos in Player | ✅ Done |
| Sequential Download Queue with Auto-Advance | ✅ Done |
| Download-state self-healing (DB ↔ disk reconciliation) | ✅ Done |
| Local device video import (VLC-style references) | ✅ Done |
| Per-video random dynamic theming (Metrolist-style) | ✅ Done |
| In-app feedback with debug report via maintainer chat | ✅ Done |
| Updates section with changelog | ✅ Done |
| Firebase Remote Config (Updates) | 🔜 Planned |
| Chromecast | 🔜 Planned |

---

## Features

### Authentication
- Telegram phone number login with OTP verification
- Session restore on app relaunch via TDLib
- Force session reset for login loop recovery
- Logout with confirmation dialog

### Home Feed
- Netflix-style layout: Continue Watching, Recently Added, Downloads, All Videos
- Infinite scroll with prefetch (loads next page when 10 items remain)
- Pull-to-refresh
- Channel filter chips when multiple sources are active
- Auto-refresh every 60 seconds without disturbing scroll position
- Skeleton loader on first load — no blank screen flash
- Duplicate deduplication by fileId and title+size key

### Telegram Sources
- Official sources always active
- User-added sources: channels, groups, supergroups
- Add by @username, numeric chatId, or invite link
- Import from Telegram: multi-select from your joined channels/groups with search filter
- 4-step source resolution fallback (GetChat → GetChats → CreateSupergroupChat → InviteLink)
- Resolved chatIds cached in memory to avoid re-resolution on every resume
- Feature flag `ALLOW_USER_SOURCES` to control user source management per build

### Search
- Telegram-native search via TDLib `SearchChatMessages` across all resolved sources
- Searches video-type messages (caption + text) and document-type messages (MKV/large files)
- Full channel history scan as fallback for file name and caption matching
- "Searching Telegram…" spinner during active search
- Streamable-only click gating: rows without streaming capacity show a hint instead of opening a player that can never start, and the download button stays the way in
- Search results are SAVED: the SearchViewModel is NavGraph-scoped, and the merged results are cached in the HomeViewModel session catalog — returning from the player (or switching tabs) restores the exact result list
- Search-only results now actually play: the player resolves videoIds against the session catalog (feed + search overlay), so Telegram-search hits carry their real Telegram file id
- Clear search restores full feed

### Media Player
- Media3 ExoPlayer 1.5.1 singleton — survives screen navigation
- TextureView surface (XML-inflated) — eliminates black screen on first open
- MediaSession for lock screen controls, notifications, Bluetooth, Android Auto
- Playback speeds: 0.25x, 0.5x, 0.75x, 1x, 1.25x, 1.5x, 1.75x, 2x, 2.5x, 3x
- Repeat mode: Off / Repeat One
- Audio track selection (multi-track videos)
- Subtitle track selection (embedded) + external subtitle loading (.srt, .ass, .vtt, .sub)
- Subtitle appearance fully customizable (Advanced Settings → Subtitle Appearance): background on/off with color + opacity, corner radius, border + width, drop shadow instead of background, text color, font scale — with a real-time live preview; cues render through a Compose overlay shared with the preview
- Aspect ratio cycling: Fit, Fill, Stretch, 16:9, 4:3, Zoom
- Pinch-to-zoom (0.5x–3x) with Reset Zoom — zoom no longer trips the brightness gesture (multi-touch guard keeps the screen lit while scaling)
- Portrait / Landscape toggle independent of system setting
- Picture-in-Picture with correct video aspect ratio
- Watch progress auto-saved every 5 seconds and on exit
- Resume from last position on re-open
- Immersive full screen: when player controls hide, the status bar and navigation bar hide with them (time/battery disappear); swiping reveals them transiently
- Progress bar: simple (non-wavy) slider, tap anywhere to jump straight to that position, controls stay visible while held, and scrubbing shows BOTH timestamps (current ➜ target)
- End of video: plays the next video automatically; with no queue left, playback stops with a Play Again button (no silent auto-restart)
- Gallery/device playback: any video on the phone plays in the Hasikit player — imported from Library → Local (files, a folder, or the whole phone via MediaStore; also handles ACTION_VIEW intents from other apps)
- "Open in (other app)": the last action of the long-press video menu hands the file to an external player (VLC, MX Player…) via FileProvider / the Telegram link
- Playback errors: Retry + Send Feedback + Open in — Send Feedback composes a full debug report (app version, device, Android, error code/HTTP, video context) and routes it pre-filled into the maintainer chat
- Matroska/MKV streaming hardened: tail-clamped TDLib download windows (the Cues index at the file end is readable), read-ahead at the prefix edge (no window resets that discarded buffered bytes), and 40–45 s byte patience — fixes the error-code-2000 (IO_UNSPECIFIED) failures on MKV seeks
- यादृच्छिक (Random) theme mode: every video that opens rolls a hash-stable random accent — Metrolist-style per-video dynamic theming
- Screen orientation stays locked across auto-advance — no portrait flash between videos
- Auto-download streamable videos in background when playback begins

### Gesture Controls
- **Horizontal swipe:** seek timeline (120s range per full screen width) with seek preview overlay
- **Left vertical swipe:** screen brightness (1–100%) — single-finger only; a second finger cancels the axis (pinch-zoom stays visible)
- **Right vertical swipe:** volume (0–200%; 0–100% system, 101–200% ExoPlayer software amplification)
- **Double tap left (0–40%):** seek backward 10s (stackable)
- **Double tap right (60–100%):** seek forward 10s (stackable)
- **Double tap center (40–60%):** toggle play/pause (works BOTH directions — pause then resume)
- **Long press (either side):** activate 2x speed; release restores previous speed
- **Pinch:** zoom video scale
- Axis lock after 20px movement threshold; multi-touch aborts axis lock for clean pinch-zoom

### Player Controls
- Top bar: Back, Title (marquee), Aspect Ratio, Speed, Audio Track, Subtitles, Rotate, PiP
- Center: Rewind 10s, Play/Pause/Replay, Forward 10s
- Bottom: Seek bar with time labels, Repeat, Reset Zoom, Lock
- Feedback pills for seek time, volume %, brightness %, speed, aspect ratio
- Safe area insets — icons clear punch hole and notch

### Player Lock
- Lock button disables all gestures and controls
- Unlock button (white with black border + grey shadow) hides itself automatically 2 s after locking
- While locked, a single tap anywhere toggles the unlock button's visibility (2 s timer restarts on re-show)
- Unlock button is always clickable whenever visible

### Audio
- System volume (0–100%) via gesture and AudioManager
- Software amplification (101–200%) via ExoPlayer volume gain
- Audio focus management (request on enter, abandon on exit)
- Pause on phone call (TelephonyCallback API 31+, BroadcastReceiver API 26–30)
- Resume after call (configurable)
- Pause on headphone removal
- Pause when screen turns off (configurable)
- Mute Audio option in audio track menu

### Downloads
- Background downloads via WorkManager — survives app kill and device reboot
- Sequential queue by default: one file at a time with full bandwidth; when one finishes the next starts automatically
- Queue pump: a downloads-table observer re-enqueues any QUEUED row whose worker died (process death, service kill) — the "next download never started" bug is fixed
- Per-video notifications: each transfer owns its notification slot with live progress and Pause/Stop actions; on completion the SAME notification flips to "Downloaded: …" (Metrolist-style)
- Parallel mode available in Advanced Settings (all queued files at once, shared bandwidth)
- Progress tracking reported to Room DB every poll cycle
- Pause, Resume, Retry, Delete per download
- Stall detection: marks FAILED after 5 consecutive inactive polls
- Exponential backoff retry (30s base)
- Download path always read at enqueue time (not cached)
- Configurable download location via SAF folder picker
- Download-state self-healing (v1.1.7): COMPLETED rows whose file no longer exists on disk (deleted externally, cleared by Storage Management, TDLib cache eviction) are automatically reset to not-downloaded — the DB is reconciled against the real filesystem on every table change, on startup and on demand after cache clears, so re-download always works
- Stable queue order: rows carry a `queuedAt` timestamp and the Library download list sorts by it — items keep their place while downloading and the app knows which file was selected first (jarvis2f/telegram-files + Metrolist queue patterns)
- State-aware notification buttons: a notification that outlived its worker (ghost "downloading" card) just dismisses instead of pretending to pause/stop a dead transfer; the completed card posts on its own notification id so the FGS teardown can never resurrect the progress card

### Library
- **Downloads tab:** active downloads (stable selection order — rows never reshuffle while progressing) + downloaded videos with search, sort, bulk select
  - Sort chips row under the tab row (Series / Name / Newest / Size / Duration / Channel — Metrolist-style sorting tabs) + the full sort menu on the toolbar
  - List ↔ gallery view toggle with a smooth fade+scale AnimatedContent transition
  - Bulk select: long-press, select all, delete selected, pause/resume selected
- **Saved tab (रक्षणम् / Save For Later):** ONE merged list — the old "Favorites" and "Watch Later" sections were merged into a single रक्षणम् (Save For Later) action everywhere (long-press sheet on Home and Library); legacy rows from both tables appear and dedupe
- **History tab:** context-aware rows joined with the full video record — Play only when the file is on the device, otherwise a Download (re-fetch) action; Share offers the actual FILE (only when present) or the Telegram link, plus Copy link; long-press multi-select for bulk sharing (files via ACTION_SEND_MULTIPLE + links in text); sorting (newest/oldest/name)
- **Local tab (v1.1.7):** VLC-style device video import — Import files (SAF multi-picker), Import folder (walked tree), or Import all device videos (MediaStore, permission-gated). Reference URIs only, nothing is copied; every imported video plays through the same player via the external_ route
- Empty state shown per tab

### Settings
- Searchable settings with keyword filtering
- Account: Telegram profile, phone number, username, profile photo
- Telegram Sources management
- Player: auto-play, resume after calls, pause on headphone removal, screen-off behavior, video end action
- Downloads: Wi-Fi only toggle, download location, delete behaviour
- Appearance: System / Light / Dark theme, Expressive/Glass style, 9 accent tints + यादृच्छिक (Random) per-video dynamic theming
- Language screen (10 languages, Hindi default)
- Storage (first-level, Metrolist structure): stats, save-to-gallery toggle (moved here from Downloads), one entry to Storage Management
- Updates (Metrolist-style): current version, Check for Updates (explicit tap), What's new (changelog from the latest release notes) — no nightly-builds row (Hasikit has none)
- Advanced Settings: parallel downloads, custom aspect ratios, player control layout, subtitle appearance editor (live preview)
- About: version, developer, GitHub, website, Telegram links
- Sign Out with confirmation
- Simplified structure: no two similar settings anywhere (gallery toggle lives only in Storage; Storage Management only in Storage; the update check only in Updates)

### In-App Updates
- Checks the GitHub `releases/latest` feed — the updater ALWAYS offers the newest release directly: a user on 1.1.6 when 1.2.0 is out jumps straight to 1.2.0, never forced through intermediate versions
- Soft prompt for minor bumps (dismissible), forced dialog for major version changes
- Throttled checks: every 2 hours while the app is alive (≈12 checks a day), on day change, on cold start, and on every explicit tap
- Stable upload keystore — every release is signed with the SAME key so updates install directly over the previous version

### Thumbnail System
- Thumbnails fetched from TDLib in background after feed loads
- In-memory cache keyed by TDLib fileId
- Cache invalidation signal — thumbnails reload without app restart after clearing

---

## Architecture

Hasikit follows Clean Architecture with a strict separation of concerns:

```
Presentation Layer    →  Jetpack Compose UI, ViewModels, Navigation Compose
Domain Layer          →  Repository interfaces, domain models
Data Layer            →  Room, TDLib, WorkManager, DataStore
```

Key architectural decisions:

- **Repository Pattern** — all data access goes through domain repository interfaces
- **Hilt DI** — ViewModels, Repositories, DownloadManager, and Player are all injected
- **WorkManager Downloads** — download workers survive app kills and device reboots
- **TDLib Integration Layer** — auth, channel loading, media fetch, and file download are isolated in `telegram/`
- **Media3 Singleton Player** — `HasikitPlayer` is a Hilt singleton that survives screen navigation
- **DataStore Preferences** — settings stored in `hasikit_settings` DataStore, shared across ViewModels
- **Room Database** — 7 tables covering all persistent state (see below)
- **Self-healing download manager** — the manager owns a continuous DB ↔ disk reconciliation loop (phantom "already downloaded" rows heal automatically)
- **RandomThemeBus** — a StateFlow the whole app theme follows in Random accent mode; every video start rolls a hash-stable accent

### Room Database

| Table | Purpose |
|---|---|
| `videos` | All video metadata (title, fileId, localPath, isDownloaded, etc.) |
| `downloads` | Download tasks (state, progress, localPath, `queuedAt` selection order — v1.1.7) |
| `watch_progress` | Last position + duration per video |
| `favorites` | Legacy save rows (v1.1.6: read into the merged रक्षणम् list) |
| `watch_later` | रक्षणम् (Save For Later) rows — the single save action writes here |
| `watch_history` | Full viewing history |
| `local_videos` | v1.1.7: imported device videos — reference URIs (VLC model), never copied |

---

## Tech Stack

| Technology | Version | Purpose |
|---|---|---|
| Kotlin | 2.1.21 | Primary language |
| Jetpack Compose + Material 3 | BOM 2025.02.00 | UI |
| TDLib (libtdjni.so) | bundled | Telegram integration |
| Media3 ExoPlayer | 1.5.1 | Video playback |
| Hilt | 2.57.1 | Dependency injection |
| Room | 2.8.4 | Local database |
| DataStore Preferences | 1.1.1 | Settings persistence |
| WorkManager | 2.10.1 | Background downloads |
| Coil | 2.7.0 | Image loading |
| Kotlin Coroutines | 1.10.1 | Async operations |
| Navigation Compose | 2.8.8 | In-app navigation |
| Firebase Remote Config | 33.10.0 | Updates (planned) |

**Min SDK:** 26 (Android 8.0) | **Target SDK:** 35 | **Compile SDK:** 35

---

## Project Structure

```
app/src/main/java/com/trixsearch/hasikit/
│
├── data/
│   ├── local/
│   │   ├── dao/          # Room DAOs
│   │   ├── entities/     # Room entities (Video, Download, WatchProgress, Favorite, WatchLater, WatchHistory)
│   │   └── HasikitDatabase.kt
│   └── repository/       # Repository implementations
│
├── domain/
│   ├── model/            # Domain models (Video, DownloadTask, WatchProgress)
│   └── repository/       # Repository interfaces (VideoRepository, TelegramRepository)
│
├── telegram/
│   ├── config/           # TelegramSourceConfig — source definitions and feature flags
│   ├── data/
│   │   ├── repository/   # TelegramAuthRepositoryImpl, TelegramChannelRepositoryImpl, TelegramMediaRepositoryImpl
│   │   └── session/      # TelegramSessionManager
│   ├── domain/
│   │   ├── model/        # TelegramMedia, TelegramMediaItem, TelegramModels
│   │   └── repository/   # TelegramAuthRepository, TelegramChannelRepository, TelegramMediaRepository
│   └── service/          # TelegramClientService — TDLib lifecycle management
│
├── player/
│   └── HasikitPlayer.kt  # Media3 ExoPlayer singleton with all playback logic
│
├── download/
│   ├── DownloadActionReceiver.kt   # Notification pause/resume/stop actions (per-video ids)
│   ├── DownloadGate.kt             # Sequential queue mutex (parallel mode via settings)
│   ├── DownloadWorker.kt           # WorkManager worker, per-video notifications + queue pump friendly
│   └── HasikitDownloadManager.kt   # Download orchestration, queue pump, state management
│
├── ui/
│   ├── components/       # FastScroller, ShimmerComponents, WavySlider, WavyProgress
│   ├── navigation/       # NavGraph, Screen sealed class
│   ├── screens/
│   │   ├── auth/         # AuthScreen, AuthViewModel
│   │   ├── chat/         # MaintainerChatScreen
│   │   ├── home/         # HomeScreen, HomeViewModel, VideoCardMenu (रक्षणम् sheet)
│   │   ├── library/      # LibraryScreen (Downloads / रक्षणम् Saved / History)
│   │   ├── player/       # PlayerScreen, GestureLayer, PlayerControls, SeekOverlay, SubtitleOverlay
│   │   ├── request/      # RequestContentScreen
│   │   ├── search/       # SearchScreen
│   │   └── settings/     # SettingsScreen, AdvancedSettingsScreen, SubtitleAppearanceScreen, LanguageScreen
│   └── theme/            # Color, Theme, Type
│
├── update/               # AppUpdateChecker (releases/latest), UpdateApkManager, UpdateDialog
│
├── di/
│   ├── telegram/         # TelegramModule
│   ├── DatabaseModule.kt
│   └── RepositoryModule.kt
│
├── util/
│   ├── LanguageManager.kt
│   └── SampleData.kt
│
├── HasikitApp.kt         # Application class, Hilt entry point
└── MainActivity.kt
```

---

## Documentation

- [Architecture Guide](architecture.md) — detailed project architecture, folder structure, data flow, database design, architectural decisions, and implementation details. This is the primary technical reference for contributors.
- [Features & Changelog](features.md) — complete feature list, bug fix history, implementation details, debug log reference, and project evolution. Tracks all implemented functionality and historical changes.

---

## Installation

### Prerequisites

- Android Studio Meerkat or newer
- JDK 21
- A Telegram API ID and API Hash from [my.telegram.org](https://my.telegram.org)

### Setup

1. Clone the repository:
   ```bash
   git clone https://github.com/trixsearch/hasikit.git
   cd hasikit
   ```

2. Copy the example properties file:
   ```bash
   cp example.local.properties local.properties
   ```

3. Fill in `local.properties`:
   ```properties
   TELEGRAM_API_ID=your_api_id
   TELEGRAM_API_HASH=your_api_hash
   TELEGRAM_SOURCE_CHANNEL=@your_channel
   ALLOW_USER_SOURCES=true
   ```

4. Open the project in Android Studio and sync Gradle.

5. Build and run on a device or emulator (API 26+).

---

## Build Instructions

```bash
# Debug build
./gradlew assembleDebug

# Release build
./gradlew assembleRelease
```

The TDLib native library (`libtdjni.so`) is bundled in `app/jniLibs/` for all supported ABIs: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`.

---

## Telegram Setup

Hasikit requires a Telegram API application:

1. Go to [my.telegram.org](https://my.telegram.org) and log in
2. Navigate to **API development tools**
3. Create a new application
4. Copy the **App api_id** and **App api_hash** into `local.properties`
5. Set `TELEGRAM_SOURCE_CHANNEL` to the @username or chatId of your content channel

To control whether users can add their own sources, set `ALLOW_USER_SOURCES=true` or `false` in `local.properties`.

---

## Roadmap

### Completed
- ✅ Telegram Login + Session Restore
- ✅ OTT Feed with Infinite Scroll
- ✅ Telegram-native Search (TDLib)
- ✅ Advanced Media Player (ExoPlayer Media3)
- ✅ Full Gesture Controls (both-side 2x speed, tap-to-seek)
- ✅ Downloads with WorkManager (auto-advancing queue)
- ✅ Offline Playback
- ✅ Continue Watching
- ✅ Library (रक्षणम् Save For Later, History)
- ✅ Picture-in-Picture
- ✅ Theme System
- ✅ Settings with DataStore
- ✅ Subtitle Appearance Customization (live preview)
- ✅ Gallery / external video playback

### Planned
- 🔜 Chromecast support
- 🔜 Custom subtitle font import (.ttf)
- 🔜 Equalizer / bass enhancement / audio presets
- 🔜 Firebase Remote Config (version checking, force updates)
- 🔜 Smart recommendations
- 🔜 Adaptive streaming quality selection
- 🔜 Desktop / Linux / Web support

---

## Contributing

Contributions are welcome.

Before contributing, read:

- [Architecture Guide](architecture.md) — understand the project structure and patterns
- [Features & Changelog](features.md) — understand what is implemented and what is planned

When contributing:

1. Fork the repository
2. Create a feature branch
3. Make your changes
4. Update `features.md` and `architecture.md` to reflect your changes
5. Submit a pull request

Documentation updates are required as part of every contribution. A task is not complete until both `features.md` and `architecture.md` are updated.

---

## License

This project is open source. License details to be added.

---

*Built by [@trixsearch](https://github.com/trixsearch)*
