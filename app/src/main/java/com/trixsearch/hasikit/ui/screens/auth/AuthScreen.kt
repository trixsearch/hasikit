package com.trixsearch.hasikit.ui.screens.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.border
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.datastore.preferences.core.edit
import com.trixsearch.hasikit.ui.components.CurvyLoader
import com.trixsearch.hasikit.telegram.domain.model.AuthState
import com.trixsearch.hasikit.util.APP_LANGUAGE_KEY
import com.trixsearch.hasikit.util.AppLanguage
import com.trixsearch.hasikit.util.LocalAppLanguage
import com.trixsearch.hasikit.util.appLanguageDataStore
import com.trixsearch.hasikit.util.Haptics
import com.trixsearch.hasikit.util.t
import com.trixsearch.hasikit.util.Countries
import com.trixsearch.hasikit.util.Country
import kotlinx.coroutines.launch

private val BgGradient = Brush.verticalGradient(listOf(Color(0xFF0A0A0F), Color(0xFF12122A)))
private val PrimaryBlue = Color(0xFF2AABEE)

@Composable
fun AuthScreen(
    onAuthenticated: () -> Unit,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val authState by viewModel.authState.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    // Navigation to Home is handled by NavGraph's LaunchedEffect to avoid double-navigation

    GlassBackdrop {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
        AnimatedContent(
            targetState = authState,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "auth_transition"
        ) { state ->
            when (state) {
                is AuthState.Loading -> {
                    // Show splash while session restore is in progress
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            HasikitLogo(80)
                            Spacer(Modifier.height(24.dp))
                            CurvyLoader(color = PrimaryBlue, strokeWidth = 2.dp)
                        }
                    }
                }
                is AuthState.CodeSent -> OtpScreen(
                    phone = state.phone,
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onVerify = { code -> viewModel.verifyCode(state.phone, state.phoneCodeHash, code) },
                    onBack = { viewModel.clearError() },
                    onClearError = viewModel::clearError
                )
                else -> PhoneScreen(
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onSendCode = viewModel::sendCode,
                    onClearError = viewModel::clearError
                )
            }
        }
        }
    }
}

/**
 * v1.1.21 (request: "make the login screen fully glass translucent"): the
 * frosted backdrop — two blurred color blobs drift over the deep gradient and
 * the form sits in a translucent glass card (8% white fill, 18% border,
 * 28dp corners). Real blur on API 31+; soft tint below.
 */
@Composable
private fun GlassBackdrop(content: @Composable () -> Unit) {
    val blurOk = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    Box(Modifier.fillMaxSize().background(BgGradient)) {
        // Decorative light blobs — blurred into frosted glass.
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = (-70).dp, y = (60).dp)
                .size(260.dp)
                .background(PrimaryBlue.copy(alpha = 0.35f), CircleShape)
                .then(if (blurOk) Modifier.blur(70.dp) else Modifier)
        )
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 60.dp, y = (-40).dp)
                .size(300.dp)
                .background(Color(0xFF7C4DFF).copy(alpha = 0.28f), CircleShape)
                .then(if (blurOk) Modifier.blur(80.dp) else Modifier)
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 40.dp, y = (-160).dp)
                .size(180.dp)
                .background(Color(0xFF26C6DA).copy(alpha = 0.20f), CircleShape)
                .then(if (blurOk) Modifier.blur(60.dp) else Modifier)
        )
        content()
    }
}

/** The translucent glass panel the login/OTP forms sit in. */
@Composable
private fun GlassPanel(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(28.dp))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(28.dp))
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) { content() }
}

@Composable
private fun HasikitLogo(size: Int = 80) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(Color(0xFF1A237E), Color(0xFF0D0D2B)))),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.PlayArrow,
            contentDescription = "Hasikit",
            tint = PrimaryBlue,
            modifier = Modifier.size((size * 0.52f).dp)
        )
    }
}

@Composable
private fun PhoneScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onSendCode: (String) -> Unit,
    onClearError: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // v1.1.4: Hindi / English selector on the LOGIN screen (request: "put the
    // language change option Hindi / English in login screen when someone login,
    // so a person can change language at first") — writes the same stores the
    // Language screen uses, so the whole app follows instantly.
    val lang = LocalAppLanguage.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val switchLoginLanguage: (AppLanguage) -> Unit = { choice ->
        context.getSharedPreferences("hasikit_lang_prefs", android.content.Context.MODE_PRIVATE)
            .edit().putString("app_language_code", choice.code).commit()
        scope.launch {
            context.appLanguageDataStore.edit { it[APP_LANGUAGE_KEY] = choice.code }
        }
    }
    // v1.1.2 login fix: the phone field used to start as a bare "+" and the user had
    // to type the whole country code. The device country (SIM → network → locale) is
    // detected automatically and its +code is pre-selected; a searchable picker allows
    // manual override.
    var country by remember { mutableStateOf(Countries.detect(context)) }
    var showCountryPicker by remember { mutableStateOf(false) }
    var phone by remember { mutableStateOf("") }
    val fullPhone = "+${country.dial}${phone.filter { it.isDigit() }}"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        // v1.1.4: Hindi / English chips (Hindi is the app-wide default language)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = lang == AppLanguage.HINDI,
                onClick = { Haptics.tap(); switchLoginLanguage(AppLanguage.HINDI) },
                label = { Text("हिन्दी", style = MaterialTheme.typography.labelLarge) }
            )
            FilterChip(
                selected = lang == AppLanguage.ENGLISH,
                onClick = { Haptics.tap(); switchLoginLanguage(AppLanguage.ENGLISH) },
                label = { Text("English", style = MaterialTheme.typography.labelLarge) }
            )
        }
        Spacer(Modifier.height(28.dp))
        HasikitLogo(72)
        Spacer(Modifier.height(16.dp))
        Text("HASIKIT", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, letterSpacing = 3.sp, color = Color.White)
        Text(t("auth_tagline"), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.5f))
        Spacer(Modifier.height(36.dp))
        Text(t("auth_sign_in"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(6.dp))
        Text(
            t("auth_enter_phone"),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.55f),
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        Spacer(Modifier.height(28.dp))
        // v1.1.21: the whole form sits in a translucent glass panel.
        GlassPanel {
        // v1.1.3: country selector shows ONLY the country name + dial code —
        // flag emoji rendering was corrupted on many devices (char[] toString like
        // "[C@2531183" appeared next to the names); the flag is dropped entirely.
        OutlinedButton(
            onClick = { showCountryPicker = true },
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PrimaryBlue)
        ) {
            Text("${country.name} (+${country.dial})", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Default.ExpandMore, null, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = { v -> onClearError(); phone = v.filter { it.isDigit() } },
            label = { Text(t("auth_phone_number")) },
            placeholder = { Text("98765 43210") },
            prefix = { Text("+${country.dial} ", color = PrimaryBlue, fontWeight = FontWeight.SemiBold) },
            leadingIcon = { Icon(Icons.Default.Phone, null, tint = PrimaryBlue) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (fullPhone.length > 5 && !isLoading) onSendCode(fullPhone) }),
            // v1.1.21 (request: "suggest the phone number from Google
            // suggestions"): the phone keyboard type makes Gboard/Google
            // autofill offer saved numbers above the keys.
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            singleLine = true,
            enabled = !isLoading,
            colors = authFieldColors()
        )
        if (showCountryPicker) {
            CountryPickerDialog(
                current = country,
                onDismiss = { showCountryPicker = false },
                onPick = { country = it; showCountryPicker = false }
            )
        }
        if (errorMessage != null) { Spacer(Modifier.height(10.dp)); ErrorBanner(errorMessage) }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { Haptics.tap(); onSendCode(fullPhone) },
            enabled = fullPhone.length > 5 && !isLoading,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue)
        ) {
            if (isLoading) {
                CurvyLoader(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
            } else {
                Text(t("auth_send_code"), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, modifier = Modifier.size(18.dp))
            }
        }
        }
        Spacer(Modifier.height(32.dp))
        Text(
            t("auth_terms"),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.3f),
            textAlign = TextAlign.Center,
            lineHeight = 17.sp
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun OtpScreen(
    phone: String,
    isLoading: Boolean,
    errorMessage: String?,
    onVerify: (String) -> Unit,
    onBack: () -> Unit,
    onClearError: () -> Unit
) {
    var code by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    // v1.1.21: a code sitting in the clipboard (the SMS app's "Copy code" chip
    // or Google's autofill suggestion) shows a one-tap paste chip.
    var clipboardCode by remember { mutableStateOf<String?>(null) }
    fun refreshClipboardCode() {
        val text = clipboard.getText()?.text ?: return
        val digits = text.filter { it.isDigit() }
        clipboardCode = digits.takeIf { it.length in 5..8 && text.length <= 16 }
    }
    // Focus + the initial clipboard read.
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        refreshClipboardCode()
    }
    // Live clipboard updates while the screen is open (foreground reads are
    // allowed) — the SMS app's "Copy code" chip lands here instantly.
    androidx.compose.runtime.DisposableEffect(Unit) {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager
        val listener = android.content.ClipboardManager.OnPrimaryClipChangedListener { refreshClipboardCode() }
        cm?.addPrimaryClipChangedListener(listener)
        onDispose { cm?.removePrimaryClipChangedListener(listener) }
    }

    // v1.1.21 CRITICAL FIX (request: "I am putting a 6 digit OTP but it only
    // takes 5 while dialing"): the old field AUTO-VERIFIED at exactly 5
    // characters, so the 6th digit of a 6-digit Telegram code arrived AFTER
    // verification had already failed on the first 5. Verification now fires
    // when typing PAUSES (700 ms) with at least 5 digits, or on Done / the
    // button — 5- and 6-digit codes both work.
    LaunchedEffect(code, isLoading) {
        if (code.length >= 5 && !isLoading) {
            kotlinx.coroutines.delay(700)
            if (code.length >= 5 && !isLoading) onVerify(code)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(48.dp))
        Box(
            modifier = Modifier.size(72.dp).clip(CircleShape).background(PrimaryBlue.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Message, null, tint = PrimaryBlue, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(t("auth_check_telegram"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(8.dp))
        Text(t("auth_we_sent_code"), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.55f))
        Spacer(Modifier.height(4.dp))
        Text(phone, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = PrimaryBlue)
        Spacer(Modifier.height(32.dp))
        // v1.1.21: the form sits in the glass panel.
        GlassPanel {
        OutlinedTextField(
            value = code,
            onValueChange = { v ->
                onClearError()
                if (v.length <= 8 && v.all { it.isDigit() }) code = v
            },
            label = { Text(t("auth_verification_code")) },
            placeholder = { Text("—— ——") },
            leadingIcon = { Icon(Icons.Default.Lock, null, tint = PrimaryBlue) },
            trailingIcon = {
                // v1.1.21: one-tap paste of a copied code.
                val pasted = clipboardCode
                if (pasted != null && pasted != code) {
                    TextButton(onClick = {
                        Haptics.tap()
                        code = pasted
                        refreshClipboardCode()
                    }) { Text(t("auth_paste_code"), color = PrimaryBlue) }
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (code.length >= 5 && !isLoading) onVerify(code) }),
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            shape = RoundedCornerShape(14.dp),
            singleLine = true,
            enabled = !isLoading,
            colors = authFieldColors()
        )
        if (errorMessage != null) { Spacer(Modifier.height(10.dp)); ErrorBanner(errorMessage) }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { Haptics.tap(); onVerify(code) },
            enabled = code.length >= 5 && !isLoading,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue)
        ) {
            if (isLoading) {
                CurvyLoader(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
            } else {
                Text(t("auth_verify_code"), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Default.Check, null, modifier = Modifier.size(18.dp))
            }
        }
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, modifier = Modifier.size(16.dp), tint = Color.White.copy(alpha = 0.5f))
            Spacer(Modifier.width(6.dp))
            Text(t("auth_wrong_number"), color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** v1.1.2: searchable country picker for the login phone number. */
@Composable
private fun CountryPickerDialog(
    current: Country,
    onDismiss: () -> Unit,
    onPick: (Country) -> Unit
) {
    var search by remember { mutableStateOf("") }
    val list = remember(search) {
        if (search.isBlank()) Countries.all
        else Countries.all.filter {
            it.name.contains(search, ignoreCase = true) ||
                it.iso.contains(search.uppercase()) ||
                it.dial.contains(search.removePrefix("+"))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Public, null) },
        title = { Text(t("auth_select_country"), fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text(t("auth_country_search")) },
                    leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)
                ) {
                    items(list, key = { it.iso }) { c ->
                        ListItem(
                            headlineContent = {
                                // v1.1.3: name + code only — the flag emoji was the
                                // corrupted "[C@..." garbage shown in the picker
                                Text(c.name, style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (c.iso == current.iso) FontWeight.Bold else FontWeight.Normal)
                            },
                            supportingContent = { Text("+${c.dial}", style = MaterialTheme.typography.labelSmall) },
                            trailingContent = {
                                if (c.iso == current.iso) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            },
                            modifier = Modifier.clickable { onPick(c) }
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ErrorBanner(message: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun authFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = PrimaryBlue,
    unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
    focusedLabelColor = PrimaryBlue,
    unfocusedLabelColor = Color.White.copy(alpha = 0.45f),
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    cursorColor = PrimaryBlue,
    focusedContainerColor = Color.White.copy(alpha = 0.04f),
    unfocusedContainerColor = Color.White.copy(alpha = 0.04f)
)

