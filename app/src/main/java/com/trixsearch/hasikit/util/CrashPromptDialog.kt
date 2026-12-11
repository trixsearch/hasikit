package com.trixsearch.hasikit.util

import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.trixsearch.hasikit.CRASH_PREFS
import com.trixsearch.hasikit.KEY_HAS_PENDING_CRASH
import com.trixsearch.hasikit.telegram.service.TelegramClientService

/**
 * v1.1.9 — MODULE 3: STARTUP CRASH PROMPT (Compose).
 *
 * On app launch (root composable of MainActivity): read the `has_pending_crash`
 * flag persisted by the Global Crash Interceptor (Module 2). When set, show an
 * AlertDialog — "App crashed last time. Send error logs to the developer?" — and on
 * confirm trigger the TDLib Sender (Module 4). The flag is cleared after a
 * successful send (or when the dialog is dismissed / declined), so the user is
 * asked exactly once per crash.
 */
@Composable
fun CrashPromptDialog(telegramClientService: TelegramClientService) {
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }
    var sendOutcomeShown by remember { mutableStateOf(false) }
    val sendState by LogSender.state.collectAsState()

    // Resolved in the composable body — t() is @Composable and CANNOT be called
    // from the non-composable LaunchedEffect block below.
    val sentMsg = t("crash_report_sent")
    val failedMsg = t("crash_report_failed")

    // Read the flag once at composition — the crash happened on the PREVIOUS run.
    LaunchedEffect(Unit) {
        showDialog = context.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_HAS_PENDING_CRASH, false)
        if (showDialog) {
            ContinuousLogger.log("CrashPrompt", "pending crash flag found — showing consent prompt")
        }
    }

    // Surface the async send outcome once, then reset.
    LaunchedEffect(sendState) {
        when (val s = sendState) {
            is LogSender.SendState.Sent -> {
                if (!sendOutcomeShown) {
                    sendOutcomeShown = true
                    clearPendingCrash(context)
                    Toast.makeText(context, sentMsg, Toast.LENGTH_LONG).show()
                    LogSender.resetState()
                }
            }
            is LogSender.SendState.Failed -> {
                if (!sendOutcomeShown) {
                    sendOutcomeShown = true
                    clearPendingCrash(context)
                    Toast.makeText(context, failedMsg.replace("%1", s.reason), Toast.LENGTH_LONG).show()
                    LogSender.resetState()
                }
            }
            else -> Unit
        }
    }

    if (!showDialog) return

    AlertDialog(
        onDismissRequest = {
            // Dismissal = "no": clear the flag so we never nag again for this crash.
            clearPendingCrash(context)
            showDialog = false
            ContinuousLogger.log("CrashPrompt", "crash prompt dismissed — flag cleared")
        },
        icon = { Icon(Icons.Default.BugReport, null, tint = androidx.compose.material3.MaterialTheme.colorScheme.error) },
        title = { Text(t("crash_prompt_title"), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) },
        text = {
            Text(t("crash_prompt_body"))
        },
        confirmButton = {
            TextButton(onClick = {
                ContinuousLogger.log("CrashPrompt", "user consented — sending log zip via TDLib")
                LogSender.sendLogsAsync(context, telegramClientService)
                showDialog = false
            }) { Text(t("crash_prompt_send")) }
        },
        dismissButton = {
            TextButton(onClick = {
                clearPendingCrash(context)
                showDialog = false
                ContinuousLogger.log("CrashPrompt", "user declined — flag cleared")
            }) { Text(t("crash_prompt_no")) }
        }
    )
}

private fun clearPendingCrash(context: Context) {
    context.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_HAS_PENDING_CRASH, false)
        .apply()
}
