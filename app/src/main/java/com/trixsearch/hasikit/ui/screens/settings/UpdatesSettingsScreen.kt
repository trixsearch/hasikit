package com.trixsearch.hasikit.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.navigation.NavController
import com.trixsearch.hasikit.BuildConfig
import com.trixsearch.hasikit.update.AppUpdate
import com.trixsearch.hasikit.update.AppUpdateChecker
import com.trixsearch.hasikit.update.UpdateDialog
import com.trixsearch.hasikit.update.UpToDateDialog
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "UpdatesSettings"

/**
 * v1.1.12 — the Metrolist-style Updates screen (structure copied from Metrolist's
 * "Check for updates" panel, adapted to Hasikit):
 *
 *  1. APP UPDATE on top: current version + animated "Check now" row (the icon
 *     spins while checking) + the last successful check timestamp.
 *  2. Update settings: automatic-check toggle, update-notification toggle, and a
 *     deep link into Android's notification settings for Hasikit.
 *  3. Changelog as a POP-UP (Metrolist does NOT dump the notes inline — the row
 *     opens a dialog listing every release; click to view).
 *  4. Share this APK (kept from v1.1.8).
 *
 * Crash-proof since v1.1.9: every network hop runs in runCatching + timeout; the
 * screen renders fully before any answer arrives.
 */

/** v1.1.12: the Updates-screen toggles (DataStore-backed). */
object UpdatePrefsStore {
    val KEY_AUTO_CHECK = booleanPreferencesKey("auto_check_updates")
    val KEY_NOTIFY_UPDATE = booleanPreferencesKey("notify_update_available")

    fun autoCheck(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY_AUTO_CHECK] ?: true

    fun notifyUpdate(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY_NOTIFY_UPDATE] ?: false
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesSettingsScreen(
    navController: NavController
) {
    val context = LocalContext.current
    val checker = remember { runCatching { AppUpdateChecker(context) }.getOrNull() }
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    var checking by remember { mutableStateOf(false) }
    var upToDate by remember { mutableStateOf(false) }
    var showChangelog by remember { mutableStateOf(false) }
    // v1.1.12: releases load FRESH on entry (crash-proofed), shown in the pop-up.
    var releases by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var changelogLoading by remember { mutableStateOf(true) }

    // v1.1.12 (Metrolist parity): the toggles + their live values.
    val autoCheck by context.settingsDataStore.data
        .map { UpdatePrefsStore.autoCheck(it) }
        .collectAsState(initial = true)
    val notifyUpdate by context.settingsDataStore.data
        .map { UpdatePrefsStore.notifyUpdate(it) }
        .collectAsState(initial = false)
    // The last successful check timestamp (drives "Last checked: …").
    var lastCheckAt by remember { mutableStateOf(checker?.lastCheckAt() ?: -1L) }

    // The all-version changelog loads on entry — ALWAYS fresh (sync), fully guarded.
    LaunchedEffect(Unit) {
        changelogLoading = true
        releases = runCatching {
            kotlinx.coroutines.withTimeout(20_000L) {
                checker?.fetchAllReleases() ?: emptyList()
            }
        }.onFailure {
            android.util.Log.w(TAG, "changelog fetch failed: ${it.message}")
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
                checker.markCheckedNow()
                lastCheckAt = checker.lastCheckAt()
                checking = false
                if (update == null) upToDate = true
                com.trixsearch.hasikit.util.ContinuousLogger.log(
                    TAG, "manual update check: ${update?.versionName ?: "up to date"}"
                )
            }
        }
    }

    fun setToggle(key: androidx.datastore.preferences.core.Preferences.Key<Boolean>, value: Boolean) {
        scope.launch { context.settingsDataStore.edit { it[key] = value } }
    }

    update?.let { u -> UpdateDialog(update = u, onDismiss = { update = null }) }
    if (upToDate) UpToDateDialog(onDismiss = { upToDate = false })
    if (showChangelog) {
        ChangelogPopup(
            releases = releases,
            loading = changelogLoading,
            onDismiss = { showChangelog = false },
            onRefresh = {
                changelogLoading = true
                scope.launch {
                    releases = runCatching {
                        kotlinx.coroutines.withTimeout(20_000L) { checker?.fetchAllReleases() ?: emptyList() }
                    }.getOrDefault(emptyList())
                    changelogLoading = false
                }
            }
        )
    }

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
            // ── 1. APP UPDATE (Metrolist: the update option sits ON TOP) ─────────
            item {
                SettingsGroup(t("settings_updates"), Icons.Default.Update) {
                    SettingsInfoRow(Icons.Default.Check, t("current_version"), "v${BuildConfig.VERSION_NAME}")
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    // The animated check row — the icon SPINS while checking
                    // (Metrolist's check animation).
                    val rotation = rememberInfiniteTransition(label = "updateSpin")
                    val angle by rotation.animateFloat(
                        initialValue = 0f,
                        targetValue = 360f,
                        animationSpec = infiniteRepeatable(
                            tweenOf(1_200),
                            RepeatMode.Restart
                        ),
                        label = "updateSpinAngle"
                    )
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
                        supportingContent = {
                            Column {
                                Text(t("updates_hint"), style = MaterialTheme.typography.bodySmall)
                                // v1.1.12 (Metrolist parity): the last successful
                                // update check — "when did it last check?"
                                Text(
                                    t("last_check_prefix") + " " + formatLastCheck(lastCheckAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        leadingContent = {
                            if (checking) {
                                Icon(
                                    Icons.Default.Update, null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp).rotate(angle)
                                )
                            } else {
                                Icon(
                                    Icons.Default.Update, null,
                                    tint = if (update != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        modifier = Modifier.clickable { Haptics.tap(); runCheck() }
                    )
                }
            }

            // ── 2. Update settings (auto-check / update notification / Android) ──
            item {
                SettingsGroup(t("update_settings_group"), Icons.Default.Notifications) {
                    ToggleRow(
                        title = t("auto_check_updates"),
                        subtitle = t("auto_check_updates_hint"),
                        checked = autoCheck,
                        onChecked = { setToggle(UpdatePrefsStore.KEY_AUTO_CHECK, it) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ToggleRow(
                        title = t("notify_update_available"),
                        subtitle = t("notify_update_available_hint"),
                        checked = notifyUpdate,
                        onChecked = { setToggle(UpdatePrefsStore.KEY_NOTIFY_UPDATE, it) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    // Metrolist: direct link into Android's per-app notification settings.
                    ListItem(
                        headlineContent = { Text(t("android_notif_settings"), fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(t("android_notif_settings_hint"), style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(Icons.Default.Notifications, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.Launch, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.clickable {
                            Haptics.tap()
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                )
                            }
                        }
                    )
                }
            }

            // ── 3. Changelog — POP-UP, not inline (Metrolist: click to view) ──────
            item {
                SettingsGroup(t("whats_new"), Icons.Default.NewReleases) {
                    ListItem(
                        headlineContent = { Text(t("view_changelog"), fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            Text(
                                if (changelogLoading) t("changelog_loading")
                                else t("changelog_versions_loaded").replace("%1", releases.size.toString()),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = {
                            if (changelogLoading) {
                                com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.NewReleases, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        modifier = Modifier.clickable { Haptics.tap(); showChangelog = true }
                    )
                }
            }

            // ── 4. Share this APK (Metrolist) ───────────────────────────────────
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
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

/** Metrolist-style check animation spec helper (kept tiny — reuse everywhere). */
private fun tweenOf(durationMillis: Int) =
    androidx.compose.animation.core.tween<Float>(durationMillis = durationMillis, easing = LinearEasing)

/** "Last checked" — relative-ish formatting: never / today HH:mm / dd MMM yyyy.
 * @Composable because the "never" label goes through the translation layer. */
@Composable
private fun formatLastCheck(epochMs: Long): String {
    if (epochMs <= 0L) return t("last_check_never")
    val now = System.currentTimeMillis()
    val sameDay = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now)) ==
        SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(epochMs))
    return if (sameDay) {
        SimpleDateFormat("HH:mm", Locale.US).format(Date(epochMs))
    } else {
        SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(epochMs))
    }
}

/** v1.1.12 (DRY): one toggle row used by the two Updates-screen switches. */
@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
        leadingContent = { Icon(Icons.Default.Update, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = {
                Haptics.tap()
                onChecked(it)
            })
        }
    )
}

/**
 * v1.1.12 (Metrolist): the changelog POP-UP — the releases are NOT dumped inline
 * on the screen; "View changelog" opens this dialog with every version's notes
 * in a scrollable list. Current version is highlighted.
 */
@Composable
private fun ChangelogPopup(
    releases: List<Pair<String, String>>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.NewReleases, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(t("whats_new"), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                when {
                    loading -> Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(32.dp))
                    }
                    releases.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(t("changelog_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> releases.forEach { (version, notes) ->
                        val isCurrent = version == BuildConfig.VERSION_NAME
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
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
                                Spacer(Modifier.height(4.dp))
                                // v1.1.10 CRASH FIX (kept): NO nested verticalScroll
                                // inside the dialog's scrollable column — the notes
                                // render plainly, the dialog itself scrolls.
                                Text(
                                    notes.ifBlank { "—" },
                                    style = MaterialTheme.typography.bodySmall,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("got_it")) } },
        dismissButton = {
            TextButton(onClick = {
                Haptics.tap()
                onRefresh()
            }) { Text(t("changelog_refresh")) }
        }
    )
}

/**
 * v1.1.8 (issue #17 — Metrolist's Share this APK): copy the installed APK into
 * cacheDir (FileProvider covers it) and offer it via ACTION_SEND.
 */
fun shareThisApk(context: Context) {
    try {
        val source = File(context.applicationInfo.sourceDir)
        if (!source.exists()) {
            android.util.Log.w(TAG, "shareThisApk — source APK not found at ${source.absolutePath}")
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
        android.util.Log.d(TAG, "shareThisApk shared ${dest.name} (${dest.length()} bytes)")
    } catch (e: Exception) {
        android.util.Log.e(TAG, "shareThisApk failed: ${e.message}")
        android.widget.Toast.makeText(context, "Could not share the APK: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}
