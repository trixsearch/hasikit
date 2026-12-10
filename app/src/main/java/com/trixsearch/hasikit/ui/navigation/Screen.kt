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
    object RequestContent : Screen("request_content")
    // v1.1.3: in-app chat with the maintainer bot (replaces the external t.me link)
    object MaintainerChat : Screen("maintainer_chat")
    object Language : Screen("language")
    // Advanced Settings sub-screen for dangerous/advanced options
    object AdvancedSettings : Screen("advanced_settings")
    // Storage Management sub-screen under Advanced Settings
    object StorageManagement : Screen("storage_management")
    // v1.1.6: subtitle appearance customization (background/radius/border/shadow/color/size)
    object SubtitleAppearance : Screen("subtitle_appearance")
    object Player : Screen("player/{videoId}") {
        fun createRoute(videoId: String): String {
            val encoded = URLEncoder.encode(videoId, "UTF-8")
            return "player/$encoded"
        }
        fun decodeId(raw: String): String = URLDecoder.decode(raw, "UTF-8")
    }
}
