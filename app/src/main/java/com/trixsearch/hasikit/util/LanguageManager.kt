package com.trixsearch.hasikit.util

import android.content.Context
import android.content.res.Configuration
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

// v1.1.2: shared DataStore (LanguagePrefs.kt) so MainActivity can observe the same
// store and re-provide the language CompositionLocal without a restart.
private val KEY_LANGUAGE = APP_LANGUAGE_KEY

enum class AppLanguage(val code: String, val displayName: String, val nativeName: String) {
    SYSTEM("system", "System Default", "System Default"),
    ENGLISH("en", "English", "English"),
    HINDI("hi", "Hindi", "हिन्दी"),
    MARATHI("mr", "Marathi", "मराठी"),
    TAMIL("ta", "Tamil", "தமிழ்"),
    TELUGU("te", "Telugu", "తెలుగు"),
    KANNADA("kn", "Kannada", "ಕನ್ನಡ"),
    MALAYALAM("ml", "Malayalam", "മലയാളം"),
    GUJARATI("gu", "Gujarati", "ગુજરાતી"),
    PUNJABI("pa", "Punjabi", "ਪੰਜਾਬੀ"),
    BENGALI("bn", "Bengali", "বাংলা");

    companion object {
        fun fromCode(code: String): AppLanguage =
            entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

@Singleton
class LanguageManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val selectedLanguage: Flow<AppLanguage> = context.appLanguageDataStore.data
        .map { prefs -> AppLanguage.fromCode(prefs[KEY_LANGUAGE] ?: AppLanguage.SYSTEM.code) }

    suspend fun setLanguage(language: AppLanguage) {
        context.appLanguageDataStore.edit { it[KEY_LANGUAGE] = language.code }
        // Also persist to SharedPreferences for attachBaseContext (pre-Hilt)
        context.getSharedPreferences("hasikit_lang_prefs", android.content.Context.MODE_PRIVATE)
            .edit().putString("app_language_code", language.code).apply()
    }

    /** Apply locale to a Context — call from Activity.attachBaseContext */
    fun applyLocale(base: Context, language: AppLanguage): Context {
        if (language == AppLanguage.SYSTEM) return base
        val locale = Locale(language.code)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
