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

// v1.1.5: HINDI first, ENGLISH second (request: "Since app language is by default
// Hindi, hindi is on the top and english in the second choice") — the enum order is
// exactly the order the Language screen lists the choices; SYSTEM follows.
enum class AppLanguage(val code: String, val displayName: String, val nativeName: String) {
    HINDI("hi", "Hindi", "हिन्दी"),
    ENGLISH("en", "English", "English"),
    SYSTEM("system", "System Default", "System Default"),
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
    // v1.1.4: HINDI is the app default (request: "By default put the whole App in
    // Hindi language only") — a stored choice always wins.
    val selectedLanguage: Flow<AppLanguage> = context.appLanguageDataStore.data
        .map { prefs -> AppLanguage.fromCode(prefs[KEY_LANGUAGE] ?: AppLanguage.HINDI.code) }

    suspend fun setLanguage(language: AppLanguage) {
        context.appLanguageDataStore.edit { it[KEY_LANGUAGE] = language.code }
        // Also persist to SharedPreferences for attachBaseContext (pre-Hilt).
        // v1.1.4: COMMIT (synchronous) instead of apply() — the language screen
        // recreates the activity right after this returns, and attachBaseContext
        // reads this file; the previous async apply() sometimes lost the race and
        // needed a second tap (request: "sometimes I need to click a language 2
        // times to change app language").
        context.getSharedPreferences("hasikit_lang_prefs", Context.MODE_PRIVATE)
            .edit().putString("app_language_code", language.code).commit()
    }

    /**
     * v1.1.4: synchronous-only write for callers that recreate immediately (the
     * login screen's Hindi/English toggle) — the DataStore write follows async.
     */
    fun setLanguageSync(language: AppLanguage) {
        context.getSharedPreferences("hasikit_lang_prefs", Context.MODE_PRIVATE)
            .edit().putString("app_language_code", language.code).commit()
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
