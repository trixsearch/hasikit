package com.trixsearch.hasikit.ui.screens.chat

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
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
import com.trixsearch.hasikit.util.t
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.TdApi
import javax.inject.Inject
import kotlin.coroutines.resume

private const val TAG = "MaintainerChat"
const val MAINTAINER_BOT_USERNAME = "hasikit_m_bot"

/** One row of the chat transcript. */
data class ChatMessage(
    val id: Long,          // Telegram message id (unique per chat)
    val text: String,
    val isOutgoing: Boolean,
    val date: Long
)

/**
 * v1.1.3 MaintainerChatViewModel — a REAL chat over TDLib with @hasikit_m_bot:
 *  - resolves the bot chat once (SearchPublicChat)
 *  - loads the recent history (GetChatHistory) so the thread is continuous
 *    across app restarts
 *  - sends messages (SendMessage)
 *  - receives new messages live (TelegramClientService.newMessages flow — the
 *    same pipeline the Request screen uses; own outgoing messages arrive as
 *    UpdateNewMessage too, so the transcript stays in sync)
 */
@HiltViewModel
class MaintainerChatViewModel @Inject constructor(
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
                        extractText(message)?.let { text ->
                            val m = ChatMessage(
                                id = message.id,
                                text = text,
                                isOutgoing = message.isOutgoing,
                                date = message.date.toLong()
                            )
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

    // ── TDLib helpers ──────────────────────────────────────────────────────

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
        list.mapNotNull { m ->
            extractText(m)?.let { ChatMessage(m.id, it, m.isOutgoing, m.date.toLong()) }
        }.asReversed()
    }.getOrDefault(emptyList())

    private fun extractText(message: TdApi.Message): String? {
        return when (val content = message.content) {
            is TdApi.MessageText -> content.text?.text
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
 * v1.1.3 MaintainerChatScreen — full in-app chat with @hasikit_m_bot
 * (request: "create whole chat screen like request a movie, which will take us
 * directly to in app chat screen, and which will give access to chat with
 * @hasikit_m_bot").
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

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Scaffold(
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
                .imePadding()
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

            // Input bar (glass style)
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
