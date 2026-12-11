package com.trixsearch.hasikit.ui.screens.chat

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.trixsearch.hasikit.telegram.service.TelegramClientService
import com.trixsearch.hasikit.ui.components.CurvyLoader
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.LogSender
import com.trixsearch.hasikit.util.t
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.TdApi
import java.io.File
import javax.inject.Inject
import kotlin.coroutines.resume

private const val TAG = "MaintainerChat"
const val MAINTAINER_BOT_USERNAME = "hasikit_m_bot"

/** One row of the chat transcript. */
data class ChatMessage(
    val id: Long,          // Telegram message id (unique per chat)
    val text: String,
    val isOutgoing: Boolean,
    val date: Long,
    val attachmentName: String? = null   // v1.1.4: document messages render as file bubbles
)

/**
 * v1.1.3 MaintainerChatViewModel — a REAL chat over TDLib with @hasikit_m_bot.
 * v1.1.4 adds ATTACH FILES (request: "Add Attach files option in Chat with
 * maintainer option to attach any chat things there") — any file picked from the
 * device is sent as a Telegram document message.
 */
@HiltViewModel
class MaintainerChatViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val telegramClientService: TelegramClientService
) : ViewModel() {

    data class UiState(
        val botChatId: Long? = null,
        val connecting: Boolean = true,
        val error: String? = null
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private var liveJob: Job? = null

    init {
        connect()
    }

    fun retryConnect() {
        _ui.value = UiState()
        connect()
    }

    private fun connect() {
        viewModelScope.launch {
            val chat = searchPublicChat(MAINTAINER_BOT_USERNAME)
            if (chat == null) {
                _ui.value = UiState(connecting = false, error = "Could not find @$MAINTAINER_BOT_USERNAME. Check your connection.")
                return@launch
            }
            _ui.value = UiState(botChatId = chat.id, connecting = false)
            // Load transcript history (latest ~50 messages)
            val history = loadHistory(chat.id)
            _messages.value = history
            // Live updates — both directions land in UpdateNewMessage
            liveJob?.cancel()
            liveJob = launch {
                telegramClientService.newMessages.collect { (chatId, message) ->
                    if (chatId == chat.id) {
                        toChatMessage(message)?.let { m ->
                            _messages.value = (_messages.value.filter { it.id != m.id } + m)
                                .sortedBy { it.date }
                        }
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        liveJob?.cancel()
    }

    fun send(text: String) {
        val chatId = _ui.value.botChatId ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            try {
                sendRaw(chatId, text) // result arrives again via UpdateNewMessage
            } catch (e: Exception) {
                Log.e(TAG, "send failed", e)
            }
        }
    }

    /**
     * v1.1.4: send an ATTACHMENT (any file) to the maintainer bot as a Telegram
     * document. The SAF/content URI is first copied into the app cache because
     * TDLib InputFileLocal needs a real filesystem path.
     */
    fun sendAttachment(uri: Uri) {
        val chatId = _ui.value.botChatId ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val resolver = appContext.contentResolver
                val name = queryDisplayName(uri) ?: "attachment"
                val cacheFile = File(appContext.cacheDir, "attach_${System.currentTimeMillis()}_$name")
                resolver.openInputStream(uri)?.use { input ->
                    cacheFile.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Cannot open the picked file")
                sendDocumentFile(chatId, cacheFile)
            } catch (e: Exception) {
                Log.e(TAG, "sendAttachment failed", e)
            }
        }
    }

    /**
     * v1.1.8 (issue #17): send the debug-report TEXT FILE to the maintainer as a
     * Telegram document ("send it in the form of text file not text msg"). The
     * file already lives on the filesystem (cacheDir), so no SAF copy is needed.
     * A short caption message follows the document so the chat shows context.
     */
    fun sendDebugReportFile(file: File, caption: String) {
        val chatId = _ui.value.botChatId ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                sendDocumentFile(chatId, file)
                if (caption.isNotBlank()) sendRaw(chatId, caption)
            } catch (e: Exception) {
                Log.e(TAG, "sendDebugReportFile failed", e)
            }
        }
    }

    /** Shared document-send path (DRY): upload a real filesystem file via InputFileLocal. */
    private suspend fun sendDocumentFile(chatId: Long, cacheFile: File) {
        val document = TdApi.InputMessageDocument(
            TdApi.InputDocument(
                TdApi.InputFileLocal(cacheFile.absolutePath),
                null,
                true
            ),
            null
        )
        telegramClientService.send(TdApi.SendMessage(chatId, null, null, null, null, document)) { result ->
            Log.d(TAG, "attachment send result: ${result?.javaClass?.simpleName}")
            // The outgoing document arrives via UpdateNewMessage → transcript
            // updates automatically.
        }
    }

    /**
     * v1.1.9 — MODULE 5 entry point: "Attach current logs" (the paperclip menu).
     * Zips the rotating ContinuousLogger files and sends the archive to the
     * developer's @trixsearch chat via the shared TDLib Sender (Module 4) — async
     * in a coroutine, exactly like every other send here.
     */
    fun sendCurrentLogs() {
        com.trixsearch.hasikit.util.LogSender.sendLogsAsync(appContext, telegramClientService)
    }

    private fun queryDisplayName(uri: Uri): String? = try {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    } catch (e: Exception) {
        null
    }

    // ── TDLib helpers ──────────────────────────────────────────────────────────

    private suspend fun searchPublicChat(username: String): TdApi.Chat? =
        suspendCancellableCoroutine { cont ->
            telegramClientService.send(TdApi.SearchPublicChat(username)) { result ->
                cont.resume(if (result is TdApi.Chat) result else null)
            }
            cont.invokeOnCancellation {}
        }

    /** Loads up to 50 messages, oldest → newest (chronological order). */
    private suspend fun loadHistory(chatId: Long): List<ChatMessage> = runCatching {
        val messages = suspendCancellableCoroutine<TdApi.Messages?> { cont ->
            telegramClientService.send(
                TdApi.GetChatHistory(chatId, 0, 0, 50, false)
            ) { result ->
                cont.resume(if (result is TdApi.Messages) result else null)
            }
            cont.invokeOnCancellation {}
        }
        val list: List<TdApi.Message> = messages?.messages?.toList() ?: emptyList()
        // API returns newest first — flip so ordering is chronological
        list.mapNotNull { m -> toChatMessage(m) }.asReversed()
    }.getOrDefault(emptyList())

    /** v1.1.4: text AND document messages render in the transcript. */
    private fun toChatMessage(message: TdApi.Message): ChatMessage? {
        return when (val content = message.content) {
            is TdApi.MessageText -> ChatMessage(
                id = message.id,
                text = content.text?.text ?: "",
                isOutgoing = message.isOutgoing,
                date = message.date.toLong()
            )
            is TdApi.MessageDocument -> ChatMessage(
                id = message.id,
                text = content.document?.fileName ?: "Document",
                isOutgoing = message.isOutgoing,
                date = message.date.toLong(),
                attachmentName = content.document?.fileName ?: "Document"
            )
            else -> null
        }
    }

    private suspend fun sendRaw(chatId: Long, text: String): TdApi.Message? =
        suspendCancellableCoroutine { cont ->
            val content = TdApi.InputMessageText(
                TdApi.FormattedText(text, emptyArray()),
                null,
                false
            )
            telegramClientService.send(TdApi.SendMessage(chatId, null, null, null, null, content)) { result ->
                cont.resume(if (result is TdApi.Message) result else null)
            }
            cont.invokeOnCancellation {}
        }
}

/**
 * v1.1.3 MaintainerChatScreen — full in-app chat with @hasikit_m_bot.
 * v1.1.4:
 *  - FIX the big gap between the input bar and the keyboard (request: "the chat
 *    space where I type my chat and the keyboard both are separated with a big
 *    space"): the screen Scaffold no longer double-pads — its contentWindowInsets
 *    are zeroed and the column pads ONLY the IME, so the input sits flush with
 *    the keyboard while open and flush with the bottom bar when closed.
 *  - Attach Files button — pick ANY file and send it to the bot as a document.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaintainerChatScreen(
    navController: NavController,
    viewModel: MaintainerChatViewModel = hiltViewModel()
) {
    val ui by viewModel.ui.collectAsState()
    val messages by viewModel.messages.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }

    // v1.1.7 (issue #15 pt.9): a debug report offered by the player's Send-Feedback
    // button arrives here and pre-fills the input — the user reviews it and taps
    // send, and the report lands in the maintainer chat as a normal message.
    // v1.1.8 (issue #17): the report now arrives as a TEXT FILE — it is sent
    // automatically as a Telegram DOCUMENT (not a chat message) with a short
    // caption, per "send it in the form of text file not text msg to the
    // maintainer".
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val pending = com.trixsearch.hasikit.util.PendingFeedback.consume() ?: return@LaunchedEffect
        val file = pending.reportFile
        if (file != null && file.exists()) {
            viewModel.sendDebugReportFile(
                file = file,
                caption = "Hasikit debug report (auto-attached .txt) — v${com.trixsearch.hasikit.BuildConfig.VERSION_NAME}"
            )
        } else {
            pending.text?.takeIf { it.isNotBlank() }?.let { input = it }
        }
    }

    // v1.1.4: attach-files picker — ANY file type goes to the bot as a document
    val attachLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let(viewModel::sendAttachment) }

    // v1.1.9 — MODULE 5: "Attach current logs" in the attach menu. The paperclip
    // now offers BOTH: pick any file, or ship the rotating log zip straight to the
    // developer (@trixsearch) through the TDLib Sender (Module 4).
    val context = androidx.compose.ui.platform.LocalContext.current
    var showAttachMenu by remember { mutableStateOf(false) }
    val logSendState by LogSender.state.collectAsState()
    // resolved in the composable body — t() is @Composable and cannot be called
    // inside non-composable onClick lambdas.
    val logsSendingText = t("logs_sending")
    val logsSentText = t("logs_sent")
    val logsFailedText = t("logs_send_failed")
    androidx.compose.runtime.LaunchedEffect(logSendState) {
        when (val s = logSendState) {
            is LogSender.SendState.Sent -> {
                Toast.makeText(context, logsSentText, Toast.LENGTH_SHORT).show()
                LogSender.resetState()
            }
            is LogSender.SendState.Failed -> {
                Toast.makeText(context, logsFailedText.replace("%1", s.reason), Toast.LENGTH_LONG).show()
                LogSender.resetState()
            }
            else -> Unit
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Scaffold(
        // v1.1.5 keyboard-gap fix round 2: the outer MainActivity Scaffold no longer
        // shows the bottom NavigationBar on this route (it was the ~80dp gap between
        // the input bar and the keyboard), and this column pads the UNION of the IME
        // and navigation-bar insets — exactly one of the two is ever active, so the
        // input sticks flush to the keyboard when open and to the gesture bar when
        // closed (request: "message typing area is too much above from real keyboard,
        // make it stick too it, remove all the padding").
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                        ) {
                            Icon(
                                Icons.Default.SmartToy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(6.dp).size(24.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(t("chat_maintainer"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "@$MAINTAINER_BOT_USERNAME",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, t("back"))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    ui.connecting -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CurvyLoader(modifier = Modifier.size(32.dp))
                            Spacer(Modifier.height(12.dp))
                            Text(t("chat_connecting"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    ui.error != null -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(ui.error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { viewModel.retryConnect() }) {
                                Text(t("retry"))
                            }
                        }
                    }
                    else -> {
                        if (messages.isEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Default.SmartToy,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(t("chat_empty"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(messages, key = { it.id }) { message ->
                                    ChatBubble(message)
                                }
                            }
                        }
                    }
                }
            }

            // Input bar (glass style) — v1.1.4: attach + text + send
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // v1.1.4: Attach files (request) — any file type.
                    // v1.1.9 (Module 5): the paperclip opens a menu — pick any file,
                    // or attach the CURRENT LOGS (zip of the rotating files) which the
                    // TDLib Sender ships straight to the developer.
                    Box {
                        IconButton(
                            onClick = { Haptics.tap(); showAttachMenu = true },
                            enabled = ui.botChatId != null
                        ) {
                            Icon(
                                Icons.Default.AttachFile,
                                contentDescription = t("chat_attach"),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false }
                        ) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(t("chat_attach")) },
                                leadingIcon = {
                                    Icon(Icons.Default.AttachFile, null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    showAttachMenu = false
                                    runCatching { attachLauncher.launch("*/*") }
                                }
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(t("attach_current_logs")) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.BugReport,
                                        null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showAttachMenu = false
                                    Toast.makeText(context, logsSendingText, Toast.LENGTH_SHORT).show()
                                    viewModel.sendCurrentLogs()
                                }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text(t("chat_input_hint")) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(22.dp),
                        maxLines = 4,
                        enabled = ui.botChatId != null
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            Haptics.tap()
                            viewModel.send(input.trim())
                            input = ""
                        },
                        enabled = input.isNotBlank() && ui.botChatId != null
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            tint = if (input.isNotBlank()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(message: ChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isOutgoing) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = if (message.isOutgoing) RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
            else RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp),
            color = if (message.isOutgoing) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            if (message.attachmentName != null) {
                // v1.1.4: document bubble — file icon + name
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Description,
                        contentDescription = null,
                        tint = if (message.isOutgoing) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        message.attachmentName,
                        color = if (message.isOutgoing) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    message.text,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    color = if (message.isOutgoing) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
