package com.pocketmind.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketmind.app.R
import com.pocketmind.core.Note

data class Access(val screen: Boolean, val messages: Boolean, val brightness: Boolean)

class SettingsActions(
    val setGuardrails: (Boolean) -> Unit = {},
    val openScreenAccess: () -> Unit = {},
    val openMessageAccess: () -> Unit = {},
    val openBrightnessAccess: () -> Unit = {},
    val openAppInfo: () -> Unit = {},
    val openModels: () -> Unit = {},
    val openNotes: () -> Unit = {},
)

/** A screen with a back button and a title, for everything but the chat. */
@Composable
fun Page(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) = Ground {
    Column(
        Modifier.statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (onBack != null) IconButton(R.drawable.ic_back, "Back", onClick = onBack)
        Say(title, Modifier.padding(horizontal = 6.dp, vertical = 4.dp), Look.title)
        content()
    }
}

@Composable
fun SettingsScreen(guardrails: Boolean, access: Access, modelName: String, noteCount: Int, actions: SettingsActions, onBack: () -> Unit) = Page("Settings", onBack) {
    GlassCard {
        SwitchRow(
            "Guardrails",
            if (guardrails) "PocketMind asks before it pays, sends, deletes, or changes accounts and permissions. It stops at sign-in screens."
            else "Off. PocketMind can pay, send, delete and change settings without asking.",
            guardrails, actions.setGuardrails,
        )
    }
    GlassCard {
        Say("Model", style = Look.cardTitle)
        LinkRow(modelName, "Change", actions.openModels)
        Say("Notes", Modifier.padding(top = 14.dp), Look.cardTitle)
        LinkRow(if (noteCount == 1) "1 note" else "$noteCount notes", "Open", actions.openNotes)
    }
    GlassCard {
        Say("What PocketMind can use", style = Look.cardTitle)
        AccessRow(
            "Screen control", "Reads the screen and taps, types and scrolls in other apps while it does a task for you. What it reads stays on this phone.",
            access.screen, actions.openScreenAccess,
        )
        AccessRow("Messages", "Reads your notifications when you ask, and sends replies you approve.", access.messages, actions.openMessageAccess)
        AccessRow("Brightness", "Changes the screen brightness.", access.brightness, actions.openBrightnessAccess)
        if (!access.screen || !access.messages) {
            Say("If Android says a setting is restricted, open App info, tap the three dots, then Allow restricted settings.", Modifier.padding(top = 16.dp), Look.label, Look.inkSoft)
            QuietButton("App info", Modifier.padding(top = 10.dp), onClick = actions.openAppInfo)
        }
    }
    Say("Add the \"Ask about this screen\" tile to Quick Settings to ask about whatever you are looking at.", Modifier.padding(horizontal = 6.dp), Look.label, Look.inkSoft)
}

@Composable
private fun LinkRow(text: String, action: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Say(text, Modifier.weight(1f), color = Look.inkSoft)
    QuietButton(action, onClick = onClick)
}

@Composable
private fun AccessRow(title: String, detail: String, on: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Say(title)
        Say(detail, style = Look.label, color = Look.inkSoft)
    }
    if (on) QuietButton("On", onClick = onClick) else MainButton("Turn on", onClick = onClick)
}

@Composable
fun NotesScreen(notes: List<Note>, onDelete: (Note) -> Unit, onBack: () -> Unit) = Page("Notes", onBack) {
    if (notes.isEmpty()) Say("Nothing saved yet. Ask PocketMind to remember something.", Modifier.padding(horizontal = 6.dp), color = Look.inkSoft)
    notes.forEach { note ->
        GlassCard {
            Say(note.text)
            QuietButton("Delete", Modifier.padding(top = 12.dp)) { onDelete(note) }
        }
    }
}
