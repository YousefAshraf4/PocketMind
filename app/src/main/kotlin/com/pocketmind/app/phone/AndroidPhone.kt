package com.pocketmind.app.phone

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.view.KeyEvent
import com.pocketmind.core.MediaAction
import com.pocketmind.core.Phone
import com.pocketmind.core.PhoneMessage
import com.pocketmind.core.ToolResult
import com.pocketmind.core.bestAppMatch
import com.pocketmind.core.gb
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class AndroidPhone(private val context: Context, private val runInApps: suspend (String) -> ToolResult) : Phone {
    private val audio get() = context.getSystemService(AudioManager::class.java)

    private fun start(intent: Intent, missing: String, done: () -> ToolResult): ToolResult = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        done()
    } catch (e: ActivityNotFoundException) {
        ToolResult.error(missing)
    }

    private fun clock(hour: Int, minute: Int) = String.format(Locale.US, "%02d:%02d", hour, minute)

    override fun setAlarm(hour: Int, minute: Int, label: String?) = start(
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour).putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .apply { label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } },
        "This phone has no clock app that can set alarms.",
    ) { ToolResult.ok("Alarm set for ${clock(hour, minute)}" + (label?.let { " ($it)" } ?: "")) }

    override fun dismissAlarm(hour: Int, minute: Int) = start(
        Intent(AlarmClock.ACTION_DISMISS_ALARM)
            .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
            .putExtra(AlarmClock.EXTRA_HOUR, hour % 12).putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_IS_PM, hour >= 12),
        "This phone's clock app can't turn alarms off for other apps.",
    ) { ToolResult.ok("Asked the clock app to turn off the ${clock(hour, minute)} alarm. The clock app shows whether it did.") }

    override fun startTimer(seconds: Int, label: String?) = start(
        Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .apply { label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } },
        "This phone has no clock app that can start timers.",
    ) {
        val parts = listOf(seconds / 3600 to "h", seconds % 3600 / 60 to "min", seconds % 60 to "s").filter { it.first > 0 }
        ToolResult.ok("Timer started for ${parts.joinToString(" ") { "${it.first} ${it.second}" }}")
    }

    override fun addCalendarEvent(title: String, start: ZonedDateTime, minutes: Int): ToolResult {
        val begin = start.toInstant().toEpochMilli()
        return start(
            Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + minutes * 60_000L),
            "This phone has no calendar app.",
        ) {
            val time = start.format(DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH))
            ToolResult.ok("Opened the calendar with \"$title\" on $time filled in. The user still has to press save.", "Check \"$title\" on $time in the calendar, then save it.")
        }
    }

    override fun setFlashlight(on: Boolean): ToolResult {
        val cameras = context.getSystemService(CameraManager::class.java)
        val id = cameras.cameraIdList.firstOrNull {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return ToolResult.error("This phone has no flashlight.")
        cameras.setTorchMode(id, on)
        return ToolResult.ok("Flashlight is ${if (on) "on" else "off"}")
    }

    override fun deviceStatus(): ToolResult {
        val battery = context.getSystemService(BatteryManager::class.java)
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val free = StatFs(Environment.getDataDirectory().path).availableBytes
        return ToolResult.ok("Battery $level%${if (battery.isCharging) ", charging" else ", not charging"}. ${gb(free)} of storage free.")
    }

    override fun openApp(name: String): ToolResult {
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .associateBy { it.loadLabel(pm).toString() }
        val match = bestAppMatch(name, apps.keys.toList()) ?: return ToolResult.error("No installed app is called \"$name\".")
        val app = apps.getValue(match).activityInfo.packageName
        val intent = pm.getLaunchIntentForPackage(app) ?: return ToolResult.error("$match can't be opened.")
        return start(intent, "$match can't be opened.") { ToolResult.ok("Opened $match") }
    }

    override fun media(action: MediaAction): ToolResult {
        val key = when (action) {
            MediaAction.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return ToolResult.ok("Sent \"${action.name.lowercase()}\" to the media player")
    }

    override fun setVolume(percent: Int): ToolResult {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (max * percent / 100.0).roundToInt(), AudioManager.FLAG_SHOW_UI)
        return ToolResult.ok("Media volume set to $percent%")
    }

    override fun setBrightness(percent: Int): ToolResult {
        if (!Settings.System.canWrite(context)) {
            context.startActivity(brightnessAccess(context))
            return ToolResult.error("PocketMind needs permission to change brightness. Allow it on the page that just opened, then ask again.")
        }
        val resolver = context.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, (255 * percent / 100.0).roundToInt().coerceAtLeast(1))
        return ToolResult.ok("Brightness set to $percent%")
    }

    override fun copy(text: String): ToolResult {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("PocketMind", text))
        return ToolResult.ok("Copied to the clipboard")
    }

    override fun clipboard(): ToolResult {
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        return if (text.isNullOrBlank()) ToolResult.ok("The clipboard is empty.") else ToolResult.ok("Clipboard: ${text.take(2000)}")
    }

    override fun openSettings(page: String): ToolResult {
        val action = when (page) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "notifications" -> "android.settings.NOTIFICATION_SETTINGS"
            "security" -> Settings.ACTION_SECURITY_SETTINGS
            "privacy" -> Settings.ACTION_PRIVACY_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "date" -> Settings.ACTION_DATE_SETTINGS
            "language" -> Settings.ACTION_LOCALE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return start(Intent(action), "This phone has no page for $page settings.") {
            ToolResult.ok("Opened ${if (page == "main") "" else "$page "}settings")
        }
    }

    override fun searchWeb(query: String) = start(
        Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query),
        "This phone has no app that can search the web.",
    ) { ToolResult.ok("Opened a web search for \"$query\"") }

    override fun messages(): List<PhoneMessage>? = MessageService.instance?.messages()

    override fun reply(messageId: Int, text: String): ToolResult =
        if (MessageService.instance?.reply(messageId, text) == true) ToolResult.ok("Reply sent: $text", "Sent: $text")
        else ToolResult.error("That message is no longer there, so the reply was not sent.")

    override suspend fun doInApps(goal: String): ToolResult = runInApps(goal)

    companion object {
        fun brightnessAccess(context: Context): Intent =
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
