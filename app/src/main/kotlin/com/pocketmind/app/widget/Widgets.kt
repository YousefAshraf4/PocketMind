package com.pocketmind.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.pocketmind.app.MainActivity
import com.pocketmind.app.PocketMindApp
import com.pocketmind.app.R

/** What a tap on a widget asks the app to do. Only PocketMind itself can set this off. */
enum class Shortcut(val prompt: String?, val sendNow: Boolean) {
    ASK(null, false),
    MESSAGES("Read my unread messages and tell me what matters.", true),
    NOTE("Save a note: ", false),
    STATUS("How is my phone doing? Check the battery and storage.", true);

    fun open(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction("com.pocketmind.app.shortcut.$name")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val token = (context.applicationContext as PocketMindApp).settings.shortcutToken
        return PendingIntent.getActivity(context, ordinal, intent.putExtra(TOKEN, token), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        private const val TOKEN = "token"

        /** Other apps can start MainActivity too, so a shortcut counts only with the app's own secret. */
        fun from(intent: Intent?, app: PocketMindApp): Shortcut? {
            if (intent?.getStringExtra(TOKEN) != app.settings.shortcutToken) return null
            return entries.find { intent.action == "com.pocketmind.app.shortcut.${it.name}" }
        }
    }
}

/** A bar that opens the chat, with quick tasks under it when there is room. */
class AskWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { show(context, manager, it) }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = show(context, manager, id)

    private fun show(context: Context, manager: AppWidgetManager, id: Int) {
        val views = if (Build.VERSION.SDK_INT >= 31) {
            RemoteViews(mapOf(SizeF(110f, 40f) to views(context, false), SizeF(180f, 110f) to views(context, true)))
        } else {
            val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)
            views(context, height >= 110)
        }
        manager.updateAppWidget(id, views)
    }

    companion object {
        fun views(context: Context, tall: Boolean) = RemoteViews(context.packageName, R.layout.widget_ask).apply {
            setViewVisibility(R.id.tasks, if (tall) View.VISIBLE else View.GONE)
            setOnClickPendingIntent(R.id.ask, Shortcut.ASK.open(context))
            setOnClickPendingIntent(R.id.task_messages, Shortcut.MESSAGES.open(context))
            setOnClickPendingIntent(R.id.task_note, Shortcut.NOTE.open(context))
            setOnClickPendingIntent(R.id.task_battery, Shortcut.STATUS.open(context))
        }
    }
}

/** The latest notes. */
class NotesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = manager.updateAppWidget(ids, views(context))

    companion object {
        fun views(context: Context) = RemoteViews(context.packageName, R.layout.widget_notes).apply {
            val notes = (context.applicationContext as PocketMindApp).notes.all().take(12)
            setTextViewText(
                R.id.notes,
                if (notes.isEmpty()) "Nothing saved yet. Tap + to add a note." else notes.joinToString("\n") { "• ${it.text.take(120)}" },
            )
            setOnClickPendingIntent(R.id.add, Shortcut.NOTE.open(context))
            setOnClickPendingIntent(R.id.notes, Shortcut.ASK.open(context))
        }

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, NotesWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }
    }
}
