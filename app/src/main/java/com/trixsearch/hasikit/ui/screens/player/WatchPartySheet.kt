package com.trixsearch.hasikit.ui.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trixsearch.hasikit.party.SangamRuntime
import com.trixsearch.hasikit.party.SangamSettings
import com.trixsearch.hasikit.party.WatchPartyController
import com.trixsearch.hasikit.player.HasikitPlayer
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t
import kotlinx.coroutines.launch

/**
 * v1.1.18 — Watch Party (issue #16, "संगम दृश्य / Sangam Drishya").
 * v1.1.21 — Metrolist Listen-Together parity:
 *  - KNOCKING state: the joiner waits for the host's approval (with cancel);
 *  - the HOST sees join requests with Approve / Reject buttons
 *    (auto-approve lives in Sangam Drishya settings);
 *  - BLOCK joins the roster actions (kick / co-host) and persists the name;
 *  - the 8-character code + a share button (Telegram or any app).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchPartySheet(
    player: HasikitPlayer,
    videoId: String,
    videoTitle: String,
    myName: String,
    onDismiss: () -> Unit
) {
    val phase by WatchPartyController.phase.collectAsState()
    val joinRequests by WatchPartyController.joinRequests.collectAsState()
    var joinCode by remember { mutableStateOf("") }
    var joining by remember { mutableStateOf(false) }
    var joinError by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Group, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    t("watch_party_title"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                t("watch_party_hint"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))

            when (val p = phase) {
                is WatchPartyController.Phase.Active -> {
                    // ── Room card ───────────────────────────────────────────────
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(t("watch_party_code_label"), style = MaterialTheme.typography.labelMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    p.code,
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 4.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(Modifier.width(6.dp))
                                IconButton(onClick = {
                                    Haptics.tap()
                                    clipboard.setText(AnnotatedString(p.code))
                                }) {
                                    Icon(
                                        Icons.Default.ContentCopy, t("watch_party_copy_code"),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                // v1.1.21 (Metrolist parity): the invite goes out
                                // through the system share sheet — Telegram or any app.
                                val inviteTemplate = t("watch_party_share_text")
                                val shareLabel = t("watch_party_share_code")
                                IconButton(onClick = {
                                    Haptics.tap()
                                    val invite = inviteTemplate
                                        .replace("%1", p.code)
                                        .replace("%2", p.videoTitle)
                                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, invite)
                                    }
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent.createChooser(send, shareLabel)
                                        )
                                    }
                                }) {
                                    Icon(
                                        Icons.Default.Share, t("watch_party_share_code"),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Text(
                                "${p.videoTitle}  ·  ${roleLabel(p.role)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                textAlign = TextAlign.Center
                            )
                            if (p.hostSilent) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    t("watch_party_reconnecting"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    // ── v1.1.21: join requests waiting for the HOST's decision ──
                    if (p.role == WatchPartyController.Role.HOST && joinRequests.isNotEmpty()) {
                        Text(
                            t("watch_party_pending_title"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        joinRequests.forEach { req ->
                            ListItem(
                                leadingContent = {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            req.name.take(1).uppercase().ifBlank { "?" },
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                },
                                headlineContent = { Text(req.name) },
                                supportingContent = { Text(t("watch_party_pending_hint"), style = MaterialTheme.typography.labelSmall) },
                                trailingContent = {
                                    Row {
                                        IconButton(onClick = {
                                            Haptics.tap()
                                            WatchPartyController.approveJoin(req.uid)
                                        }) {
                                            Icon(
                                                Icons.Default.HowToReg, t("watch_party_approve"),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(onClick = {
                                            Haptics.tap()
                                            WatchPartyController.rejectJoin(req.uid)
                                        }) {
                                            Icon(
                                                Icons.Default.Block, t("watch_party_reject"),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    Text(
                        t("watch_party_participants"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    p.members.forEach { m ->
                        MemberRow(
                            member = m,
                            isMe = m.uid == WatchPartyController.myUid,
                            iAmHost = p.role == WatchPartyController.Role.HOST,
                            onPromote = { WatchPartyController.promote(m.uid, !m.isCoHost) },
                            onKick = { WatchPartyController.kick(m.uid) },
                            onBlock = {
                                // Persist the blocklist (DataStore) + runtime mirror.
                                WatchPartyController.blockMember(m.uid) { name ->
                                    scope.launch {
                                        val updated = SangamRuntime.blockedUsers + name.trim().lowercase()
                                        SangamSettings.setBlocked(context, updated)
                                    }
                                }
                            }
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = { Haptics.tap(); WatchPartyController.leave() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Logout, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(t("watch_party_leave"))
                    }
                    Spacer(Modifier.height(18.dp))
                }

                // v1.1.21: the knock is in — waiting for the host's decision.
                is WatchPartyController.Phase.Knocking -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    t("watch_party_waiting_approval"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                t("watch_party_waiting_hint"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { Haptics.tap(); WatchPartyController.leave() }) {
                                Text(t("watch_party_cancel_join"))
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                }

                WatchPartyController.Phase.Connecting -> {
                    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(t("watch_party_connecting"))
                        }
                    }
                }

                else -> {
                    // ── Create / Join (idle) ───────────────────────────────────
                    Button(
                        onClick = {
                            Haptics.tap()
                            val code = WatchPartyController.createParty(player, videoId, videoTitle, myName)
                            if (code == null) joinError = "connect_failed"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.GroupAdd, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t("watch_party_create"))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        t("watch_party_join"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = joinCode,
                        onValueChange = { v -> joinCode = v.filter { it.isLetterOrDigit() }.take(8).uppercase() },
                        singleLine = true,
                        label = { Text(t("watch_party_code_hint")) },
                        isError = joinError != null,
                        supportingText = joinError?.let { err -> { Text(joinErrorText(err), color = MaterialTheme.colorScheme.error) } },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password, // no suggestions — clean codes
                            capitalization = KeyboardCapitalization.Characters
                        ),
                        trailingIcon = {
                            if (joining) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else IconButton(onClick = {
                                Haptics.tap()
                                joining = true; joinError = null
                                WatchPartyController.joinParty(joinCode, myName) { ok, _, err ->
                                    joining = false
                                    if (!ok) joinError = err ?: "connect_failed"
                                }
                            }) {
                                Icon(Icons.AutoMirrored.Filled.Send, t("watch_party_join"))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(18.dp))
                }
            }
        }
    }
}

@Composable
private fun MemberRow(
    member: WatchPartyController.Member,
    isMe: Boolean,
    iAmHost: Boolean,
    onPromote: () -> Unit,
    onKick: () -> Unit,
    onBlock: () -> Unit
) {
    ListItem(
        leadingContent = {
            // Avatar circle with initials — crown for the host rides beside the name.
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    member.name.take(1).uppercase().ifBlank { "?" },
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    member.name + if (isMe) " (${t("watch_party_you")})" else "",
                    style = MaterialTheme.typography.bodyLarge
                )
                if (member.isHost) {
                    Icon(
                        Icons.Default.MilitaryTech, t("watch_party_host_badge"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        },
        supportingContent = {
            Text(
                when {
                    member.isHost -> t("watch_party_host_badge")
                    member.isCoHost -> t("watch_party_cohost_badge")
                    else -> t("watch_party_watcher_badge")
                },
                style = MaterialTheme.typography.labelSmall
            )
        },
        trailingContent = when {
            // The host manages everyone but themself (Metrolist parity:
            // kick / co-host / BLOCK — the blocklist persists).
            iAmHost && !isMe && !member.isHost -> {
                {
                    Row {
                        TextButton(onClick = onPromote) {
                            Text(
                                if (member.isCoHost) t("watch_party_remove_cohost") else t("watch_party_make_cohost"),
                                fontSize = 11.sp
                            )
                        }
                        IconButton(onClick = onKick) {
                            Icon(
                                Icons.Default.PersonRemove, t("watch_party_remove_member"),
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        IconButton(onClick = onBlock) {
                            Icon(
                                Icons.Default.Block, t("watch_party_block_member"),
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            else -> null
        }
    )
}

@Composable
private fun roleLabel(role: WatchPartyController.Role): String = when (role) {
    WatchPartyController.Role.HOST -> t("watch_party_host_badge")
    WatchPartyController.Role.CO_HOST -> t("watch_party_cohost_badge")
    WatchPartyController.Role.WATCHER -> t("watch_party_watcher_badge")
}

@Composable
private fun joinErrorText(err: String): String = when (err) {
    "invalid" -> t("watch_party_invalid_code")
    "timeout" -> t("watch_party_timeout")
    "rejected" -> t("watch_party_rejected")
    "blocked" -> t("watch_party_blocked_toast")
    else -> t("watch_party_failed")
}
