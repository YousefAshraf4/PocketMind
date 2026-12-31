package com.pocketmind.app

import android.app.Application
import com.pocketmind.app.phone.AndroidPhone
import com.pocketmind.app.widget.NotesWidget
import com.pocketmind.core.NoteStore
import java.io.File

/** Holds the parts that live as long as the app does, so a task keeps going when its screen closes. */
class PocketMindApp : Application() {
    val settings by lazy { AppSettings(this) }
    val notes by lazy { NoteStore(File(filesDir, "notes.json")).also { it.onChange = { NotesWidget.refresh(this) } } }
    val models by lazy { ModelStore(this, settings) }
    val phone by lazy { AndroidPhone(this) { goal -> assistant.runInApps(goal) } }
    val assistant by lazy { Assistant(this) }
}
