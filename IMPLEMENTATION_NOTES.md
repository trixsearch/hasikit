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
