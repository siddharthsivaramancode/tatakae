package com.paths.tatakae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.paths.tatakae.R
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.paths.tatakae.data.AppState
import com.paths.tatakae.eren.ChatMessage
import com.paths.tatakae.eren.ChatUi
import com.paths.tatakae.eren.ErenChat
import com.paths.tatakae.eren.Speaker
import com.paths.tatakae.eren.Voice
import com.paths.tatakae.eren.erenLine
import kotlinx.coroutines.launch

private const val MAX_INPUT = 2000

@Composable
fun ErenScreen(state: AppState, now: Long) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(Unit) { ErenChat.open(context) }
    val chat by ErenChat.ui.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var keySheet by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(chat.messages.lastOrNull()?.id, chat.busy) { list.scrollToItem(0) }

    fun send(text: String) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        ErenChat.send(text)
    }

    // The tab bar already sits between this screen and the window edge, so its height must not be added to the keyboard's.
    var below by remember { mutableIntStateOf(0) }
    val window = LocalWindowInfo.current.containerSize.height
    val covered = with(LocalDensity.current) { below.toDp() }
    // Present while the room is empty, a shadow behind the words once you talk.
    val presence by animateFloatAsState(if (chat.messages.isEmpty() && chat.draft == null) 1f else .28f, tween(900), label = "presence")
    Box(Modifier.fillMaxWidth().height(430.dp).graphicsLayer { alpha = presence }) {
        Backdrop(R.drawable.figure, Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(220.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Ink.Obsidian))))
    }
    Column(
        Modifier.fillMaxSize()
            .onGloballyPositioned { below = (window - it.positionInWindow().y.toInt() - it.size.height).coerceAtLeast(0) }
            .consumeWindowInsets(PaddingValues(bottom = covered)).statusBarsPadding().imePadding(),
    ) {
        Column(Modifier.padding(horizontal = ScreenPad).padding(top = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Eren", Modifier.weight(1f), style = Type.hero)
                if (chat.messages.isNotEmpty()) Box(
                    Modifier.heightIn(min = 48.dp).clip(Corner).clickable(role = Role.Button) { confirmClear = true }.padding(horizontal = 12.dp),
                    Alignment.Center,
                ) { Micro("Clear") }
                IconAction(Glyphs.Lock, "API key", Modifier.offset(x = 12.dp)) { keySheet = true }
            }
            if (chat.loaded) Micro(chat.offline ?: "Claude connected", color = if (chat.offline != null) Ink.Ash else Ink.EmeraldText)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), list, reverseLayout = true,
            contentPadding = PaddingValues(horizontal = ScreenPad, vertical = Gap),
            verticalArrangement = Arrangement.spacedBy(Gap, Alignment.Bottom),
        ) {
            chat.draft?.let { draft ->
                item("draft") { if (draft.isEmpty()) Micro("Eren is thinking") else Line(draft) }
            }
            items(chat.messages.asReversed(), { it.id }) { Message(it) }
            if (chat.loaded && chat.messages.isEmpty() && !chat.busy) {
                item("empty") { Empty(state, now, chat.keyTail != null) { keySheet = true } }
            }
        }
        Prompts(state, now, chat, ::send)
        InputBar(input, { input = it.take(MAX_INPUT) }, chat) { send(input); input = "" }
    }

    if (keySheet) KeySheet(chat.keyTail) { keySheet = false }
    if (confirmClear) Sheet("Clear chat", { confirmClear = false }) {
        Text("Every message here is removed from this phone. Tasks, goals and habits stay.", color = Ink.Ash)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Cancel", Modifier.weight(1f), Tone.Line) { confirmClear = false }
            Action("Clear", Modifier.weight(1f), Tone.Danger) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                ErenChat.clear()
                confirmClear = false
            }
        }
    }
}

@Composable
private fun Empty(state: AppState, now: Long, connected: Boolean, onConnect: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Gap)) {
    Line(erenLine(state, now))
    if (!connected) Panel {
        Text("Eren is offline")
        Spacer(Modifier.height(4.dp))
        Text(
            "Without an API key he answers a few questions with fixed lines from your data. Connect Claude to talk, plan and let him set tasks.",
            color = Ink.Ash, style = Type.small,
        )
        Spacer(Modifier.height(14.dp))
        Action("Connect Claude", Modifier.fillMaxWidth(), onClick = onConnect)
    }
}

@Composable
private fun Message(m: ChatMessage) {
    when (m.by) {
        Speaker.YOU -> Box(Modifier.fillMaxWidth().padding(start = 48.dp), Alignment.CenterEnd) {
            SelectionContainer(
                Modifier.clip(Corner).background(Ink.Charcoal).border(1.dp, Ink.Hairline, Corner).padding(horizontal = 14.dp, vertical = 10.dp)
            ) { Text(m.text) }
        }
        Speaker.EREN -> Line(m.text, m.offline)
        Speaker.ACTION -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(Glyphs.Check, Ink.EmeraldText, size = 16.dp)
            Text(m.text, color = Ink.Ash, style = Type.small)
        }
        Speaker.NOTICE -> Text(m.text, color = Ink.CrimsonText, style = Type.small)
    }
}

@Composable
private fun Line(text: String, offline: Boolean = false) = Column(Modifier.fillMaxWidth().padding(end = 24.dp), Arrangement.spacedBy(4.dp)) {
    Micro(if (offline) "Eren, offline" else "Eren", color = if (offline) Ink.Ash else Ink.Gold)
    SelectionContainer { Text(text, style = Type.body.copy(fontFeatureSettings = "tnum")) }
}

@Composable
private fun Prompts(state: AppState, now: Long, chat: ChatUi, onSend: (String) -> Unit) {
    if (chat.busy || !chat.loaded) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPad),
        Arrangement.spacedBy(8.dp),
    ) {
        if (chat.failed) Prompt("Try again") { ErenChat.retry() }
        Voice.quickPrompts(state, now).forEach { Prompt(it) { onSend(it) } }
    }
}

@Composable
private fun Prompt(text: String, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 48.dp).clip(Corner).border(1.dp, Ink.Hairline, Corner)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    Alignment.Center,
) { Text(text, maxLines = 1, style = Type.small) }

@Composable
private fun InputBar(value: String, onChange: (String) -> Unit, chat: ChatUi, onSend: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = ScreenPad, end = 8.dp, top = 10.dp, bottom = 10.dp),
    Arrangement.spacedBy(4.dp), Alignment.Bottom,
) {
    BasicTextField(
        value, onChange, Modifier.weight(1f).semantics { contentDescription = "Message to Eren" }, maxLines = 5,
        textStyle = Type.body.copy(color = Ink.Bone), cursorBrush = SolidColor(Ink.Gold),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { inner -> FieldBox(value.isEmpty(), "Say it plainly", inner) },
    )
    if (chat.busy) IconAction(Glyphs.Close, "Stop reply") { ErenChat.stop() }
    else IconAction(Glyphs.Arrow, "Send", enabled = value.isNotBlank() && chat.loaded, onClick = onSend)
}

@Composable
private fun FieldBox(empty: Boolean, hint: String, inner: @Composable () -> Unit) = Box(
    Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(Corner).background(Ink.Charcoal).border(1.dp, Ink.Hairline, Corner)
        .padding(horizontal = 14.dp, vertical = 13.dp),
    Alignment.CenterStart,
) {
    if (empty) Text(hint, color = Ink.Ash, maxLines = 1)
    inner()
}

@Composable
private fun KeySheet(tail: String?, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    // Plain remember, so the key is never written to saved instance state.
    var key by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    Sheet(if (tail == null) "Connect Claude" else "Claude connected", onClose) {
        if (tail != null) {
            Micro("Key ending in")
            Text(tail, style = Type.number)
        }
        Text("Create a key at console.anthropic.com. It is stored encrypted on this phone.", color = Ink.Ash, style = Type.small)
        Text(
            "Each message sends your habits, tasks, goals, screen time, limits, synced notes and recent chat to Anthropic, and costs money on your key.",
            color = Ink.Ash, style = Type.small,
        )
        BasicTextField(
            key, { key = it.trim(); problem = null }, Modifier.fillMaxWidth().semantics { contentDescription = "API key" },
            enabled = !checking, singleLine = true, textStyle = Type.body.copy(color = Ink.Bone), cursorBrush = SolidColor(Ink.Gold),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            decorationBox = { inner -> FieldBox(key.isEmpty(), if (tail == null) "Paste the key" else "Paste a new key", inner) },
        )
        problem?.let { Text(it, color = Ink.CrimsonText, style = Type.small) }
        Action(
            if (checking) "Checking the key" else if (tail == null) "Connect" else "Replace key",
            Modifier.fillMaxWidth(), enabled = key.isNotEmpty() && !checking,
        ) {
            checking = true
            scope.launch {
                val result = ErenChat.connect(key)
                checking = false
                problem = result
                if (result == null) onClose()
            }
        }
        if (tail != null) Action("Remove key", Modifier.fillMaxWidth(), Tone.Danger, enabled = !checking) {
            ErenChat.disconnect()
            onClose()
        }
    }
}
