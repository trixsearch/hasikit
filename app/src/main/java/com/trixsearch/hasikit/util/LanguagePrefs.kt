package com.trixsearch.hasikit.util

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

/**
 * v1.1.2: shared language DataStore — one instance for LanguageManager (writes),
 * MainActivity (CompositionLocal provider) and the Language screen (reads).
 */
val Context.appLanguageDataStore by preferencesDataStore(name = "hasikit_language")
val APP_LANGUAGE_KEY = stringPreferencesKey("app_language")
