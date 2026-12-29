package com.trixsearch.hasikit.ui.navigation

import java.net.URLDecoder
import java.net.URLEncoder

sealed class Screen(val route: String) {
    // Dedicated splash destination — session restore happens behind it (PDF login-flash fix)
    object Splash : Screen("splash")
    object Home : Screen("home")
    object Search : Screen("search")
    object Library : Screen("library")
    object Settings : Screen("settings")
    object Auth : Screen("auth")
    // v1.1.19: optional ?q= prefill — "no results → Request Content" carries the
    // search query into the content-name field.
    object RequestContent : Screen("request_content?q={q}") {
        fun plainRoute(): String = "request_content"
        fun prefillRoute(query: String): String =
            "request_content?q=" + URLEncoder.encode(query, "UTF-8")
    }
    // v1.1.3: in-app chat with the maintainer bot (replaces the external t.me link)
    object MaintainerChat : Screen("maintainer_chat")
    object Language : Screen("language")
    // Advanced Settings sub-screen for dangerous/advanced options
    object AdvancedSettings : Screen("advanced_settings")
    // v1.1.12: in-app log viewer (Metrolist log parity) — under Advanced Settings
    object Logs : Screen("logs")
    // Storage Management sub-screen under Advanced Settings.
    // v1.1.9: optional ?highlight=true — the Downloads settings "Show in Gallery"
    // hyperlink navigates here with the toggle pre-scrolled and highlighted 2 s.
    object StorageManagement : Screen("storage_management?highlight={highlight}") {
        /** Plain route (no highlight). */
        fun plainRoute(): String = "storage_management"

        /** Route with the gallery-toggle highlight request. */
        fun highlightRoute(): String = "storage_management?highlight=true"
    }
    // v1.1.6: subtitle appearance customization (background/radius/border/shadow/color/size)
    object SubtitleAppearance : Screen("subtitle_appearance")
    // v1.1.20: Sangam Drishya (Watch Together) settings.
    object WatchPartySettings : Screen("watchparty_settings")
    // v1.1.8 (issue #17 — Metrolist structure): dedicated per-category settings
    // sub-screens — the main Settings screen is a clean list of category rows.
    object AccountSettings : Screen("account_settings")
    object SourcesSettings : Screen("sources_settings")
    object PlayerSettings : Screen("player_settings")
    object DownloadsSettings : Screen("downloads_settings")
    object AppearanceSettings : Screen("appearance_settings")
    object AboutSettings : Screen("about_settings")
    // v1.1.8 (issue #17): all Update settings live in a dedicated Updates screen
    // (check-now + ALL-VERSIONS changelog + Share this APK — Metrolist structure)
    object UpdatesSettings : Screen("updates_settings")
    // v1.1.16: the समूह folder screen — opened OVER the search/home screen so
    // back returns to the list the folder was opened from.
    object SamuhFolder : Screen("samuh_folder/{key}?src={src}") {
        fun createRoute(key: String, source: String): String {
            val encoded = URLEncoder.encode(key, "UTF-8")
            return "samuh_folder/$encoded?src=$source"
        }

        fun decodeKey(raw: String): String = URLDecoder.decode(raw, "UTF-8")
    }
    object Player : Screen("player/{videoId}") {
        fun createRoute(videoId: String): String {
            val encoded = URLEncoder.encode(videoId, "UTF-8")
            return "player/$encoded"
        }
        fun decodeId(raw: String): String = URLDecoder.decode(raw, "UTF-8")
    }
}
