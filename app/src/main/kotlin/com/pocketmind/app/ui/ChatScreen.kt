package com.pocketmind.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.pocketmind.app.ChatMessage
import com.pocketmind.app.ChatState
import com.pocketmind.app.PendingApproval
import com.pocketmind.app.R
import com.pocketmind.core.Answer

class ChatActions(
    val send: (String) -> Unit = {},
    val stop: () -> Unit = {},
    val newChat: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val dropScreen: () -> Unit = {},
    val prefillUsed: () -> Unit = {},
)

private val EXAMPLES = listOf("Wake me at 7 tomorrow", "What did I miss? Read my messages", "Save a note: the spare key is with Omar", "What is 18% of 2,450?")

@Composable
fun ChatScreen(state: ChatState, modelName: String, actions: ChatActions) {
    val backdrop = rememberBackdrop()
    val list = rememberLazyListState()
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.text?.length, state.messages.lastOrNull()?.steps?.size) {
        if (state.messages.isNotEmpty()) list.scrollToItem(state.messages.size - 1, Int.MAX_VALUE / 2)
    }
    Box(Modifier.fillMaxSize()) {
        Ground(Modifier.behindGlass(backdrop)) {
            if (state.messages.isEmpty()) Welcome(actions.send)
            else LazyColumn(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(), list,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 84.dp, bottom = if (state.screen != null) 150.dp else 100.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.messages.size) { i -> Bubble(state.messages[i], live = state.busy && i == state.messages.lastIndex, status = state.status) }
            }
        }
        Row(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp).fillMaxWidth().glass(Look.round, backdrop).padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Mark(Modifier.size(40.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Say(modelName, style = Look.label)
                Say("On this phone", style = Look.label, color = Look.inkSoft)
            }
            IconButton(R.drawable.ic_new, "New chat", enabled = !state.busy && state.messages.isNotEmpty(), onClick = actions.newChat)
            IconButton(R.drawable.ic_settings, "Settings", onClick = actions.openSettings)
        }
        Composer(state, backdrop, actions, Modifier.align(Alignment.BottomCenter))
    }
    state.pending?.let { ApprovalDialog(it) }
}

@Composable
private fun Welcome(send: (String) -> Unit) = Column(
    Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 110.dp, bottom = 110.dp),
) {
    Say("How can I help?", style = Look.title)
    Say("I run on this phone, so your chats stay here and I work without internet.", Modifier.padding(top = 8.dp, bottom = 22.dp), color = Look.inkSoft)
    EXAMPLES.forEach { example ->
        Box(Modifier.padding(bottom = 10.dp).glass(Look.round).clickable { send(example) }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
            Say(example, style = Look.label)
        }
    }
}

@Composable
private fun Bubble(message: ChatMessage, live: Boolean, status: String?) = Box(Modifier.fillMaxWidth()) {
    if (message.fromUser) {
        Box(Modifier.align(Alignment.CenterEnd).padding(start = 48.dp).clip(Look.fromUser).background(Look.action).padding(horizontal = 18.dp, vertical = 12.dp)) {
            SelectionContainer { Say(message.text, color = Look.onAction) }
        }
    } else Column(
        Modifier.align(Alignment.CenterStart).padding(end = 24.dp).widthIn(min = 64.dp).glass(Look.fromAgent).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        message.steps.forEach { Say(it, style = Look.label, color = Look.inkSoft) }
        if (message.text.isNotEmpty()) SelectionContainer { Say(message.text) }
        if (live && (message.text.isEmpty() || status != "Thinking")) Row(verticalAlignment = Alignment.CenterVertically) {
            val glow by rememberInfiniteTransition(label = "thinking").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow")
            Box(Modifier.size(12.dp).alpha(glow).clip(Look.round).background(Look.mind))
            Say(status ?: "Thinking", Modifier.padding(start = 10.dp), Look.label, Look.inkSoft)
        }
    }
}

@Composable
private fun Composer(state: ChatState, backdrop: Backdrop?, actions: ChatActions, modifier: Modifier) {
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.prefill) {
        val prefill = state.prefill ?: return@LaunchedEffect
        if (prefill.isNotEmpty()) text = TextFieldValue(prefill, TextRange(prefill.length))
        focus.requestFocus()
        actions.prefillUsed()
    }
    Column(modifier.navigationBarsPadding().imePadding().padding(12.dp).fillMaxWidth()) {
        state.screen?.let {
            Row(Modifier.padding(bottom = 8.dp).glass(Look.round).clickable(onClick = actions.dropScreen).heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Say("About your ${it.app} screen. Tap to remove", style = Look.label)
            }
        }
        Row(Modifier.fillMaxWidth().glass(Look.card, backdrop).padding(4.dp), verticalAlignment = Alignment.Bottom) {
            BasicTextField(
                text, { text = it },
                Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 12.dp).focusRequester(focus).semantics { contentDescription = "Message" },
                textStyle = Look.body.copy(color = Look.ink), maxLines = 5, cursorBrush = SolidColor(Look.action),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorationBox = { field -> Box { if (text.text.isEmpty()) Say(if (state.screen != null) "Ask about this screen" else "Ask or give a task", color = Look.inkSoft); field() } },
            )
            if (state.busy) IconButton(R.drawable.ic_stop, "Stop", tint = Look.onAction, fill = Look.action, onClick = actions.stop)
            else IconButton(R.drawable.ic_send, "Send", tint = Look.onAction, fill = Look.action, enabled = text.text.isNotBlank()) { actions.send(text.text); text = TextFieldValue() }
        }
    }
}

@Composable
fun ApprovalDialog(pending: PendingApproval) {
    val approval = pending.approval
    var draft by remember(pending) { mutableStateOf(approval.draft.orEmpty()) }
    Dialog(onDismissRequest = { pending.answer.complete(Answer(false)) }) {
        ApprovalCard(approval.question, approval.detail, draft.takeIf { approval.draft != null }, { draft = it }) { yes ->
            pending.answer.complete(Answer(yes, draft.takeIf { approval.draft != null }))
        }
    }
}

@Composable
fun ApprovalCard(question: String, detail: String, draft: String?, onDraft: (String) -> Unit, answer: (Boolean) -> Unit) = GlassCard {
    Say(question, style = Look.cardTitle)
    if (detail.isNotBlank()) Say(detail, Modifier.padding(top = 8.dp), Look.label, Look.inkSoft)
    if (draft != null) BasicTextField(
        draft, onDraft,
        Modifier.padding(top = 14.dp).fillMaxWidth().clip(Look.card).background(Look.ink.copy(alpha = 0.07f)).padding(16.dp).semantics { contentDescription = "Reply" },
        textStyle = Look.body.copy(color = Look.ink), maxLines = 8, cursorBrush = SolidColor(Look.action),
    )
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        QuietButton(if (draft != null) "Don't send" else "Don't allow", Modifier.weight(1f)) { answer(false) }
        MainButton(if (draft != null) "Send" else "Allow", Modifier.weight(1f), enabled = draft == null || draft.isNotBlank()) { answer(true) }
    }
}
