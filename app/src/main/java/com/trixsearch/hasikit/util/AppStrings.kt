package com.trixsearch.hasikit.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration

/**
 * v1.1.2: WORKING in-app language switching.
 *
 * Why: every user-visible string in this app is written inline in Kotlin, so the
 * existing locale switch (attachBaseContext) changed the Android Configuration but
 * NOTHING in the UI — no translated resources exist to pick up. Choosing Hindi
 * therefore "did nothing".
 *
 * This layer provides an in-app dictionary driven by a CompositionLocal, so picking
 * a language in Settings re-renders the translated chrome INSTANTLY (no restart).
 * Hindi is fully covered; other languages fall back to English until their
 * dictionaries are filled in (documented in IMPLEMENTATION_NOTES).
 */

val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.SYSTEM }

/** Translation lookup — composable so it reads the current language from the CompositionLocal. */
@Composable
fun t(key: String): String {
    val lang = LocalAppLanguage.current
    val map = AppStrings.dictionaries[lang.code]
    return map?.get(key) ?: AppStrings.EN[key] ?: key
}

/** Non-composable lookup for call sites outside composition (adapters, notifications). */
fun tStatic(lang: AppLanguage, key: String): String =
    AppStrings.dictionaries[lang.code]?.get(key) ?: AppStrings.EN[key] ?: key

object AppStrings {

    /** English — the canonical key table. */
    val EN: Map<String, String> = mapOf(
        // Navigation
        "nav_home" to "Home",
        "nav_library" to "Library",
        "nav_settings" to "Settings",
        // Home
        "search_hint" to "Search videos…",
        "recent_searches_clear" to "Clear",
        "all_channels" to "All Channels",
        "all_sources" to "All Sources",
        "section_continue" to "Continue Watching",
        "section_recent" to "Recently Added",
        "section_downloads" to "Downloads",
        "section_all" to "All Videos",
        "results_for" to "Results for \"%1\"",
        "no_videos_found" to "No videos found for \"%1\"",
        "searching" to "Searching Telegram…",
        "loading_more" to "Loading more videos…",
        "request_content" to "Request Content",
        "list_view" to "List View",
        "gallery_view" to "Gallery View",
        // Library
        "tab_downloads" to "Downloads",
        "tab_saved" to "Saved",
        "tab_history" to "History",
        "library_downloading" to "Downloading",
        "library_queued" to "Queued — waiting for the current download to finish",
        "library_paused" to "Paused",
        "sort_by" to "Sort by",
        "no_watch_history" to "No watch history",
        "watch_history_hint" to "Videos you watch will appear here",
        "nothing_saved" to "Nothing saved yet",
        "nothing_saved_hint" to "Long-press a video to add it to Favorites or Watch Later",
        "favorites" to "Favorites",
        "watch_later" to "Watch Later",
        // Settings
        "settings_account" to "Account",
        "settings_sources" to "Telegram Sources",
        "settings_player" to "Player",
        "settings_downloads" to "Downloads",
        "settings_appearance" to "Appearance",
        "settings_language" to "Language",
        "settings_advanced" to "Advanced Settings",
        "settings_about" to "About",
        "settings_sign_out" to "Sign Out",
        // Common buttons
        "close" to "Close",
        "cancel" to "Cancel",
        "retry" to "Retry",
        "join_channels" to "Join our Channels",
        "talk_to_maintainer" to "Talk to Maintainer",
        // Info dialog
        "info_title" to "Info",
        "open_link" to "Open Link",
        "channel" to "Channel",
        "size" to "Size",
        "duration" to "Duration"
    )

    /** Hindi — complete translation of the keys above. */
    private val HI: Map<String, String> = mapOf(
        // Navigation
        "nav_home" to "होम",
        "nav_library" to "लाइब्रेरी",
        "nav_settings" to "सेटिंग्स",
        // Home
        "search_hint" to "वीडियो खोजें…",
        "recent_searches_clear" to "साफ़ करें",
        "all_channels" to "सभी चैनल",
        "all_sources" to "सभी सोर्स",
        "section_continue" to "देखना जारी रखें",
        "section_recent" to "हाल में जोड़े गए",
        "section_downloads" to "डाउनलोड",
        "section_all" to "सभी वीडियो",
        "results_for" to "\"%1\" के परिणाम",
        "no_videos_found" to "\"%1\" के लिए कोई वीडियो नहीं मिला",
        "searching" to "टेलीग्राम में खोजा जा रहा है…",
        "loading_more" to "और वीडियो लोड हो रहे हैं…",
        "request_content" to "कंटेंट का अनुरोध करें",
        "list_view" to "लिस्ट व्यू",
        "gallery_view" to "गैलरी व्यू",
        // Library
        "tab_downloads" to "डाउनलोड",
        "tab_saved" to "सेव किए गए",
        "tab_history" to "हिस्ट्री",
        "library_downloading" to "डाउनलोड हो रहा है",
        "library_queued" to "कतार में — मौजूदा डाउनलोड पूरा होने की प्रतीक्षा",
        "library_paused" to "रुका हुआ",
        "sort_by" to "क्रमबद्ध करें",
        "no_watch_history" to "कोई देखने का इतिहास नहीं",
        "watch_history_hint" to "आप जो वीडियो देखते हैं वे यहाँ दिखेंगे",
        "nothing_saved" to "अभी कुछ सेव नहीं है",
        "nothing_saved_hint" to "वीडियो को फेवरेट या बाद में देखें में जोड़ने के लिए देर तक दबाए रखें",
        "favorites" to "फेवरेट",
        "watch_later" to "बाद में देखें",
        // Settings
        "settings_account" to "खाता",
        "settings_sources" to "टेलीग्राम सोर्स",
        "settings_player" to "प्लेयर",
        "settings_downloads" to "डाउनलोड",
        "settings_appearance" to "दिखावट",
        "settings_language" to "भाषा",
        "settings_advanced" to "एडवांस सेटिंग्स",
        "settings_about" to "ऐप के बारे में",
        "settings_sign_out" to "साइन आउट",
        // Common buttons
        "close" to "बंद करें",
        "cancel" to "रद्द करें",
        "retry" to "पुनः प्रयास करें",
        "join_channels" to "हमारे चैनल से जुड़ें",
        "talk_to_maintainer" to "मेंटेनर से बात करें",
        // Info dialog
        "info_title" to "जानकारी",
        "open_link" to "लिंक खोलें",
        "channel" to "चैनल",
        "size" to "आकार",
        "duration" to "अवधि"
    )

    val dictionaries: Map<String, Map<String, String>> = mapOf(
        "hi" to HI
        // Additional languages (mr/ta/te/…) fall back to English until translated —
        // add their dictionaries here to enable them.
    )

    /** True when the given language has a dictionary (used by the language screen badge). */
    fun isTranslated(language: AppLanguage): Boolean = dictionaries.containsKey(language.code)
}
