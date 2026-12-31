package com.pocketmind.app.phone

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.pocketmind.core.PhoneMessage

/** Reads the notifications that are showing now. Nothing is stored. */
class MessageService : NotificationListenerService() {
    private val ids = mutableMapOf<String, Int>()

    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    fun messages(): List<PhoneMessage> = activeNotifications.orEmpty()
        .filter { !it.isOngoing && it.packageName != packageName && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        .sortedByDescending { it.postTime }
        .mapNotNull { sbn ->
            val extras = sbn.notification.extras
            val text = conversation(extras)
                ?: (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
            if (text.isNullOrBlank()) return@mapNotNull null
            PhoneMessage(
                id = ids.getOrPut(sbn.key) { ids.size + 1 },
                app = appName(sbn.packageName),
                from = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "unknown",
                text = text,
                canReply = replyAction(sbn) != null,
            )
        }

    /** The last few lines of a chat, so that a draft can fit the conversation. */
    private fun conversation(extras: Bundle): String? {
        @Suppress("DEPRECATION")
        val raw = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return null
        return raw.takeLast(4)
            .mapNotNull { (it as? Bundle)?.getCharSequence("text")?.toString() }.joinToString(" / ").ifBlank { null }
    }

    private fun appName(pkg: String) = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun replyAction(sbn: StatusBarNotification) =
        sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }

    fun reply(id: Int, text: String): Boolean {
        val sbn = activeNotifications.orEmpty().find { ids[it.key] == id } ?: return false
        val action = replyAction(sbn) ?: return false
        val results = Bundle().apply { action.remoteInputs.forEach { putCharSequence(it.resultKey, text) } }
        val intent = Intent().also { RemoteInput.addResultsToIntent(action.remoteInputs, it, results) }
        return try {
            action.actionIntent.send(this, 0, intent)
            true
        } catch (e: PendingIntent.CanceledException) {
            false
        }
    }

    companion object {
        @Volatile var instance: MessageService? = null
            private set
    }
}
