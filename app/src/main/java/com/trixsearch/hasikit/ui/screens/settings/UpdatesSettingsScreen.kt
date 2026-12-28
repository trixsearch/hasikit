package com.trixsearch.hasikit.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import com.trixsearch.hasikit.update.ReleaseEntry
import com.trixsearch.hasikit.update.UpdateDialog
import com.trixsearch.hasikit.update.UpToDateDialog
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "UpdatesSettings"

/**
 * v1.1.13 — the Updates screen, now the EXACT Metrolist structure (copied from
 * MetrolistGroup/Metrolist androidApp's UpdatesScreen, adapted to Hasikit):
 *
 *  1. APP UPDATE on top — the status row (Metrolist's statusItem): icon reacts to
 *     state (Verified = current version · NewReleases = update pending · Error),
 *     the icon SPINS while checking (Metrolist's check animation), and tapping the
 *     row runs the check. The current version is right there in the description.
 *  2. General — automatic-check toggle, update-notification toggle, Android's
 *     notification settings deep link.
 *  3. Share this APK (kept from v1.1.8).
 *  4. CHANGELOG as a LIST of releases (Metrolist's "Changelogs" group) — the user's
 *     report: "you put all changelogs into one pop up, see how metrolist is putting
 *     a list of all changelogs and than clicking on each list it shows the
 *     description". Each release is its own row (version + date); tapping ONE row
 *     opens that release's notes in a bottom sheet (ReleaseNotesSheet) — never a
 *     single dump of every version's notes.
 *
 * The last successful check timestamp ("last successful update check" — Metrolist)
 * sits inside the status row.
 *
 * v1.1.13 crash fix: navigating away mid-fetch threw "The coroutine scope left the
 * composition" into the failure handler which then wrote state after disposal —
 * CancellationException is now rethrown (the effect simply ends) instead of being
 * logged as a fetch failure.
 */

/** The Updates-screen toggles (DataStore-backed). */
object UpdatePrefsStore {
    val KEY_AUTO_CHECK = booleanPreferencesKey("auto_check_updates")
    val KEY_NOTIFY_UPDATE = booleanPreferencesKey("notify_update_available")

    fun autoCheck(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY_AUTO_CHECK] ?: true

    // v1.1.14 (user request): update notifications are ON by default — "update
    // notification is by default true, user can make it false".
    fun notifyUpdate(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[KEY_NOTIFY_UPDATE] ?: true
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
    var fetchError by remember { mutableStateOf(false) }
    // v1.1.13 (Metrolist): the changelog LIST — one row per release; tapping a row
    // opens that release's notes (selectedRelease → ReleaseNotesSheet).
    var releases by remember { mutableStateOf<List<ReleaseEntry>>(emptyList()) }
    var changelogLoading by remember { mutableStateOf(true) }
    var selectedRelease by remember { mutableStateOf<ReleaseEntry?>(null) }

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
        fetchError = false
        try {
            releases = kotlinx.coroutines.withTimeout(20_000L) {
                checker?.fetchAllReleases() ?: emptyList()
            }
        } catch (ce: CancellationException) {
            // v1.1.13: leaving the composition mid-fetch is NOT a fetch failure —
            // rethrow so the effect simply ends (writing state after disposal was the
            // old crash path).
            throw ce
        } catch (e: Exception) {
            android.util.Log.w(TAG, "changelog fetch failed: ${e.message}")
            com.trixsearch.hasikit.util.ContinuousLogger.log(TAG, "changelog fetch FAILED: ${e.message}")
            fetchError = true
        }
        changelogLoading = false
        com.trixsearch.hasikit.util.ContinuousLogger.log(
            TAG, "changelog synced: ${releases.size} releases loaded (latest=${releases.firstOrNull()?.version ?: "none"})"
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
    // v1.1.13 (Metrolist): tapping one release row opens ITS notes sheet.
    selectedRelease?.let { release ->
        ReleaseNotesSheet(
            release = release,
            isCurrent = release.version == BuildConfig.VERSION_NAME,
            onDismiss = { selectedRelease = null }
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
            // ── 1. APP UPDATE — the status row ON TOP (Metrolist statusItem) ─────
            item {
                SettingsGroup(t("settings_updates"), Icons.Default.Update) {
                    val rotation = rememberInfiniteTransition(label = "updateSpin")
                    val angle by rotation.animateFloat(
                        initialValue = 0f,
                        targetValue = 360f,
                        animationSpec = infiniteRepeatable(
                            tween(durationMillis = 1_200, easing = LinearEasing),
                            RepeatMode.Restart
                        ),
                        label = "updateSpinAngle"
                    )
                    // Metrolist statusItem: the icon reflects the state.
                    val statusIcon: ImageVector = when {
                        update != null -> Icons.Default.NewReleases
                        fetchError -> Icons.Default.Error
                        else -> Icons.Default.Verified
                    }
                    val statusTint = when {
                        update != null -> MaterialTheme.colorScheme.tertiary
                        fetchError -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                    ListItem(
                        headlineContent = {
                            Text(
                                when {
                                    checking -> t("checking_updates")
                                    update != null -> t("updates_status_pending") + " · v" + update!!.versionName
                                    else -> t("updates_status_current")
                                },
                                fontWeight = FontWeight.Medium
                            )
                        },
                        supportingContent = {
                            Column {
                                Text(
                                    "v${BuildConfig.VERSION_NAME} · ${t("update_check_now")}",
                                    style = MaterialTheme.typography.bodySmall
                                )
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
                                    statusIcon, null,
                                    tint = statusTint,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        },
                        modifier = Modifier.clickable { Haptics.tap(); runCheck() }
                    )
                }
            }

            // ── 2. General (auto-check / update notification / Android) ──────────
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

            // ── 3. Share this APK (Metrolist) ───────────────────────────────────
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

            // ── 4. CHANGELOG — a LIST of releases (Metrolist Changelogs group). ──
            item {
                SettingsGroup(t("changelog_group"), Icons.Default.NewReleases) {
                    when {
                        changelogLoading -> ListItem(
                            headlineContent = { Text(t("changelog_loading"), fontWeight = FontWeight.Medium) },
                            leadingContent = {
                                com.trixsearch.hasikit.ui.components.CurvyLoader(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        )
                        releases.isEmpty() -> ListItem(
                            headlineContent = { Text(t("changelog_empty"), fontWeight = FontWeight.Medium) },
                            leadingContent = { Icon(Icons.Default.NewReleases, null, tint = MaterialTheme.colorScheme.primary) }
                        )
                        else -> releases.forEach { release ->
                            val isCurrent = release.version == BuildConfig.VERSION_NAME
                            ListItem(
                                headlineContent = {
                                    Text(
                                        "v${release.version}" + if (isCurrent) " · ${t("changelog_installed")}" else "",
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                supportingContent = {
                                    // (nullable date → composable-in-lambda restriction)
                                    val date = release.publishedAt
                                    if (date != null) {
                                        Text(prettyDate(date), style = MaterialTheme.typography.bodySmall)
                                    }
                                },
                                leadingContent = {
                                    Icon(
                                        if (isCurrent) Icons.Default.Check else Icons.Default.NewReleases,
                                        null,
                                        tint = if (isCurrent) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                // v1.1.13 (Metrolist): tapping ONE row opens THAT
                                // release's notes — never a dump of all notes.
                                modifier = Modifier.clickable {
                                    Haptics.tap()
                                    selectedRelease = release
                                }
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

/**
 * v1.1.13 (Metrolist ReleaseNotesSheet): the ONE-release notes sheet — tapping a
 * changelog row opens exactly that version's notes, Metrolist's pattern (a
 * ModalBottomSheet with the release headline + the notes + a Close button).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReleaseNotesSheet(
    release: ReleaseEntry,
    isCurrent: Boolean,
    onDismiss: () -> Unit
) {
    // v1.1.19 (request: "Metrolist's changelog does NOT open in full screen —
    // it opens halfway and scrolling expands it under the notch"): back to the
    // natural half-expanded state (v1.1.18's skipPartiallyExpanded is removed);
    // dragging up expands the sheet under the status bar exactly like Metrolist.
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(
        skipPartiallyExpanded = false
    )
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Text(
                "${t("release_notes_title")} · v${release.version}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            release.publishedAt?.let {
                Text(
                    prettyDate(it),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isCurrent) {
                Spacer(Modifier.height(6.dp))
                Card(
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Text(
                        t("changelog_installed"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // v1.1.10 CRASH FIX (kept): NO nested verticalScroll inside the sheet's
            // own scrollable column — the notes render plainly, the sheet scrolls.
            Text(
                release.notes.ifBlank { "—" },
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(16.dp))
            // v1.1.18 (request: "in the last it says full changelog, I want that
            // thing too") — Metrolist's footer link to the complete release
            // history on GitHub, at the very end of the notes.
            // v1.1.19: the link shows its URL too (request: "full changelog
            // should show the link of it as well").
            val fullChangelogUrl = "https://github.com/trixsearch/hasikit/releases"
            TextButton(
                onClick = {
                    runCatching {
                        val open = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(fullChangelogUrl)
                        )
                        context.startActivity(open)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.AutoMirrored.Filled.OpenInNew,
                    null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(t("changelog_full_link"), color = MaterialTheme.colorScheme.primary)
                    Text(
                        fullChangelogUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) { Text(t("got_it")) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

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

/** "2026-12-01T10:00:00Z" → "01 Dec 2026" (raw string kept on parse failure). */
private fun prettyDate(iso: String): String {
    val raw = iso.substringBefore('T')
    return try {
        java.time.LocalDate.parse(raw).format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy"))
    } catch (e: Exception) {
        raw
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
