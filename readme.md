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
- Advanced player with gesture controls, subtitle support, multi-audio, PiP, and Chromecast
- Clean Architecture with a maintainable, contributor-friendly codebase

---

## Screenshots

| Home | Library | Settings |
|---|---|---|
| ![Home](screenshots/home.jpg) | ![Library](screenshots/library.jpg) | ![Settings](screenshots/settings.jpg) |

| Updates | Checking Updates | App Theme |
|---|---|---|
| ![Updates](screenshots/updates.jpg) | ![Checking Updates](screenshots/checkingupdates.jpg) | ![App Theme](screenshots/apptheme.jpg) |

| Language | Player Settings | Telegram Sources |
|---|---|---|
| ![Language](screenshots/language.jpg) | ![Player Settings](screenshots/playersettings.jpg) | ![Telegram Sources](screenshots/SourcesScreen.jpg) |

| Storage Management | Add Manual Sources | Auto Detected Channels |
|---|---|---|
| ![Storage Management](screenshots/storagemanagement.jpg) | ![Add Your Sources](screenshots/addmanualsource.jpg) | ![Auto Detected Sources](screenshots/Addsourcefromtelegram.jpg) |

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
| Subtitle Customization (background, radius, text-outline border, shadow, color, size) | ✅ Done |
| Play Device/Gallery Videos in Player | ✅ Done |
| Sequential Download Queue with Auto-Advance | ✅ Done |
| Download-state self-healing (DB ↔ disk reconciliation) | ✅ Done |
| Local device video import (VLC-style references) | ✅ Done |
| Per-video random dynamic theming (Metrolist-style) | ✅ Done |
| In-app feedback with debug report via maintainer chat | ✅ Done |
| Updates section with changelog | ✅ Done |
| VLC-parity player (merged A/V sheet, jump-to-time, equalizer, swipe-to-unlock, file title, time-left clock) | ✅ Done |
| Metrolist settings structure (category rows → dedicated sub-screens) | ✅ Done |
| All-versions scrollable changelog + Share this APK | ✅ Done |
| Use External Player setting (chosen app per video) | ✅ Done |
| Background auto-subscribe to the default source channel | ✅ Done |
| Error reports as text FILES (code map + pipeline diagnostics + stack trace) | ✅ Done |
| Series-download cancel stability (E1/E2 never wiped by E3–E5 stops) | ✅ Done |
| Continuous logging + crash reporting system (5 modules, v1.1.9) | ✅ Done |
| Download queue auto-advance — worker hang root-cause fix (v1.1.9) | ✅ Done |
| External player: ALL video apps visible + remember-my-choice (v1.1.9) | ✅ Done |
| Search results persistent across tab switches + stable positions (v1.1.9) | ✅ Done |
| Full local wipe on Force Telegram Reset (history + search history, v1.1.9) | ✅ Done |
| Updates-tab crash root-cause fix — nested-scroll in LazyColumn removed (v1.1.10) | ✅ Done |
| Internal player stale-file-id self-healing — fresh id from GetMessage (v1.1.10) | ✅ Done |
| Crash/log zips delivered to @hasikit_m_bot (v1.1.10) | ✅ Done |
| One-tap language switch (write-then-recreate ordering, v1.1.10) | ✅ Done |
| Download list never drops rows (orphan-proof join + FAILED visible with Retry, v1.1.10) | ✅ Done |
| Metrolist-style Recent Searches on the Search screen (v1.1.10) | ✅ Done |
| Player resolves videos from the Room DB — Library/History plays open the LOCAL downloaded file instantly (v1.1.11) | ✅ Done |
| SAF content:// downloads play as-is (no more `file://content://…` mangling) (v1.1.11) | ✅ Done |
| Stale-file-id recovery shared by player AND downloads — one `TelegramFileIdResolver` (v1.1.11, DRY) | ✅ Done |
| Simultaneous downloads: dead ids auto-refresh + retry — "Download failed" wave fixed (v1.1.11) | ✅ Done |
| No more duplicate cards (0% in Downloading + same video in Downloaded) — heal + already-downloaded guard (v1.1.11) | ✅ Done |
| Stable download-queue order — every worker write preserves `queuedAt` (v1.1.11) | ✅ Done |
| One notification per download, honest lifecycle: Downloading → Paused (working Resume/Stop) → Downloaded; the stuck 98–99% card is cancelled on completion (v1.1.12) | ✅ Done |
| Metrolist-style Updates panel: update option on top with spin-check animation + last-check time, auto-check & update-notification toggles, Android notification settings deep link, changelog as a click-to-view pop-up (v1.1.12) | ✅ Done |
| About section with creator rows — trixsearch → GitHub profile, email, website (v1.1.12) | ✅ Done |
| Touch vibration settings moved into Advanced Settings (v1.1.12) | ✅ Done |
| Subtitle TEXT BORDER — a stroke outline around the letters themselves with adjustable strength (not a background box border) (v1.1.12) | ✅ Done |
| In-app Logs viewer (Advanced → Logs): browse, view tail, share, send to bot, clear (v1.1.12) | ✅ Done |
| Timestamped log archives — `hasikitlogs<date><time>.zip` names show when the log was taken (v1.1.12) | ✅ Done |
| Update-available system notification (optional, Updates toggle) (v1.1.12) | ✅ Done |
| Local-video playback fixed at the root (external route stable id + no premature "deleted from Telegram" toast) (v1.1.13) | ✅ Done |
| Player surface attach fix — resizing/zooming no longer black-blanks; the video visibly stretches (v1.1.13) | ✅ Done |
| Subtitles render at the BOTTOM (VLC position) with the full VLC customization: outline color picker, font family, bold/italic (v1.1.13) | ✅ Done |
| Audio & Subtitles picker: two side-by-side scrollable columns (VLC dialog layout), pinned open while switching tracks (v1.1.13) | ✅ Done |
| VLC-style swipe-to-unlock slider with drag tracking + spring-back animation (v1.1.13) | ✅ Done |
| Chromecast — MediaRoute button in the player + embedded HTTP relay serving local files to the receiver (the VLC approach) (v1.1.13) | ✅ Done |
| Expressive M3 + Random per-video accent is the DEFAULT theme; Material You (wallpaper colors) and app-wide font options (v1.1.13) | ✅ Done |
| Metrolist-style Updates screen: status row on top + changelog as a LIST — each release opens its own notes sheet (v1.1.13) | ✅ Done |
| Metrolist-style About page: header card, community pills, creator card (trixsearch → GitHub), "We support Sanatan Dharma" (v1.1.13) | ✅ Done |
| Force-update on x/y version jumps (1.1.x → 1.2.0 or 2.y.z is forced; z stays soft) (v1.1.13) | ✅ Done |
| Download finalizing state — "Saving…" card while the completed file copies (no more stuck 98–99%) (v1.1.13) | ✅ Done |
| Controls never auto-hide while equalizer/A-V/speed sheets are open (v1.1.13) | ✅ Done |
| Player crash fixed at the ROOT — AppCompat-based Cast theme; the v1.1.13 `background can not be translucent` crash on every player open is gone (v1.1.14) | ✅ Done |
| Download heal-vs-worker fight ended — phantom transfers are killed at birth (pre-flight guard) AND at heal time; Library no longer flickers/hides videos (v1.1.14) | ✅ Done |
| Worker writes never resurrect a deleted download — deleting a video now truly clears it, glitches stop (v1.1.14) | ✅ Done |
| Self-healing transfers — dropped TDLib downloads re-issue instantly from the partial cache (player streaming / network switches no longer stall downloads) (v1.1.14) | ✅ Done |
| Pause can never downgrade a completed download; Resume works from ANY non-terminal state (v1.1.14) | ✅ Done |
| Metrolist-style completion — the download notification VANISHES when the file is ready (no lingering card) (v1.1.14) | ✅ Done |
| IMDB / video info is taken from the chat message BEFORE the videos (info-above blocks, page-edge lookback) (v1.1.14) | ✅ Done |
| REAL app fonts — Inter, Poppins, Manrope, Nunito bundled + import any .ttf/.otf from device storage (v1.1.14) | ✅ Done |
| Language gaps closed — Advanced Settings, aspect ratios, subtitle appearance and player overlays fully translate (v1.1.14) | ✅ Done |
| Update notifications ON by default, user can turn them off (v1.1.14) | ✅ Done |
| Info posts are NAME-GATED — only a text message above that actually names the file becomes its info; "season 1" over "files.mkv" shows nothing (v1.1.15) | ✅ Done |
| समूह Samuh (cluster) — files that differ only by episode number collapse into ONE folder with a file count; OFF by default, toggle in Advanced Settings (v1.1.15) | ✅ Done |
| Chromecast crash fixed (FragmentActivity host) + moved behind a BETA opt-in in Player Settings (v1.1.15) | ✅ Done |
| Local (SAF) videos play again — lost grants auto-repair via the MediaStore twin, with a grant/re-select recovery dialog (v1.1.15) | ✅ Done |
| Audio & subtitle tracks show LANGUAGE names (VLC-style), not raw codes/file names (v1.1.15) | ✅ Done |
| One-tap update (Metrolist) — Update downloads, installs and RELAUNCHES the app automatically (v1.1.15) | ✅ Done |
| Watched progress is a thin straight LINE; only downloads keep a (now smaller) wave (v1.1.15) | ✅ Done |
| Library duration sort + long-press duration fixed — document files get their REAL duration probed at download completion (v1.1.15) | ✅ Done |
| Channel rows show the REAL channel name (TDLib-resolved title), and the info sheet's Telegram link opens the app (v1.1.15) | ✅ Done |
| Custom aspect ratios moved to Player Settings and WIRED INTO the player's aspect cycle (v1.1.15) | ✅ Done |
| About: "Sanatan Dharma" in bold orange at the bottom of the screen; version badges open Updates settings (v1.1.15) | ✅ Done |
| Vibration: निम्न (nimna) / मध्यम (madhyam) / उच्च (uchcha) with real-time response (v1.1.15) | ✅ Done |
| समूह Samuh v2 — LOGICAL folders: movies fold by exact name + year (every Pushpa 2019 variant in ONE folder), series fold by show with SEASON sub-folders (S1/S2/Special), franchises nest (Dragon Ball → Z / Super); works in list AND gallery view; tapping opens a folder SCREEN over the list (back returns); folder posters come from the nearby info-text IMDb link; long-press shows Download-all + every file name + total size (v1.1.16) | ✅ Done |
| नवीन प्रीव्यू Naveen Preview (BETA) — the Home big preview becomes a smart carousel of 4-5 UNIQUE logical movies/series from the newest uploads (10 different Pushpa uploads = ONE Pushpa card); OFF by default, reactive toggle in Advanced Settings (v1.1.16) | ✅ Done |
| Player seek shows ONE timestamp while sliding (was two), and the locked player hides the status/navigation bars exactly like the unlocked immersive state (v1.1.16) | ✅ Done |
| Sleep timer opens the same bottom-sheet style as the speed picker; hold-to-2x answers with a vibration at the exact intensity chosen in Vibration settings, and EVERY player control vibrates (v1.1.16) | ✅ Done |
| Library LOCAL tab remembered across screen switches (no reset to Downloads) (v1.1.16) | ✅ Done |
| Local videos VLC-style: real thumbnails on every imported file, persisted permissions, re-select REPAIRS the import (not just a one-off play), multi-select + long-press menu (Play / Select / Share / Remove) (v1.1.16) | ✅ Done |
| "Import all device videos" fixed at the root — READ_MEDIA_VIDEO (+ Android 14 partial access) declared in the manifest, so the system permission prompt actually appears (v1.1.16) | ✅ Done |
| Undo Delete — a 3-second UNDO snackbar before any video delete (downloads + local removals); OFF by default, toggle in Storage Management → Safety (v1.1.16) | ✅ Done |
| Files without title text show their FILE NAME; imported local videos report real SIZE (OpenableColumns) + duration (v1.1.16) | ✅ Done |
| **CRASH-LOOP root-cause fix (log-proven)** — IMDb poster misses and stopword-only filenames crashed Home/Samuh/Naveen on EVERY render; both caches are null-safe now, and the Samuh/Naveen crashes are gone at the source (v1.1.17) | ✅ Done |
| **Videos play to their TRUE end (VLC parity)** — the premature 95% queue auto-advance that cut a 2h36 movie at 2h28 was removed; the queue advances only on the real STATE_ENDED and the ended overlay offers Replay (v1.1.17) | ✅ Done |
| **Open-with + Share-sheet VLC-style** — VLC-pattern VIEW intent-filters (content/file/http/https/rtsp + application/x-matroska & friends) and new ACTION_SEND / SEND_MULTIPLE filters: Hasikit now appears in the system "Open with" list AND the share sheet of every app; singleTop + onNewIntent handles back-to-back hand-offs (v1.1.17) | ✅ Done |
| **SRT companion subtitles** — channel .srt documents render as distinct subtitle rows inside Samuh folders, match movies by exact base name OR same runtime (the 720p tamil-tel twin gets the 1080p hin subtitle), download automatically beside the video (VLC sidecar naming), and appear in the player's subtitle picker (v1.1.17) | ✅ Done |
| Minimal VLC-style player — a hairline 3dp progress line with a small dot thumb (custom Canvas seekbar), and A-B Repeat / Jump-to-time / Equalizer tucked into the three-dots overflow menu (v1.1.17) | ✅ Done |
| Lock slider zero-lag — the knob snaps to the finger while dragging (VLC 1:1 feel); the spring only animates the release (v1.1.17) | ✅ Done |
| Metrolist-style Theme & Appearance — inline two-tone preview cards (System/Light/Dark), accent swatches in a wrapping FlowRow (hidden while Material You is on, exactly like Metrolist), font chips that wrap, no more auto-popping dialog; the accent picker no longer flashes the wrong swatch (v1.1.17) | ✅ Done |
| Home panel overlap fixed — Recently Added / Downloads / Continue Watching titles and the duration+size chip share one bottom row, and list-card channel labels ellipsize without pushing length/size out of view (v1.1.17) | ✅ Done |
| Pagination keeps moving — near-bottom trigger re-fires while it holds, the cursor uses the oldest RAW message (info-post-only pages no longer stall the feed), and media-less pages are walked past automatically (v1.1.17) | ✅ Done |
| Chromium-style pull-to-refresh — a dedicated isRefreshing state actually shows the wavy spinner for the whole reload, and a manual refresh also retries every previously failed thumbnail (with one immediate retry + negative caching between refreshes) (v1.1.17) | ✅ Done |
| Vibration intensity shows ONLY while touch vibration is ON (v1.1.17) | ✅ Done |
| About keeps a single Release badge (the Updates badge opened the same screen) (v1.1.17) | ✅ Done |
| Library LOCAL tab removed — device videos open straight from the system "Open with" / share sheet, the VLC model (v1.1.17) | ✅ Done |
| **संगम दृश्य Watch Party (issue #16)** — host/co-host/watcher roles, 6-char room codes, encrypted (AES-GCM) sync over free public MQTT brokers (no server, no account), play/pause/seek/speed sync within 1-2 s, drift correction, watcher control lock with the host-only toast, host election on disconnect, deep links (hasikit://watchparty/CODE), roster UI with crown + Co-Host management (v1.1.18) | ✅ Done |
| Samuh folders open with a Netflix/Hotstar-style HERO — poster (IMDb art or Telegram thumbnail), title/year/badges, the channel's About text and a View-Info button; per-file thumbnails and the full long-press action menu inside folders (v1.1.18) | ✅ Done |
| View Info loads the movie POSTER from the IMDb link (same fetcher as folder posters) (v1.1.18) | ✅ Done |
| Uploader sticker-format detection — line stickers delimit upload blocks and short SEASON marker texts ("SEASON 1", "सीज़न 3") assign seasons to files whose names carry none (v1.1.18) | ✅ Done |
| Glued-year title fix — "Pushpa2020" and "2020 Pushpa" now parse to ONE movie (one Samuh folder, one Naveen card); search-opened folders never come up empty anymore (the jinn-wedding bug: wrong origin list + dropped fileName in the search pipeline, both fixed) (v1.1.18) | ✅ Done |
| Player loading indicator with live percentage — "Loading… X%" covers URL resolution AND buffering, with a thin VLC-style progress line (v1.1.18) | ✅ Done |
| Search: channels never duplicate (@username + numeric id seeds deduped by resolved chat), recent searches record ONLY real submits (IME Search key / chip taps), the search box is a Metrolist-style filled pill (v1.1.18) | ✅ Done |
| Metrolist-parity Appearance — palette style (Tonal Spot/Vibrant/Expressive/Monochrome/Neutral), preferred refresh rate, display density, landscape scaling, multiline titles, navigation (tab visibility + default open tab) (v1.1.18) | ✅ Done |
| स्पीड डायल Speed Dial (Metrolist) — long-press any video → pin; a Home quick row with a Surprise tile that plays a random video (v1.1.18) | ✅ Done |
| Silent auto-install on Android 12+ (Metrolist's setRequireUserAction approach) + full-screen changelog sheet with a "Full changelog" link (v1.1.18) | ✅ Done |
| Android Auto (BETA, default OFF like Chromecast) — MediaLibraryService exposing downloaded videos' audio to Auto head units (v1.1.18) | ✅ Done |
| **Super-folder grouping for REAL release names** — all spellings of one movie collapse into ONE folder: bracket tags ([MS], [4K], [@RowdyStudios], [ARRoW]PSA), @handles, audio-codec/channel/size tags (DDP5.1, AAC 5.1, 450MB), underscore-separated names, glued years, AOT-style abbreviation prefixes and dotted word splits (Aakasam.Lo.Oka.Tara ≡ Aakasamlo Oka Tara); the year is read from inside brackets; caption titles back generic file names ("vid S1E1" + caption "Uncle From Another World") (v1.1.19) | ✅ Done |
| Super-folder FILTER BAR — inside a movie folder: quality chips, audio-language chips and a size sort toggle (v1.1.19) | ✅ Done |
| Folder rows show the FULL release name (up to 3 lines) — quality/source details stay visible (v1.1.19) | ✅ Done |
| Folder hero — the About info text now renders ON the poster over a real blurred glass band (API 31+; scrim below); the View Info button is gone (v1.1.19) | ✅ Done |
| नवीन Naveen Preview is a Metrolist-Speed-Dial-style 3×3 poster GALLERY (up to 9 unique movies); the separate Speed Dial pin feature was removed (v1.1.19) | ✅ Done |
| Search matches the file NAME and CAPTION too (the "Uncle From Another World in captions, vid S1E1 as file name" case) (v1.1.19) | ✅ Done |
| No-results → "Request <query>" — the request form's content name pre-fills with the failed search (v1.1.19) | ✅ Done |
| Duplicate channel chip rows while searching fixed (feed row hides during search) (v1.1.19) | ✅ Done |
| Touch vibration fires on EVERY settings toggle/checkbox — all Switch and Checkbox rows across Settings (v1.1.19) | ✅ Done |
| Update auto-check runs at app start regardless of Telegram session restore (the silent no-check bug), changelog sheet opens halfway and expands under the notch like Metrolist, and the Full-changelog link shows its URL (v1.1.19) | ✅ Done |
| **Prime Video-style folder redesign** — full-bleed hero poster with title, year RANGE (2023-25), cert/runtime/genre badges, synopsis and the uploader's details (निर्देशक/लेखक/स्टार्स/भाषा/रिलीज़) written at the bottom over a scrim; the blur now arrives ON SCROLL X-(Twitter)-style via a pinned blurred-poster bar (v1.1.20) | ✅ Done |
| **Title-message identity (टाइटल मैसेज)** — the uploader's info message is the block's identity: canonical title + alternate spellings (Panchayat/punchayat/punchaayat/panchayut), IMDb-form titles (Back Door/Om Shanti), year adoption, edit-distance close-title merging in super-folders, and ---------- / ______ block breaks besides line stickers (v1.1.20) | ✅ Done |
| Collapsible SEASON dropdowns inside folders (chevron headers, per-season collapse state) (v1.1.20) | ✅ Done |
| Filters + sorting for EVERY folder kind — quality chips, canonicalized language chips (hin ≡ hindi, tel ≡ telugu) and the sort row (Default/Newest/Oldest/Name/Size) (v1.1.20) | ✅ Done |
| Folder rows: real title (caption/title-message) ABOVE the full file name when they differ, duration as a chip ON the thumbnail (v1.1.20) | ✅ Done |
| Folder long-press card: IMDb poster, year range, file count, total size and the movie's details without opening it (v1.1.20) | ✅ Done |
| Series-folder DOWNLOAD fixed (episode rows had an empty callback — the button did nothing) (v1.1.20) | ✅ Done |
| Non-streamable videos start DOWNLOADING on tap instead of opening a player that can never start (home/search/folder) (v1.1.20) | ✅ Done |
| Autoplay next VLC-style — the queue is the rest of the SAME series folder in season/episode order; an on/off switch lives in the player's overflow menu; resume recovers from STATE_IDLE/ENDED (the "stops and never plays again" report) (v1.1.20) | ✅ Done |
| The center play/pause button BECOMES the loader while buffering (slow single-arc spinner) — no more overlap with the circular progress (v1.1.20) | ✅ Done |
| संगम दृश्य (Sangam Drishya) — renamed from Watch Party, Create-Party crash fixed (Paho's reflectively-loaded logger was R8-stripped), a SHARE button sends the invite code via Telegram/any app, and a dedicated settings section (roles, sharing, master toggle) (v1.1.20) | ✅ Done |
| Search-screen open crash fixed (ViewModel field-declaration-order NPE — a Main.immediate coroutine read a cache field during construction) (v1.1.20) | ✅ Done |
| Cast-button crash fixed (MediaRouteButton now gets the raw FragmentActivity context; the theme wrapper broke its instanceof check) (v1.1.20) | ✅ Done |
| Single-audio tracks are named "हिन्दी (Original Audio)" — the hardcoded "Original Audio" row is gone (v1.1.20) | ✅ Done |
| View Info: the IMDb link rides ON the title as a hyperlink, the caption ALWAYS shows, and the uploader's details parse in both the Hindi-label and "Label:" formats (v1.1.20) | ✅ Done |
| Localizations — Storage → "भंडार (Storage, Jagah)" with the full Storage screen translated, नवीन दृश्य (Naveen Drishya), वैश्विक खोज (Vaishvik Khoj), "इस APK को साझा करें" (Hindi + Marathi) (v1.1.20) | ✅ Done |
| Appearance theme-preview rectangles properly rounded (clipped fills inside the border ring), search-bar focus highlight wraps the WHOLE pill, Request form opens blank from settings (the literal "{q}" bug), Undo-Delete ON by default, and the doubled "Logs" title de-duplicated (v1.1.20) | ✅ Done |
| **Sangam Drishya — Metrolist Listen-Together parity (#21/#22)** — the Create-room wrong-thread crash fixed (every ExoPlayer touch hops to Dispatchers.Main), 8-character alphanumeric codes, a knock→approve join flow with auto-approve + reject, persisted blocked users (auto-rejected knocks), host-volume sync (default on, respects local mute), full session sync, a How-it-works manual and a dedicated settings panel (v1.1.21) | ✅ Done |
| **Samuh real-world suite (#27)** — 48 Vikramadithyan spellings (@handles, [ᴍᴀ™] small caps, ᏔᏔᎷ Cherokee, DVDWORLD, #1080p, MMAX, MBRHDRG no-vowel junk, Sample_of_, multi-line names) in ONE folder; Do Us Part/BONE/YTS noise folds; .zip/.rar/.z01 are ARCHIVE exception rows (downloadable, never series parts); the permanent SamuhTestCaseTest regression file gates every change (v1.1.21) | ✅ Done |
| Samuh engine performance (#24) — the super-folder merge runs per YEAR bucket with noise-dropping merge keys (an order of magnitude less work on big libraries), grouping memoized once per list (was up to 4× per emission), a dedicated Coil ImageLoader (25% heap memory cache + 256MB disk cache) and a hand-written baseline profile for cold start/scroll (v1.1.21) | ✅ Done |
| Folder screen (#23/#28) — the pinned bar is a true glass strip whose blur ramps 0%→100% with scroll (clean poster at rest, X-style), and every folder row carries the live download task (pause/resume/stop) like the home cards (v1.1.21) | ✅ Done |
| Naveen Drishya 3×2 paged grid (#25) — six tiles per slide, three slides, wrap-around swiping (the last page rolls to the first) with Metrolist's worm dot indicator (v1.1.21) | ✅ Done |
| Login screen (#26) — the 5-digit OTP trap fixed (5–8 digits, verify on typing pause), one-tap paste of a copied code, a fully glass-translucent backdrop with frosted panel, device-region +code (SIM→network→locale) (v1.1.21) | ✅ Done |
| Firebase Remote Config (Updates) | 🔜 Planned |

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
- **Search results PERSIST across tab switches (v1.1.9):** the query lives in the session-scoped HomeViewModel — go to Library/Settings and come back and the exact query + result list are still on screen (the old composable-local query died with every tab switch)
- Search-only results now actually play: the player resolves videoIds against the session catalog (feed + search overlay), so Telegram-search hits carry their real Telegram file id
- **Stable result positions (v1.1.9):** a downloaded video keeps its rank in the next search of the same query — the Telegram hit decides the order, the local DB row only enriches the download state (no more "jump to the top after downloading")
- Clear search restores full feed
- **Metrolist-style Recent Searches (v1.1.10):** with a blank query the Search screen lists the stored recent searches — a section header with clear-all (confirm dialog first), and one row per query (History icon + text, tap re-runs the search, a trailing X removes that single entry with a confirm dialog). The SAME DataStore-backed store drives the Home screen's recent-search chips; the display limit stays adjustable in Advanced Settings (3..25). A query is only recorded once it actually completes

### Media Player
- Media3 ExoPlayer 1.5.1 singleton — survives screen navigation
- **Room-DB video resolution (v1.1.11 — the "downloaded file stuck at Loading…" root cause, proven by the user's screen recording):** the player route previously resolved videoIds ONLY against the in-memory session catalog — plays launched from Library/History/Saved fell into a fallback that passed `localPath=null` and a BOGUS telegramFileId (the MESSAGE id parsed as a FILE id), so a fully downloaded episode re-STREAMED from Telegram at a trickle instead of playing the local file. The route now resolves the video from the Room DB too: a downloaded video opens its LOCAL file instantly (zero network), and SAF `content://` destinations pass through as-is instead of being mangled into `file://content://…`
- **Stale-file-id self-healing (v1.1.10, v1.1.11 — the actual "internal player broken since 1.1.3" root cause, proven by user logs):** TDLib file ids are only valid inside the TDLib session that created them; after an app restart every cached id is dead, `GetFile` fails and playback died with ExoPlayer error 2000 after 4 quick retries. On resolve, a dead id is now re-fetched via the video's (chatId, messageId) — both STABLE across restarts — with `GetMessage`, the FRESH file id is persisted back into the video row and playback proceeds on the live id. v1.1.11 moved the recovery into ONE shared `TelegramFileIdResolver` singleton (DRY) used by the player AND the download worker
- TextureView surface (XML-inflated) — eliminates black screen on first open
- MediaSession for lock screen controls, notifications, Bluetooth, Android Auto
- Playback speeds: 0.25x, 0.5x, 0.75x, 1x, 1.25x, 1.5x, 1.75x, 2x, 2.5x, 3x
- Repeat mode: Off / Repeat One
- Audio track selection (multi-track videos)
- Subtitle track selection (embedded) + external subtitle loading (.srt, .ass, .vtt, .sub)
- SRT companion subtitles (v1.1.17): channel .srt files match movies by exact base name or the same runtime, download automatically beside the video (VLC sidecar naming) and appear in the subtitle picker by their file name
- Watch Party संगम दृश्य (v1.1.18, issue #16): create a room from the player's groups icon or join with a 6-char code / hasikit://watchparty deep link — host-controlled synchronized playback over free public MQTT brokers, AES-GCM encrypted, with drift correction, role management and a watcher control lock
- Subtitle appearance fully customizable (Player Settings → Subtitle Appearance): background on/off with color + opacity, corner radius, TEXT BORDER (an auto-contrast stroke outline around the letters, strength 1–6 dp), drop shadow instead of background, text color, font scale — with a real-time live preview; cues render through a Compose overlay shared with the preview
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
- Playback errors: Retry + Send Feedback + Open in — Send Feedback composes the FULL debug report (app version, device, ABI, error code/HTTP, full STACK TRACE, the playback-pipeline diagnostic ring buffer and the relevant source code map) and delivers it to the maintainer chat as a TEXT FILE (auto-attached .txt document, not a chat message)
- Matroska/MKV streaming hardened: read-ahead at the prefix edge (no window resets that discarded buffered bytes), 40–45 s byte patience — and the download window is ALWAYS anchored at the read position (v1.1.9 regression fix: the v1.1.7 tail-clamp starved tail/Cues reads into error-2000 timeouts)
- यादृच्छिक (Random) theme mode: every video that opens rolls a hash-stable random accent — Metrolist-style per-video dynamic theming
- Screen orientation stays locked across auto-advance — no portrait flash between videos
- Auto-download streamable videos in background when playback begins

### VLC-parity Player (v1.1.8)
- ONE merged Audio & Subtitles button (VLC merged the two) — a single sheet with an Audio section (tracks, Original, Mute) and a Subtitles section (Off, tracks, Load Local Subtitle)
- Jump to time: VLC's exact dialog — type mm:ss / hh:mm:ss and seek there
- Audio Equalizer: VLC-style presets (Flat, Custom, Bass Boost, Treble, Vocal Boost, Deep/Loud) + per-band sliders, attached to ExoPlayer's audio session via android.media.audiofx.Equalizer — never breaks playback on unsupported sessions
- File title in the player (VLC behavior): the top bar shows the actual FILE NAME when there is one, the video title otherwise, with marquee
- Seekbar clocks: LEFT = current timestamp, RIGHT = total length; tapping the right clock flips to −remaining time (VLC's exact toggle); buffered % rides along the left clock
- Swipe to unlock: while locked, one horizontal swipe anywhere unlocks — no need to hit the small unlock button (the button and the 2-second auto-hide behavior remain)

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
- Top bar: Back, File Title (marquee), Aspect Ratio, Speed, merged Audio & Subtitles button, Rotate, PiP
- Center: Rewind 10s, Play/Pause/Replay, Forward 10s
- Bottom (v1.1.17, VLC-minimal): hairline 3dp seek bar with time labels (left = current, right = total/tap for −time-left), Skip Next (queue), Repeat, Sleep timer, Reset Zoom, Lock — plus a three-dots (⋮) overflow holding A-B repeat, Jump to time and the Equalizer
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
- **Simultaneous downloads actually work now (v1.1.11 — the "3 of 4 fail instantly" wave from the user's screen recording):** TDLib file ids die with the session that created them, and the download worker had NO recovery — every `DownloadFile` on a dead id came back as an Error and the worker marked the row FAILED at 0% (Retry hit the SAME dead id and failed again). The worker now refreshes the id through the shared `TelegramFileIdResolver` (message → fresh id → persisted into the row) and retries the transfer before ever failing — the same DRY recovery path the player uses
- **One video, one card (v1.1.11):** a task row can no longer disagree with the videos table — non-terminal task rows whose video is already downloaded (+ file on disk) heal to COMPLETED automatically, and `startDownload` no-ops on an already-downloaded video (the UI snapshot can be stale; the DB-fresh row decides). The "0% Downloading + Downloaded 88.7 MB" duplicate card is gone
- **Stable queue order, guaranteed (v1.1.11):** every worker write to the task row (QUEUED/DOWNLOADING/progress/FAILED/COMPLETED) goes through ONE `saveTask` helper that preserves `queuedAt` and `localPath` — selection order survives the whole transfer, no reshuffling
- **The queue hang is FIXED at the root (v1.1.9):** the worker's UpdateFile collector never completed, so the worker never returned, the sequential gate never released, and the next video never started ("downloads stop after one / only work with parallel mode on") — the collector is now cancelled in the finally block, so every worker returns and the gate passes to the next QUEUED video
- Queue pump: a downloads-table observer re-enqueues any QUEUED row whose worker died (process death, service kill)
- Per-video notifications: each transfer owns its notification slot with live progress and Pause/Stop actions; on completion the SAME notification flips to "Downloaded: …" (Metrolist-style)
- **On-card controls (v1.1.9):** while a transfer runs, the Home card's download button is REPLACED by Pause + Stop buttons (Resume + Stop when paused) — in the list view AND the gallery view (the gallery's controls were previously wired to no-ops)
- Parallel mode available in Downloads settings (all queued files at once, shared bandwidth — moved from Advanced in v1.1.9)
- Progress tracking reported to Room DB every poll cycle
- Pause, Resume, Retry, Delete per download
- Stall detection: marks FAILED after 5 consecutive inactive polls
- Exponential backoff retry (30s base)
- Download path always read at enqueue time (not cached)
- Configurable download location via SAF folder picker
- Download-state self-healing (v1.1.7): COMPLETED rows whose file no longer exists on disk (deleted externally, cleared by Storage Management, TDLib cache eviction) are automatically reset to not-downloaded — the DB is reconciled against the real filesystem on every table change, on startup and on demand after cache clears, so re-download always works
- Stable queue order: rows carry a `queuedAt` timestamp and the Library download list sorts by it — items keep their place while downloading and the app knows which file was selected first (jarvis2f/telegram-files + Metrolist queue patterns)
- **The downloading list never drops a row (v1.1.10):** the Library's active-download join previously silently discarded tasks whose videos-table row was missing (mapNotNull over a strict join) — a card could "vanish" after a tab switch or pause. The join is now orphan-proof (a placeholder keeps the task visible and controllable), FAILED transfers appear with a Retry control instead of vanishing, the pause write-race is closed (a stopped worker never overwrites the PAUSED row), and a dead worker's DOWNLOADING row heals to PAUSED within ~10 s so returning to the tab always shows a truthful, resumable list
- State-aware notification buttons: a notification that outlived its worker (ghost "downloading" card) just dismisses instead of pretending to pause/stop a dead transfer; the completed card posts on its own notification id so the FGS teardown can never resurrect the progress card
- Series-download cancel stability (v1.1.8): stopping/canceling E3–E5 can NEVER wipe E1/E2 — a completed copy is never recorded against TDLib's volatile cache path (the actual root cause: cache eviction during later downloads + the DB↔disk reconciliation loop healing the now-missing files); stopping an already-COMPLETED task is a no-op for the DB; legacy cache-path rows heal instantly

### Library
- **Downloads tab:** active downloads (stable selection order — rows never reshuffle while progressing) + downloaded videos with search, sort, bulk select
  - Sort chips row under the tab row (Series / Name / Newest / Size / Duration / Channel — Metrolist-style sorting tabs) + the full sort menu on the toolbar
  - List ↔ gallery view toggle with a smooth fade+scale AnimatedContent transition
  - Bulk select: long-press, select all, delete selected, pause/resume selected
- **Saved tab (रक्षणम् / Save For Later):** ONE merged list — the old "Favorites" and "Watch Later" sections were merged into a single रक्षणम् (Save For Later) action everywhere (long-press sheet on Home and Library); legacy rows from both tables appear and dedupe
- **History tab:** context-aware rows joined with the full video record — Play only when the file is on the device, otherwise a Download (re-fetch) action; Share offers the actual FILE (only when present) or the Telegram link, plus Copy link; long-press multi-select for bulk sharing (files via ACTION_SEND_MULTIPLE + links in text); sorting (newest/oldest/name)
- **Local tab (v1.1.7):** VLC-style device video import — Import files (SAF multi-picker), Import folder (walked tree), or Import all device videos (MediaStore, permission-gated). Reference URIs only, nothing is copied; every imported video plays through the same player via the external_ route
- Empty state shown per tab

### Settings (v1.1.8 — Metrolist structure)
- The main Settings screen is a clean SEARCHABLE LIST OF CATEGORY ROWS — every category opens its own dedicated sub-screen ("it will not show directly in settings same as Metrolist … and same with all the settings")
- Account, Sources, Player, Haptics, Downloads, Storage, Appearance, Language, Updates, Advanced, Request, About + Sign Out — one row each, deep-linked to their screens
- Player settings now include Use External Player: a toggle + a picker of the video players installed on the device (or Ask every time) — when ON, every video opens in the chosen external player app (FileProvider URI for downloads, Telegram link otherwise); switch it off to return to the built-in player
- **External player done right (v1.1.9):** the manifest declares the `<queries>` intent so the picker lists EVERY video-capable app on the device (not just Photos); the "Use External Player" gate resolves videos from the catalog OR the Room DB (Library/search entries too) and not-downloaded videos download first, then open in the chosen app; the "Open in (other app)" dialog has a **Remember my choice** tick and the remembered app is changeable in Player Settings → "Open in other app (selection)"
- Storage Management (one screen for ALL storage things — Metrolist): stats (downloaded files, downloads used, cache size), the Save-to-Gallery toggle (moved in), granular clearing with Apply (cache / thumbnails / player cache / downloads), Clear Log Files (v1.1.9), Telegram reset hidden under More Options
- **Force Telegram Reset = full local wipe (v1.1.9):** TDLib database + every app table (watch history, watch progress, favorites, watch-later, video metadata, download rows) + the persisted search history — sign-out and sign-in starts genuinely clean (the app history and search history no longer survive it)
- Updates screen: current version, Check for Updates, the ALL-VERSIONS changelog (every release's notes as SCROLLABLE cards — Metrolist's changelog over all versions), and Share this APK (copies the installed APK into cache and offers it via FileProvider) — **the v1.1.9 "crash-proofing" missed the real crash (found in user logs, v1.1.10): a nested `verticalScroll` Text inside a LazyColumn item gets INFINITE height constraints and throws the moment the changelog list renders — that modifier is removed; every fetch stays guarded + timeout-bound and the changelog re-syncs fresh on every open**
- **Show-in-Gallery deep link (v1.1.9):** when Download Location is locked (gallery off), the hint shows a "Show in Gallery →" hyperlink that opens Storage Management scrolled to the toggle and highlights it for 2 seconds
- Appearance screen: System / Light / Dark theme, Expressive/Glass style, 9 accent tints + यादृच्छिक (Random) per-video dynamic theming
- Language screen (10 languages, Hindi default) — **one-tap switch (v1.1.10):** the language stores are fully written BEFORE the activity recreates, so the first tap changes the app language and the checkmark together (the old flow recreated while the DataStore write was still in flight and needed a second tap)
- Advanced Settings: search-history size, global search (Beta), custom aspect ratios — the parallel-downloads toggle moved to Downloads settings and the player-control layout + subtitle appearance moved to Player settings (v1.1.9, per request)
- Sign Out with confirmation
- Background auto-subscribe: if the user is not a member of the default source channel, the app joins it silently via TDLib — no popup (the join popup now only appears as a last-resort fallback if the silent join fails)

### Continuous Logging + Crash Reporting (v1.1.9 — 5 modules)

A professional, always-on diagnostics pipeline — "catch the crash → save locally → send on the next app open":

1. **ContinuousLogger** (`util/ContinuousLogger.kt`) — a singleton rotating file logger writing to `filesDir/hasikit_logs/app_log_0.txt`: all writes dispatched to `Dispatchers.IO` through a single writer channel; rotation at 2 MB (shift 0→1→2→3, delete the oldest, max 3 files); every line carries a datetime stamp. Every user action/touch and every key pipeline event (downloads, playback, search, settings, external hand-offs) lands in the file — the log SHOWS what happened and when, no debugging needed.
2. **Global Crash Interceptor** (in `HasikitApp`) — overrides the default `UncaughtExceptionHandler`: on a crash it writes the exact StackTrace (+ a logcat tail) to ContinuousLogger with the `[CRASH]` tag, sets `has_pending_crash = true` in SharedPreferences, then hands the exception to the default handler so the app closes properly. The whole interceptor is wrapped in try/catch and fails silently — a broken logger can never cause a crash loop. (Reality: no network request can be sent at the moment of a crash — the OS kills the process too fast; that is why the send happens on the NEXT open.)
3. **Startup Crash Prompt** (`util/CrashPromptDialog.kt`) — on launch, if the flag is set: a Compose AlertDialog — "App crashed last time. Send error logs to the developer?" — consent-first; the flag clears after send/dismiss.
4. **TDLib Sender + Zipper** (`util/LogSender.kt`) — zips every `.txt` in `hasikit_logs` into `hasikit_logs.zip` in cacheDir, sends it to the maintainer bot via `SearchPublicChat("@hasikit_m_bot")` → `SendMessage` with `InputMessageDocument(InputFileLocal)` — all asynchronous in a coroutine — and deletes the zip after sending. (v1.1.10: the destination is the BOT chat — the previous `@trixsearch` target was the user's own account, so zips silently landed in Saved Messages. The destination is also logged into the log file itself as proof.)
5. **Manual Attach-Logs** — the maintainer chat's paperclip menu now offers "Attach current logs (zip)" (fires Module 4 directly), and Storage Management has a **Clear Log Files** button with live size readout.

ProGuard note: release stack traces in the logs are obfuscated — deobfuscate them with the `mapping.txt` R8 emits next to every release APK.

### In-App Updates
- Checks the GitHub `releases/latest` feed — the updater ALWAYS offers the newest release directly: a user on 1.1.6 when 1.2.0 is out jumps straight to 1.2.0, never forced through intermediate versions
- Soft prompt for minor bumps (dismissible), forced dialog for major version changes
- Throttled checks: every 2 hours while the app is alive (≈12 checks a day), on day change, on cold start, and on every explicit tap
- The Updates screen's changelog reads the whole `releases` feed — every published version's notes, in a scrollable list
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

Cross-cutting (v1.1.9) →  ContinuousLogger (rotating file logs)
                         Crash Interceptor (Application)
                         LogSender (TDLib → developer chat)
                         ExternalPlayerStore (remember-my-choice)
```

Key architectural decisions:

- **Repository Pattern** — all data access goes through domain repository interfaces
- **Hilt DI** — ViewModels, Repositories, DownloadManager, and Player are all injected
- **WorkManager Downloads** — download workers survive app kills and device reboots
- **TDLib Integration Layer** — auth, channel loading, media fetch, and file download are isolated in `telegram/`
- **Media3 Singleton Player** — `HasikitPlayer` is a Hilt singleton that survives screen navigation
- **DataStore Preferences** — settings stored in `hasikit_settings` DataStore, shared across ViewModels
- **Room Database** — 7 tables covering all persistent state (see below)
- **Self-healing download manager** — the manager owns a continuous DB ↔ disk reconciliation loop (phantom "already downloaded" rows heal automatically; v1.1.8 hardening: the volatile TDLib cache path is never recorded as a permanent download, and a stop on a COMPLETED task never resets it)
- **Sequential download gate with WORKER LIFETIME hygiene (v1.1.9)** — every worker returns from `doWork` (its event collector is cancelled in the finally block) so the fair mutex actually releases and the next QUEUED video starts — the root-cause fix for the "downloads stop after one" bug
- **Continuous logging + crash reporting (v1.1.9)** — the 5-module pipeline described above: `ContinuousLogger` (rotating 2 MB × 3 files in `filesDir/hasikit_logs/`), the crash interceptor in `HasikitApp`, the startup consent prompt, the TDLib zip-sender to @trixsearch, and the manual attach-logs entry point; `DiagLog` (the v1.1.8 playback ring buffer) now feeds the same file — one pipeline, one call site (DRY). v1.1.12 adds the in-app **Logs viewer** (Settings → Advanced → Logs: browse the rotating files, view their tail in-app, share the timestamped `hasikitlogs<date><time>.zip`, send it to @hasikit_m_bot, clear) — Metrolist-style on-device log management
- **External player store (v1.1.9)** — one DataStore-backed choice (`use_external_player` + `external_player_package`) shared by the NavGraph gate, the Open-with dialog's remember-my-choice tick, and the Player-settings selection row; the manifest's `<queries>` declaration makes every video app visible to the picker
- **Session-scoped search state (v1.1.9)** — the search query lives in the NavGraph-scoped HomeViewModel, so results survive tab switches; result ranking is stable across downloads (Telegram-first merge)
- **RandomThemeBus** — a StateFlow the whole app theme follows in Random accent mode; every video start rolls a hash-stable accent
- **Metrolist settings structure (v1.1.8)** — the main settings screen renders category ROWS; each category is a dedicated Navigation Compose destination that reuses the SAME section composables (one implementation, two layouts) — `ui/screens/settings/SettingsSubScreens.kt`
- **VLC-parity player sheets (v1.1.8)** — the merged Audio+Subtitles sheet, the jump-to-time dialog and the equalizer sheet live in `ui/screens/player/VlcPlayerSheets.kt`; the equalizer DSP wrapper is `player/EqualizerController.kt`
- **Diagnostic ring buffer + code map (v1.1.8→v1.1.9)** — `util/DiagLog.kt` records the playback pipeline's key events and ALSO mirrors every line into the persistent ContinuousLogger; the debug-report TEXT FILE the maintainer chat auto-attaches (`util/FeedbackReporter.kt`) carries it all
- **Background auto-subscribe (v1.1.8)** — the default source channel is joined silently via TDLib when the user is not a member (no popup unless the silent join fails)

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
│   ├── HasikitPlayer.kt    # Media3 ExoPlayer singleton with all playback logic
│   ├── ControlLayout.kt    # Player control layout model (id-serialised, user-editable)
│   ├── EqualizerController.kt  # v1.1.8: VLC-style audio equalizer (presets + bands)
│   └── SeekThumbnailEngine.kt  # scrub preview frames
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
│   │   ├── chat/         # MaintainerChatScreen (debug-report .txt auto-send)
│   │   ├── home/         # HomeScreen, HomeViewModel, VideoCardMenu (रक्षणम् sheet)
│   │   ├── library/      # LibraryScreen (Downloads / रक्षणम् Saved / History)
│   │   ├── player/       # PlayerScreen, GestureLayer, PlayerControls, SeekOverlay, SubtitleOverlay, VlcPlayerSheets (merged A/V sheet, jump-to-time, equalizer)
│   │   ├── request/      # RequestContentScreen
│   │   ├── search/       # SearchScreen
│   │   └── settings/     # SettingsScreen (category rows), SettingsSubScreens (per-category screens), UpdatesSettingsScreen (all-version changelog + Share APK), StorageManagementScreen, AdvancedSettingsScreen, SubtitleAppearanceScreen, LanguageScreen
│   └── theme/            # Color, Theme, Type
│
├── update/               # AppUpdateChecker (releases/latest + releases history), UpdateApkManager, UpdateDialog
│
├── di/
│   ├── telegram/         # TelegramModule
│   ├── DatabaseModule.kt
│   └── RepositoryModule.kt
│
├── util/
│   ├── DiagLog.kt        # v1.1.8: playback diagnostic ring buffer + PlaybackCodeMap
│   ├── FeedbackReporter.kt # v1.1.8: debug report → text FILE (code map + diagnostics + stack)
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
- 🔜 Firebase Remote Config (version checking, force updates)
- 🔜 Smart recommendations
- 🔜 Adaptive streaming quality selection
- 🔜 Desktop / Linux / Web support

> Chromecast support, custom subtitle font import (.ttf) and the
> equalizer / bass / presets shipped in v1.1.13–v1.1.15 (Chromecast is a
> beta opt-in: Player Settings → Chromecast).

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

This project is open source and Free for Non Profit, you can take permissions for the Profit use and all copyrights are currently under [@trixsearch](https://github.com/trixsearch)

---

*Built by [@trixsearch](https://github.com/trixsearch)*
