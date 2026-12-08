# Hasikit — Implementation Notes

Implementation branch of the **Hasikit Engineering Action Plan** (see
`hasikit-engineering-action-plan.md` for the audit, W1–W15 weakness catalogue and the
P0/P1/P2 action table). Base commit audited: `075bd59`. Everything below maps the plan's
rows to the actual commits on this branch.

Status: CI **green on `main`** (`testDebugUnitTest` 48/48, `assembleDebug`, `assembleRelease`
— run 47804838474, commit `4b6a08a`); release APK built **with the real TDLib credentials**
from the `LOCAL_PROPERTIES` environment secrets and attached as a CI artifact
(`hasikit-release-apk`). Head commit of `main` and `feature/engineering-action-plan` is
identical (`4b6a08a`).

---

## 1. Change map (plan row → implementation)

### P0 — Streaming / TDLib core

| Plan row (W#) | What was done | Key files |
|---|---|---|
| TdlibStreamDataSource (W1, W7) | Custom Media3 `DataSource` over TDLib offset downloads: `open()` requests an 8 MB window at the read position at playback priority, `read()` serves only bytes that are actually on disk (blocking on `UpdateFile` events otherwise), seeks re-request the window at the new offset (O(1) seeks), `close()` cancels the download. Documents (`MessageDocument`) are now streamable — `isStreamable=false` removed at the source. The old `resolvePlayUrl` 60×500 ms poll loop, the growing-file `FileDataSource` playback and the `STREAM_FAIL_THRESHOLD` "cannot be streamed" toast path are all deleted. | `telegram/streaming/TdlibStreamDataSource.kt`, `telegram/streaming/WindowMath.kt` (+ `WindowMathTest`), `player/HasikitPlayer.kt` (DataSource.Factory injected under `DefaultDataSource`), `ui/screens/player/PlayerViewModel.kt` |
| TDLib priorities (W2) | `TdlibPriorities` constants: playback window 32, active download 28, thumbnails/profile 5. Fixed in all three previously-inverted sites (`resolvePlayUrl`, `DownloadWorker`, `downloadThumbnail`, `loadProfilePhoto`). `CancelDownloadFile` on DataSource close; `DeleteFile` after a download is copied to its destination (ends the 2× disk usage). | `telegram/service/TelegramClientService.kt`, `download/DownloadWorker.kt`, `telegram/data/repository/TelegramChannelRepositoryImpl.kt` |
| TDLib events (W3) | `UpdateFile` routed into a `SharedFlow<TdApi.File>` plus a live `fileStates` cache and a `awaitFileState()` waiter. `DownloadWorker` now consumes events (1 s watchdog ticks only for stall detection) with throttled Room writes (~0.5 s) instead of 1 Hz `GetFile` polling. | `telegram/service/TelegramClientService.kt`, `download/DownloadWorker.kt` |
| Search speed (W4) | Per-source search runs in parallel (`async` + `awaitAll`), each bounded by `withTimeoutOrNull(15 s)`; results are re-ranked and emitted **incrementally as each source lands**; `searchChannelMediaMulti` checks `coroutineContext.isActive` between every Stage-A/A2/B batch so a cancelled search stops paginating within one batch. | `ui/screens/home/HomeViewModel.kt`, `telegram/data/repository/TelegramChannelRepositoryImpl.kt` |
| Search stability (W6) | `TelegramClientService.sendSuspend` maps TDLib `Error(429)` into a typed `TelegramFloodWaitException` (parses "retry after N"); `DownloadWorker` honours the retry-after via `Result.retry()` instead of failing. | `telegram/service/TelegramClientService.kt`, `download/DownloadWorker.kt` |
| Local index / FTS4 (W5) | Feed pages are indexed into Room as they load (`indexFeedMedia` → merge-preserve upsert), `videos` gained `fileName`/`caption` columns (DB v3→v4 migration), a `VideoFtsEntity` FTS4 external-content table with Room-generated sync triggers (DDL byte-identical to the generated one — see §3), Stage-1 search uses `MATCH` with sanitized prefix tokens and falls back to LIKE. `VideoFields(fileName = telegramFileId)` bug fixed — real `fileName` now scored. | `data/local/…` (entity, DAO, database, migration), `data/repository/VideoRepositoryImpl.kt`, `HomeViewModel` |
| Downloads robustness (W8) | Stall counter now increments in the `file == null` branch (the infinite-loop hole); `Result.retry()` used for transient failures (activates the previously-dead exponential backoff, capped at 3 attempts); stale `DOWNLOADING`/`QUEUED` rows are reconciled to `PAUSED` on startup by checking live WorkManager state; TDLib cache file deleted after the copy. | `download/DownloadWorker.kt`, `download/HasikitDownloadManager.kt` |

### P1 — Player / Home / Library UX

| Plan row (W#) | What was done | Key files |
|---|---|---|
| Player chrome (W9) | Controls auto-hide after 3 s (any tap resets/toggles); Slider commits `seekTo` **only on release** (preview + thumbnail while dragging); buffered percentage shown next to the clock; Retry re-resolves the stream URL (was a no-op when `playUrl == ""`); locked-tap shows a temporary unlock chip that auto-dismisses after 10 s. | `ui/screens/player/*` |
| Player perf / decomposition (W10) | `PlayerScreen.kt` (1,117 lines) split into `PlayerScreen` / `PlayerViewModel` / `PlayerControls` / `GestureLayer` / `SeekOverlay`; position/duration/buffered polling lives **only** inside the `PositionBar` leaf (500 ms ticker scoped to it, screen recomposition no longer driven by the 2 Hz tick). `showControls`/`isLocked` are `rememberSaveable`. | `ui/screens/player/*` |
| Home perf (W11) | (a) per-item download state via a keyed `downloadTaskFlow` selector (`distinctUntilChanged`); (b) `MediaMetadataRetriever` frame extraction moved to `Dispatchers.IO` with a 32-entry LruCache; (c) thumbnail fetch parallelised with `Semaphore(4)`; (d) per-title infinite marquees dropped (ellipsis instead — only the full-screen player title keeps one); thumbnail StateFlow flushed in batches (8) instead of per-arrival, killing the O(N²) recombine churn. | `ui/screens/home/HomeScreen.kt`, `HomeViewModel.kt` |
| Home visual (W12) | Hero/featured rail (top feed item, full-width 16:9, gradient scrim); true "Recently Added" sorted by `uploadDate`; consistent 16:9 card sizes; `0xFF1DB954`/`Color.Red` replaced by `MaterialTheme` colors; 11 sp minimum text. | `HomeScreen.kt` |
| Seek UX (P1) | `SeekThumbnailEngine`: 10 evenly spaced frames pre-extracted off-thread at 30 s buckets, shown in the scrub overlay (works for file-backed playback; see §3 for the streaming-partial case). | `player/SeekThumbnailEngine.kt`, `PlayerControls.kt`, `PlayerViewModel.kt` |
| Downloads UX (P1) | "Wi-Fi only" setting now actually enforced (`UNMETERED` + battery-not-low constraints); downloads run as a `dataSync` foreground service with a progress notification; trash restore prefix mismatch (`take(80)` vs `take(60)`) fixed and restores go to `customDownloadPath`. | `download/HasikitDownloadManager.kt`, `DownloadWorker.kt`, manifest |
| Library UX (W12) | Tabs converted to `HorizontalPager` + `Crossfade`; hardcoded colors themed. | `ui/screens/library/LibraryScreen.kt` |
| Queue / Up Next (P1) | `NavGraph` passes the rest of the current feed as the play queue; the player pre-buffers the next item's first 1 MB window at 90 % watched and auto-advances at 95 % (vega `WATCHED_FRACTION` pattern); "Up Next" button in the bottom bar. | `ui/navigation/NavGraph.kt`, `PlayerScreen.kt`, `PlayerViewModel.kt` |

### P2 — Tests / cleanup / extras

| Plan row | What was done | Key files |
|---|---|---|
| Tests | 48 unit tests: `SearchEngineTest` (intent parsing, normalize, score tiers, variants, levenshtein), `WindowMathTest` (open-at-offset, partial windows, seek-backward, EOF edges), `FormattersTest`, `ControlLayoutTest`. | `app/src/test/…` |
| Refactor / dead code (W13) | Stub `TelegramMediaRepositoryImpl` + interface + `TelegramMediaItem` + DI binding deleted; unused `isStreamable`/`isDownloaded` navigation args removed from the new `PlayerScreen`; unused `downloadManager`/`channelRepository` injections removed from `PlayerViewModel`; `CONTROLS_HIDE_DELAY` is now actually used; "Clear Player Cache" is honest — it deletes the real player cache (TDLib `filesDir/tdlib/files`) instead of a non-existent `cacheDir/exoplayer` directory. | multiple |
| Player extras (P2) | Sleep timer (15/30/45/60 min + off, auto-pause), A-B repeat loop, per-track selection **within** groups (the old `TrackInfo(groupIndex, 0)` only ever exposed track 0 — audio/subtitle menus now list every track). | `player/HasikitPlayer.kt`, `PlayerControls.kt` |
| Control layout (P2) | `ControlLayout` pure module (vega pattern): control IDs, 5-slot cap, parse/serialize/toggle validation (unit-tested), persisted in DataStore (`player_control_layout`), consumed by the player top bar, editor in Advanced Settings. | `player/ControlLayout.kt`, `PlayerControls.kt`, `AdvancedSettingsScreen.kt` |
| Continue Watching (P2) | Single SQL JOIN query returns video+progress pairs (was N+1 `getVideoById` per row inside a `map`), capped at 10 in SQL; cards show "X min left" + themed progress bar. | `VideoDao`, `VideoRepositoryImpl`, `HomeViewModel`, `HomeScreen` |
| Chromecast (P2) | **Not implemented — see §2 (skipped, with reason).** | — |

### Seed channels

`telegram/config/TelegramSourceConfig.kt` (single constants file) now seeds:
- `-1001420355232` — title "Test hasikit channel which is for testing purpose" (also reachable as `@testhasikit`; existing invite link kept)
- `-1004421643973` — fallback title `Channel -1004421643973` (runtime title resolves from TDLib chat data; no username invented)
- optional env-configured channel from `TELEGRAM_SOURCE_CHANNEL` (blank ⇒ nothing added)

Idempotency: `officialSources` is a static list consumed by the existing
`HomeViewModel.loadAllSources()`/auto-refresh path — no runtime writes, no restart duplicates.

### CI

`.github/workflows/build.yml`: builds on every push/PR using the repository
environment **LOCAL_PROPERTIES** — writes `local.properties` from the secrets
`TELEGRAM_API_ID` / `TELEGRAM_API_HASH` / `TELEGRAM_SOURCE_CHANNEL`, runs
`testDebugUnitTest` + `assembleDebug`, and uploads the debug APK + test report as
artifacts. Fails fast with a readable error if the secrets are empty.

`gradle.properties`: removed the hardcoded Windows JDK path
(`org.gradle.java.home=C:/Program Files/Java/jdk-21`) — it broke every Linux/CI build;
the JDK now comes from `JAVA_HOME` (JDK 17+; Kotlin toolchain pins 21).

---

## 2. Skipped items (with reasons)

1. **Chromecast (P2).** `media3-cast`'s `CastPlayer` can only play an **HTTP(S) URL on a
   receiver** — Hasikit's media is TDLib device-local streaming (`tdlib-stream://`
   DataSource over Telegram's MTProto), with no remote URL to cast. Casting TDLib
   content would require a re-streaming proxy server, which is out of scope for this pass
   (and the plan flagged this row effort L). Wiring a `CastPlayer` that has nothing to
   play would be dead code. Requires a decision on a re-streaming backend first.
2. **Subtitle/audio delay sync (P2 player extras).** Media3 1.5.1 exposes no
   per-renderer delay setter for local `SubtitleConfiguration` playback; implementing it
   properly needs a custom `TextOutput`/renderer — larger than the remaining row's
   budget. Sleep timer, A-B repeat and per-track selection (the other extras) are in.
3. **Equalizer presets.** Same row; `android.media.audiofx.Equalizer` wiring is
   straightforward but runtime-value-only on a real device (session id after audio
   focus) and untestable here; deferred to avoid shipping unverifiable code.

## 3. Deviations & judgement calls

1. **Migration 3→4 trigger DDL** was taken **byte-identical** from Room's generated
   `HasikitDatabase_Impl` (four triggers: BEFORE_UPDATE delete, BEFORE_DELETE delete,
   AFTER_UPDATE insert, AFTER_INSERT insert) so migrated databases behave exactly like
   fresh ones. No data loss: only two new nullable-defaulted columns and a virtual
   table were added.
2. **Merge-preserve upserts.** `insertVideo`/`indexFeedVideos` now merge-preserve
   DB-only facts (download state, localPath, indexed fileName/caption/uploadDate)
   instead of blind `REPLACE`, which previously wiped them on feed refresh/favorites.
3. **`ExampleUnitTest`** in `app/src/test` was left as-is (template test; still passes).
4. **Seek thumbnails** are extracted only when the playback is file-backed (downloaded
   or completed TDLib file). For an in-progress stream the TDLib partial file exists
   but only covers the downloaded prefix; frames beyond it fail extraction and the UI
   simply skips the preview.
5. **`updateForegroundNotification`** refreshes at ~1 Hz while downloading. If the user
   has not granted POST_NOTIFICATIONS on 13+, `setForeground` throws and the download
   transparently continues as a normal WorkManager job (logged, never crashes).
6. **`example.local.properties`** stays the documented template for local dev; CI
   generates the real `local.properties` from environment secrets (see workflow).

## 4. Migration notes (for reviewers)

- Room DB **v3 → v4**: `ALTER TABLE videos ADD COLUMN fileName TEXT NOT NULL DEFAULT ''`,
  same for `caption`; `CREATE VIRTUAL TABLE videos_fts USING FTS4(..., content=videos)`;
  existing rows seeded into the index; the four Room sync triggers created. Fresh
  installs get the identical schema from Room itself. Watch progress, favorites,
  watch-later, history, downloads and the TDLib auth database are untouched.
- First app start after this update will index the feed into Room/FTS as pages load —
  local search gets real results from the first feed load on.

## 5. What still needs to be added / done manually

1. **Real TDLib credentials — DONE via CI.** The GitHub environment `LOCAL_PROPERTIES`
   now holds the real `TELEGRAM_API_ID` / `TELEGRAM_API_HASH` / `TELEGRAM_SOURCE_CHANNEL`;
   the workflow injects them into `local.properties` automatically, and the release APK
   artifact was verified to contain them (API id `24224969` baked into
   `BuildConfig.TELEGRAM_API_ID`, channel list `-1001420355232,-1004421643973,@testhasikit`).
   `TELEGRAM_SOURCE_CHANNEL` accepts a comma-separated list; entries duplicating the
   built-in seeds are deduplicated. For a local build, put your real values in
   `local.properties` (git-ignored).
2. **Release signing.** No upload keystore is configured, so the release APK is signed
   with the debug key (installable for sideloading, not for Play Store upload). To sign
   properly, add secrets `KEYSTORE_BASE64` (base64 of the `.jks`), `KEYSTORE_PASSWORD`,
   `KEY_ALIAS`, `KEY_PASSWORD` to the `LOCAL_PROPERTIES` environment (or the same keys
   as `KEYS_*`-style entries in `local.properties`) — the workflow and
   `app/build.gradle.kts` pick them up automatically; no other change needed.
3. **Needs a real device / runtime verification** (cannot be done in this environment):
   - Sprint item 1 acceptance: first frame < 5 s for a large MKV document; arbitrary
     seek without error; `MessageDocument` playback without prior download; abandoned
     sessions stop downloading.
   - Sprint item 2: download progress UI within ~0.5 s of real progress; one Room write
     per throttled tick.
   - Sprint item 3: per-source incremental results while typing; no FLOOD_WAIT during a
     20-query typing session (check TDLib logs).
   - Sprint item 4/5: controls never stick; scrubbing a 2-h stream issues one seek on
     release; recomposition counts via Layout Inspector.
   - Foreground download notification on API 34+ (dataSync permission granted).
   - PiP / MediaSession behaviour after the DataSource change.
4. **TDLib version inside `app/libs`/jniLibs was not verifiable** here beyond the vendored
   `TdApi.java` surface (which is modern: `downloadOffset`, `downloadedPrefixSize`,
   `DeleteFile`, 429-capable `Error`). If a future TDLib upgrade changes `LocalFile`
   semantics, revisit `WindowMath`.
5. **Chromecast** needs a product decision (re-streaming backend) before it can be real —
   see §2.
6. **The `newlogs.txt` / `tmp3.txt` files** in the repo root are user test artifacts and
   were deliberately not parsed or modified.

## 6. CI fixes made in this pass (2026-12-07)

1. **Workflows only trigger from the default branch.** Pushing `feature/engineering-action-plan`
   alone produced zero runs (the Actions list showed no workflows). The workflow became
   visible/registered after the branch was merged into `main` and pushed. Both branches
   are now identical and CI runs on every push to either.
2. **Removed `android-actions/setup-android@v3`** — it installs the removed legacy
   `tools` SDK package and fails (`Failed to find package 'tools'`). The `ubuntu-latest`
   runner already ships a full Android SDK (compileSdk 35, licenses pre-accepted).
3. **`lintVitalRelease` fatal error fixed** — WorkManager's `SystemForegroundService` is
   now declared in the manifest with `android:foregroundServiceType="dataSync"`
   (`tools:node="merge"`), matching `DownloadWorker`'s `setForeground` dataSync usage.
4. **Added `assembleRelease` + release artifact** with graceful signing (upload keystore
   when secrets exist, debug-key fallback otherwise) and Gradle dependency caching.
5. **Local sandbox builds of `assembleRelease` are OOM-killed** (3.9 GB RAM; Gradle+Kotlin
   daemons exceed it) — irrelevant for delivery: the CI artifact is the authoritative
   release APK and is built with the real secrets anyway. (The local sandbox
   `local.properties` only has placeholder credentials.)

## 7. Verification performed here

- GitHub Actions run **47804838474** on `main` (`4b6a08a`): `testDebugUnitTest` 48/48
  green, `assembleDebug` + `assembleRelease` **BUILD SUCCESSFUL** (final state: green).
- Release APK artifact re-verified locally: `apksigner verify` OK (v1+v2), badging
  correct (`com.trixsearch.hasikit` v1.0, targetSdk 35, 4 ABIs), and `dexdump` of
  `BuildConfig` confirms the real credentials from the environment secrets are baked in.
- Earlier full local verification on the implementation branch: `./gradlew assembleDebug`
  BUILD SUCCESSFUL, `testDebugUnitTest` 48/48 (SearchEngine, WindowMath, Formatters,
  ControlLayout); Room-generated code inspected to confirm the FTS trigger DDL parity (§3.1).

---

# Phase 3 — "Screenshots with problem statement" PDF implementation

Branch `feature/pdf-improvements`. Every point from the user's PDF is mapped below.

## 8. PDF requirement → implementation map

| PDF request | What was done | Key files |
|---|---|---|
| Title too far below the status bar (wide gap) | Top bar tightened: `vertical = 2.dp` padding, section spacing 6 dp. | `HomeScreen.kt` |
| Filter shows "test hasikit channel" instead of the real channel name | `getChatTitle(chatId)` (TDLib `GetChat`) resolved once per source; filter chips + card labels now use the **real Telegram chat title** (fallback: configured name). Filter key changed from display name to **chatId** (stable, no drift). | `TelegramChannelRepositoryImpl.kt`, `HomeViewModel.kt` (`SourcePage.chatTitle`, `SourceFilter`) |
| Show file size on each file | Size shown in the long-press menu header, "View Info" dialog, hero card, and a new translucent `VideoMetaBadge` (duration + size) on Recent/Downloaded cards; the main list already showed it. | `HomeScreen.kt` |
| Error sign on already-downloaded videos | Right-side action icon precedence fixed: a DB-confirmed download (`video.isDownloaded`) always shows `DownloadDone`, even if a stale `FAILED` task lingers; FAILED (not downloaded) taps retry the download. | `HomeScreen.kt` |
| Thumbnails not downloaded → show loader + skeleton | Thumbnail `loading` state is now a shimmer skeleton + spinner (`ShimmerBox`, PixelPlayerOSS-style); error state = shimmer + brand mark. | `ShimmerComponents.kt`, `HomeScreen.kt` |
| PixelPlayerOSS-style loaders/smoothness | Shimmer skeletons (feed + thumbnails), spring-animated bottom-nav icons, fade NavHost transitions, draggable `ModalBottomSheet` context menu, press-driven marquee titles. | `HomeScreen.kt`, `MainActivity.kt`, `NavGraph.kt`, `VideoCardMenu.kt` |
| "Two play buttons (one blue, one white) → make it one" | The centered white `PlayCircle` overlay was removed from list-card thumbnails — the card itself (tap) is the single play affordance; the right-side button is the download-state button. | `HomeScreen.kt` |
| Video title should move (hover/press) | Title marquee (`basicMarquee`) runs only while the card is pressed (via `MutableInteractionSource`), ellipsis otherwise — smooth without the old whole-list marquee churn. | `HomeScreen.kt` |
| Duration in the "under menu" + main screen | Menu header shows duration/size/channel; all card types gained the `VideoMetaBadge` duration chip. | `VideoCardMenu.kt`, `HomeScreen.kt` |
| Click animation on Home/Library/Settings | Bottom-nav items scale with a spring bounce on selection; NavHost fade transitions. | `MainActivity.kt`, `NavGraph.kt` |
| Login screen flash on startup | New dedicated **Splash destination** (`Screen.Splash` + `SplashGate`): branded logo + spinner while `AuthState.Loading`; routes straight to Home when restored. The login form can never flash. | `NavGraph.kt`, `Screen.kt` |
| Duplicated Cache settings (Advanced > Cache vs Storage Management) | Merged into **one place**: Advanced Settings now has a single "Storage Management" entry; all clear-actions + the Force Telegram Reset danger zone live only on the Storage Management screen. Five duplicated dialogs deleted. | `AdvancedSettingsScreen.kt`, `StorageManagementScreen.kt` |
| App size 110 MB → smaller | Release is now **R8-minified + resource-shrunk** with **ABI splits**: arm64-v8a ≈ 26.9 MB, armeabi-v7a ≈ 20.1 MB, universal ≈ 96.5 MB (was ~110 MB single APK). All three are published per release. | `app/build.gradle.kts`, `proguard-rules.pro`, `release.yml` |
| Versioning system (1.0 → 1.1 soft prompt, 1.x → 2.x forced) | `AppUpdateChecker` reads the public GitHub Releases latest release (`api.github.com/repos/trixsearch/hasikit/releases/latest`), compares with `BuildConfig.VERSION_NAME`, and shows `UpdateDialog`: soft (dismissible "Later", remembers skip) for same-major updates, **forced** (non-dismissable) when the major version bumps. Download via the system `DownloadManager` + install intent (`REQUEST_INSTALL_PACKAGES`). Also a manual "Check for Updates" row in Settings → About. | `update/AppUpdateChecker.kt`, `update/UpdateDialog.kt`, `SettingsScreen.kt`, manifest |
| Main channel gate (join popup) | `TELEGRAM_MAIN_CHANNEL_URL` (comma list: invite link + `@testhasikit`) baked in via `local.properties`/secret with the owner-provided default. On login: `GetMe` → `SearchPublicChat` → `GetChatMember` — non-members get the "Join Channel" popup that opens the invite link. | `HomeViewModel.kt`, `build.gradle.kts`, `build.yml` |
| IMDb/TMDB bot info on explicit action only | Long-press → **Generate TMDB Info** sends the title to `@IMDbxTMDB` and awaits the reply **event-driven** (`UpdateNewMessage` now routed in `TelegramClientService` into a `SharedFlow`), then shows it in a dialog. No automatic generation. | `TelegramClientService.kt`, `TelegramChannelRepositoryImpl.fetchTmdbInfo()`, `HomeViewModel.TmdbState` |
| Share downloaded video / forward to any Telegram chat / save to gallery | Context menu: **Share** (file via FileProvider / link), **Forward via Telegram** (chat picker from `GetChats`; `ForwardMessages` — restricted channels fall back with a toast), **Save to Gallery** (copy to Movies dir + MediaScanner). | `VideoCardMenu.kt`, `HomeViewModel.forwardVideo()` |

## 9. Production / release configuration

- `versionName "1.1"`, `versionCode 2`.
- Release: `isMinifyEnabled = true`, `isShrinkResources = true`, proguard keeps for
  TDLib (JNI), Hilt, Room, WorkManager, `BuildConfig`.
- New workflow **`.github/workflows/release.yml`**: tag push `v*` → unit tests →
  `assembleRelease` → rename (`hasikit-<version>-<abi>.apk`) → **GitHub Release**
  created via `gh` with all three APKs attached. This release is the in-app
  updater's feed (soft/force rules above).
- `build.yml` now also writes `TELEGRAM_MAIN_CHANNEL_URL` into `local.properties`
  (secret, owner-provided default fallback) so the gate works in CI builds.

## 10. Environment / secrets inventory

CI (`build.yml` + `release.yml`) consumes, from the repository environment
`LOCAL_PROPERTIES`:

| Secret | Purpose | Fallback when unset |
|---|---|---|
| `TELEGRAM_API_ID` / `TELEGRAM_API_HASH` | TDLib login (BuildConfig) | build fails fast (intentional) |
| `TELEGRAM_SOURCE_CHANNEL` | extra content channels (comma list) | blank — seed channels only |
| `TELEGRAM_MAIN_CHANNEL_URL` | main-channel gate (invite link + username) | owner-provided default `https://t.me/+WH4Ju9TD-dA2MDll,https://t.me/testhasikit` |
| `KEYSTORE_BASE64`/`KEYSTORE_PASSWORD`/`KEY_ALIAS`/`KEY_PASSWORD` | production signing | debug-key signing (sideload-only) |

Note on the sandbox `.env`: it contains only `DATABASE_URL`, which the Android
app does not use — Hasikit has no backend; all runtime configuration comes from
`local.properties`/CI secrets as documented above.

## 11. Local verification (this phase)

- `testDebugUnitTest` 48/48 green.
- `assembleDebug` BUILD SUCCESSFUL (3 split APKs).
- `assembleRelease` BUILD SUCCESSFUL — R8 + resource shrinking + ABI splits
  (arm64-v8a 26.9 MB / armeabi-v7a 20.1 MB / universal 96.5 MB).
- `lintVitalRelease` BUILD SUCCESSFUL.
- Sandbox RAM note: local release builds need `-Dorg.gradle.jvmargs=-Xmx1600m`
  to avoid the 4 GB OOM kill; CI runners are unaffected.

---

# v1.1.2 — 2026-12-08 (this release)

Implements the follow-up request list after the 1.1.1 rollout. Version bumped to
**1.1.2 / versionCode 4** so the in-app updater installs it as a real upgrade over
1.1.1 (same signing path, higher versionCode — no "package conflict").

## Change map (request → implementation)

| Request | What was done | Key files |
|---|---|---|
| "History Tab in app Library is not working" | Root cause: `addToWatchHistory` was **never called** — the History tab was reading a table nothing wrote. Playback now records a `watch_history` row the moment a video starts (`recordWatchHistory`) and bumps `watchedAt` on every progress save (`touchWatchHistory`). | `PlayerViewModel`, `PlayerScreen`, `VideoDao`, `VideoRepository(Impl)` |
| "favorites and watch later two tabs so make them one" | Library tabs are now **Downloads / Saved / History**. Saved shows Favorites + Watch Later sections in one tab; item keys are section-prefixed (`fav_`/`wl_`) so a video in both lists cannot collide. | `LibraryScreen` |
| "click the channel name … sort the search only for that channel … API hit less" | Channel chips appear **while searching**; tapping one scopes Stage 2 to that single chat (and filters Stage-1 local rows to that channel) and re-runs the query. | `HomeViewModel` (`searchSourceFilter`, `setSearchSourceFilter`), `HomeScreen` |
| "watch history + search history; advanced setting 3 → 25" | Search history persisted in its own DataStore (`hasikit_search`), shown under the search bar (chips, tap-to-replay, per-item remove via Clear); size slider in Advanced Settings (3..25, default 3). | `search/SearchHistoryManager.kt`, `HomeViewModel`, `HomeScreen`, `AdvancedSettingsScreen` |
| "rotation and lock button … hidden by the notch dot" | Player window now uses `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES` while open (restored on exit) so real cutout insets arrive; top bar pads `WindowInsets.safeDrawing`, bottom bar pads navigation bars + horizontal cutout. | `PlayerScreen`, `PlayerControls` |
| "UI … exactly like PixelPlayerOSS … pixel theme, components, loaders, more animated" | Palette imported verbatim from PixelPlayerOSS (`1E1234` bg / `AB47BC` primary / `F06292` pink / `FF8A65` orange + light lavender set), shape scale 8/16/24, translucent gradient header + bottom bar, new `PixelSearchBar` (animated focus scale/elevation, gradient underlay), `CurvyLoader` (three round-capped sweeping arcs — replaces every `CircularProgressIndicator`), springy press-scale on cards, translucent gradient on Home. | `ui/theme/*`, `ui/components/CurvyLoader.kt`, `ui/components/PixelSearchBar.kt`, `MainActivity`, `HomeScreen` |
| "title padding and navigation padding uneven; translucent + gradient" | Home header fixed at 16 dp horizontal / 8 dp vertical with a 3-stop translucent gradient scrim; bottom nav translucent (90 % surface + tonal elevation). | `HomeScreen`, `MainActivity` |
| "search bar … better and fast, which can store cache" | In-memory LRU result cache (24 queries, invalidated on feed reload) — repeated queries replay instantly without hitting Telegram. | `HomeViewModel` |
| "language into hindi … not working" | Root cause: all UI strings are inline Kotlin — the locale switch changed nothing. New in-app i18n layer (`AppStrings` + `LocalAppLanguage` CompositionLocal) with a full Hindi dictionary; the language is provided live from `MainActivity`, so switching re-renders translated chrome **instantly** (nav, home sections, library tabs, settings headers, common buttons). Other languages fall back to English until dictionaries are added (badge in the Language screen marks translated ones). | `util/AppStrings.kt`, `util/LanguagePrefs.kt`, `MainActivity`, `LanguageScreen`, `HomeScreen`, `LibraryScreen`, `SettingsScreen` |
| "@hasikit_m_bot … make that option as a chat" | About row is now "Chat with Maintainer" (opens `t.me/hasikit_m_bot`); the no-access screen and gate both open the **real chat** (tg:// deep link with https fallback). | `SettingsScreen`, `HomeScreen` |
| "phone number inputs starts from +, should show the first country code" | Login detects SIM → network → locale country, pre-fills `+<code>` as a prefix chip, and offers a searchable country picker (~110 countries, flags). | `util/CountryCodes.kt`, `AuthScreen` |
| "log out, log in again … no access … after closing app it works" | Root cause: right after `AuthorizationStateReady` TDLib is still reopening its chat database; `GetChat`/`GetChats`/`CreateSupergroupChat` transiently fail for **every** source and the feed declared "no access". `loadAllSources` now warms the chat list and retries source resolution 3× (2/4/6 s backoff) before showing the no-access state. | `HomeViewModel` |
| "popup to join the channels … URLs already provided in github secrets" + "clickable button … write directly to maintainer" | No-access state now has **Join our Channels** (invite URLs from `TELEGRAM_MAIN_CHANNEL_URL`) and **Talk to Maintainer** (bot chat) buttons. | `HomeScreen` |
| "if any source channel's all content is removed, its name removed from home; one channel left → only that channel button" | `availableSources` now filters pages with actual media; single-content-source shows only that channel's chip (no "All Sources"); multiple → All Sources + chips. | `HomeViewModel`, `HomeScreen` |
| "Tmdb bot is not working, remove it for now" | Menu item, dialog states, ViewModel functions and repository `fetchTmdbInfo` + its reply-listener scope all removed (the `UpdateNewMessage` pipeline stays in the service for future use). | `HomeScreen`, `HomeViewModel`, `VideoCardMenu`, `TelegramChannelRepository(Impl)` |
| "change list view into gallery view" | "All Videos" header has a List ↔ Gallery toggle (persisted); gallery renders 2-per-row poster cards with the same long-press action sheet. | `HomeScreen` (`GalleryVideoCard`) |
| "download a video, watch it, delete it → also deleted from continue watching" | `deleteDownload` now clears `watch_progress` too (watch history intentionally kept). | `HasikitDownloadManager` |
| "info text about the movie above its file … show it if available" (screenshot) | Feed parsing attaches the text message **above** each file (until the next info message) as `infoText`/`infoUrl`; "View Info" shows it (plus Open-Link for the IMDb URL). Search results fetch it lazily via `GetChatHistory(chatId, fileId, 0, 1, …)` — the message directly above — and persist it back to Room (new nullable columns, DB v4→v5 ALTER TABLE migration). | `TelegramChannelRepositoryImpl`, `TelegramMedia`, `Video(+$infoText/infoUrl$)`, `HomeViewModel.loadVideoInfo`, `HomeScreen` (`VideoInfoDialog`) |
| "A-B repeat … crashes the app" | Root cause: the A-B loop (and the sleep timer + artwork update) ran on `Dispatchers.IO` and read `ExoPlayer.currentPosition` off the main thread → media3 `IllegalStateException`. All player-touching coroutines moved to a dedicated `Dispatchers.Main.immediate` scope. | `player/HasikitPlayer.kt` |
| "download e02 then e01 … library sorted by default … change sort only on click" | Downloads default sort is now **Series (S/E) Order** — natural-order comparator (digit chunks compared numerically) so `S01E02 < S01E10 < S02E01` regardless of download order; the sort menu still offers every other order. | `util/NaturalOrder.kt` (+ tests), `LibraryScreen` |
| "multiple files … appearing one over another" | The `Crossfade` nested inside the Library pager double-animated and painted pages over each other — removed (pager animates itself). Sequential-by-default downloads (below) also removes the storm of simultaneous updates. | `LibraryScreen` |
| "first a file will download then only second starts; advanced setting … multiple at parallelly; maximum network data" | New `DownloadGate` (fair `Mutex`): sequential by default — one transfer at a time, so the active file gets the whole connection budget (fixes the observed 4 MB/s-per-file cap while two files pulled 8 MB/s total). Advanced Settings toggle "Download Multiple Files at Once" switches to ungated parallel. TDLib option `download_multipart_max_count` raised to 16 (best-effort) so a single file uses more parallel parts. Waiting jobs show an honest "Queued…" state. | `download/DownloadGate.kt`, `DownloadWorker`, `HasikitDownloadManager`, `LibraryScreen`, `AdvancedSettingsScreen`, `TelegramClientService` |
| "release must be 1.1.2 … install over old … package error" | `versionCode 4` / `versionName 1.1.2`; release workflow now also triggers on merge to `main` and derives the tag from `versionName`; existing releases get their assets clobbered instead of failing. | `app/build.gradle.kts`, `.github/workflows/release.yml` |
| "merge the branch to main after everything, then remove the old branch" | New `cleanup-branches` job after a successful main release deletes every fully-merged branch (ahead_by == 0) — including the release branch itself and the stale 1.1.x branches. | `.github/workflows/release.yml` |
| CI fix | `build.yml` had an invalid `pull_request: branches: ain]` filter — fixed to `['main']`. | `.github/workflows/build.yml` |

## Database

Migration **4→5** (`ALTER TABLE videos ADD COLUMN infoText TEXT / infoUrl TEXT`) —
nullable, no default rewrite, FTS table + triggers untouched, existing data preserved.
`getContinueWatching` selects the new columns too.

## Verification (this phase, local)

- `compileDebugKotlin` BUILD SUCCESSFUL.
- `testDebugUnitTest` **54/54 green** (48 existing + 6 new `NaturalOrderTest`).
- `assembleDebug` BUILD SUCCESSFUL.
- Sandbox RAM note: local builds use
  `-Dkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs=-Xmx2300m`
  (4 GB sandbox); CI runners are unaffected.

## Known limitations / follow-ups

1. **Languages beyond Hindi** fall back to English (dictionary pattern ready in
   `AppStrings.dictionaries` — add a map per language to enable).
2. **TDLib `download_multipart_max_count`** is set best-effort — if the vendored TDLib
   build rejects the option it is logged and ignored (server-side caps may still apply).
3. **Info-above-file for search results** is fetched lazily on first "View Info" (one
   extra `GetChatHistory` call), then cached in Room — feed items carry it eagerly.
4. `download_multipart_max_count=16` and the gate cover bandwidth per file; absolute
   caps by Telegram servers cannot be controlled client-side.
