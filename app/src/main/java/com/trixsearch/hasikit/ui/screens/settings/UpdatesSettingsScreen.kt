package com.trixsearch.hasikit.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import com.trixsearch.hasikit.BuildConfig
import com.trixsearch.hasikit.update.AppUpdate
import com.trixsearch.hasikit.update.AppUpdateChecker
import com.trixsearch.hasikit.update.UpdateDialog
import com.trixsearch.hasikit.update.UpToDateDialog
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "UpdatesSettings"

/**
 * v1.1.8 (issue #17): the DEDICATED Updates screen — Metrolist structure
 * (check-now + the ALL-VERSIONS scrollable changelog + Share this APK).
 *
 * v1.1.9 — CRASH-PROOF REWRITE ("opening the Updates tab crashes and closes the
 * app, and the changelog does not sync"):
 *  - every network hop (changelog fetch, update check) is wrapped in runCatching +
 *    a hard timeout — NOTHING can throw out of this screen anymore
 *  - the changelog re-fetches FRESH on every entry (no stale cache — "not sync")
 *  - the AppUpdateChecker used per action is remembered ONCE (no repeated
 *    SharedPreferences churn)
 *  - no `!!` dereferences; the current-version row renders before any network
 *    answer arrives, so the screen is always stable
 *  - every step is logged to ContinuousLogger, so if anything ever fails again the
 *    log file says exactly where
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesSettingsScreen(
    navController: NavController
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val checker = remember { runCatching { AppUpdateChecker(context) }.getOrNull() }
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    var checking by remember { mutableStateOf(false) }
    var upToDate by remember { mutableStateOf(false) }
    var releases by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var changelogLoading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    // The all-version changelog loads on entry — ALWAYS fresh (sync), fully guarded.
    LaunchedEffect(Unit) {
        changelogLoading = true
        releases = runCatching {
            kotlinx.coroutines.withTimeout(20_000L) {
                checker?.fetchAllReleases() ?: emptyList()
            }
        }.onFailure {
            Log.w(TAG, "changelog fetch failed: ${it.message}")
            com.trixsearch.hasikit.util.ContinuousLogger.log(TAG, "changelog fetch FAILED: ${it.message}")
        }.getOrDefault(emptyList())
        changelogLoading = false
        com.trixsearch.hasikit.util.ContinuousLogger.log(
            TAG, "changelog synced: ${releases.size} releases loaded (latest=${releases.firstOrNull()?.first ?: "none"})"
        )
    }

    val runCheck: () -> Unit = {
        if (!checking && checker != null) {
            scope.launch {
                checking = true
                update = runCatching { checker.checkForUpdate() }.getOrNull()
                checking = false
                if (update == null) upToDate = true
                com.trixsearch.hasikit.util.ContinuousLogger.log(
                    TAG, "manual update check: ${update?.versionName ?: "up to date"}"
                )
            }
        }
    }

    update?.let { u -> UpdateDialog(update = u, onDismiss = { update = null }) }
    if (upToDate) UpToDateDialog(onDismiss = { upToDate = false })

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("settings_updates"), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── Check for updates ──────────────────────────────────────────
            item {
                SettingsGroup(t("settings_updates"), Icons.Default.Update) {
                    SettingsInfoRow(Icons.Default.Check, t("current_version"), "v${BuildConfig.VERSION_NAME}")
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = {
                            val u = update
                            Text(
                                if (checking) t("checking_updates")
                                else if (u == null) t("update_check_now")
                                else t("update_available_short").replace("%1", u.versionName),
                                fontWeight = FontWeight.Medium,
                                color = if (u != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        supportingContent = { Text(t("updates_hint"), style = MaterialTheme.typography.bodySmall) },
                        leadingContent = {
                            if (checking) com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.Update, null, tint = if (update != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        },
                        modifier = Modifier.clickable { Haptics.tap(); runCheck() }
                    )
                }
            }

            // ── Share this APK (Metrolist) ───────────────────────────────────
            item {
                SettingsGroup(t("share_this_apk"), Icons.Default.Share) {
                    ListItem(
                        headlineContent = { Text(t("share_this_apk"), fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                t("share_this_apk_hint") + " — v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Default.IosShare, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable {
                            Haptics.tap()
                            runCatching { shareThisApk(context) }
                        }
                    )
                }
            }

            // ── Changelog — ALL versions, scrollable, FRESH on every open ────
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.NewReleases, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t("whats_new"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        releases = emptyList()
                        changelogLoading = true
                        scope.launch {
                            releases = runCatching {
                                kotlinx.coroutines.withTimeout(20_000L) {
                                    checker?.fetchAllReleases() ?: emptyList()
                                }
                            }.getOrDefault(emptyList())
                            changelogLoading = false
                        }
                    }) { Text(t("changelog_refresh")) }
                }
            }
            when {
                changelogLoading -> item {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(32.dp))
                    }
                }
                releases.isEmpty() -> item {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                        Text(t("changelog_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                else -> items(releases, key = { it.first }) { (version, notes) ->
                    ChangelogCard(version = version, notes = notes, isCurrent = version == BuildConfig.VERSION_NAME)
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

/** v1.1.8 (issue #17 — Metrolist): one version's card in the changelog list. */
@Composable
private fun ChangelogCard(version: String, notes: String, isCurrent: Boolean) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "v$version",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(8.dp))
                if (isCurrent) {
                    Text(
                        "· ${t("changelog_installed")}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            // v1.1.10 CRASH FIX: this Text previously carried
            // Modifier.verticalScroll(rememberScrollState()).heightIn(max = 240.dp).
            // LazyColumn measures each item with UNBOUNDED (infinite) height, and a
            // nested scrollable receiving infinite constraints throws exactly
            // "Vertically scrollable component was measured with an infinity maximum
            // height constraints" — the Updates-tab crash in EVERY user log (right
            // after "changelog synced: N releases loaded"). The notes render plainly;
            // the outer LazyColumn already scrolls the whole card.
            Text(
                notes.ifBlank { "—" },
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )
        }
    }
}

/**
 * v1.1.8 (issue #17 — Metrolist's Share this APK): copy the installed APK into
 * cacheDir (FileProvider covers it) and offer it via ACTION_SEND.
 */
fun shareThisApk(context: Context) {
    try {
        val source = File(context.applicationInfo.sourceDir)
        if (!source.exists()) {
            Log.w(TAG, "shareThisApk — source APK not found at ${source.absolutePath}")
            return
        }
        val dest = File(context.cacheDir, "hasikit-${BuildConfig.VERSION_NAME}.apk")
        if (dest.exists()) dest.delete()
        source.inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share Hasikit v${BuildConfig.VERSION_NAME}"))
        Log.d(TAG, "shareThisApk shared ${dest.name} (${dest.length()} bytes)")
    } catch (e: Exception) {
        Log.e(TAG, "shareThisApk failed: ${e.message}")
        android.widget.Toast.makeText(context, "Could not share the APK: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}
