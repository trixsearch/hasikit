package com.trixsearch.hasikit.ui.screens.settings

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.trixsearch.hasikit.util.AppLanguage
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.LanguageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LanguageViewModel @Inject constructor(
    private val languageManager: LanguageManager
) : ViewModel() {

    // v1.1.4: HINDI default (request) — a stored choice always wins
    val selectedLanguage: StateFlow<AppLanguage> = languageManager.selectedLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppLanguage.HINDI)

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { languageManager.setLanguage(language) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageScreen(
    navController: NavController,
    viewModel: LanguageViewModel = hiltViewModel()
) {
    val selected by viewModel.selectedLanguage.collectAsState()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(com.trixsearch.hasikit.util.t("settings_language"), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(AppLanguage.entries) { language ->
                ListItem(
                    headlineContent = {
                        // v1.1.4: "fully translated" badge removed — every offered
                        // language has a complete dictionary now.
                        Text(language.nativeName, fontWeight = FontWeight.Medium)
                    },
                    supportingContent = {
                        if (language.nativeName != language.displayName)
                            Text(language.displayName, style = MaterialTheme.typography.bodySmall)
                    },
                    trailingContent = {
                        if (selected == language) {
                            Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    modifier = Modifier.clickable {
                        Haptics.tap()
                        // v1.1.4 single-click fix: write the SharedPreferences SYNCHRONOUSLY
                        // first, THEN trigger the async DataStore write and recreate —
                        // attachBaseContext reads the prefs file during recreate and the
                        // previous order lost the race (second tap was needed).
                        context.getSharedPreferences("hasikit_lang_prefs", android.content.Context.MODE_PRIVATE)
                            .edit().putString("app_language_code", language.code).commit()
                        viewModel.setLanguage(language)
                        // Recreate activity so locale applies immediately
                        (context as? Activity)?.recreate()
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}
