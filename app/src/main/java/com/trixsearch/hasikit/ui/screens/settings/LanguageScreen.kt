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

    /**
     * v1.1.10 double-tap fix: onApplied runs only AFTER both stores (DataStore +
     * SharedPreferences) have actually been written, so the caller can recreate()
     * with the guarantee that the new language is already in effect. The v1.1.9 flow
     * recreated IMMEDIATELY while the DataStore write was still in flight — the
     * recreated activity read the OLD language and the user had to tap a second time.
     */
    fun setLanguage(language: AppLanguage, onApplied: () -> Unit = {}) {
        viewModelScope.launch {
            languageManager.setLanguage(language)
            onApplied()
        }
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
                        // v1.1.10: ONE tap changes the language, guaranteed. The write
                        // (DataStore + SharedPreferences commit) completes BEFORE the
                        // activity recreates, so attachBaseContext and the DataStore-
                        // driven strings both read the NEW language on the first try —
                        // no second tap needed anymore.
                        viewModel.setLanguage(language) {
                            (context as? Activity)?.recreate()
                        }
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}
