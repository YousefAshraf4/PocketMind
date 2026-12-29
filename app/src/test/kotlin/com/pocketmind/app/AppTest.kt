package com.pocketmind.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.AlarmClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.pocketmind.app.phone.AndroidPhone
import com.pocketmind.app.phone.ScreenReader
import com.pocketmind.app.ui.*
import com.pocketmind.app.widget.AskWidget
import com.pocketmind.app.widget.NotesWidget
import com.pocketmind.app.widget.Shortcut
import com.pocketmind.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h850dp-xhdpi")
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication() as PocketMindApp
    private val out = File("build/screens").apply { mkdirs() }

    private fun save(bitmap: Bitmap, name: String) = File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun shot(name: String, glass: Glass = Glass.TINT, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { PocketMindTheme(glass, content) }
        rule.mainClock.advanceTimeBy(1500)
        save(rule.onRoot().captureToImage().asAndroidBitmap(), name)
    }

    private val phone8 = DeviceSpecs("Pixel 9", 12, 61_000_000_000, 3.1, true)
    private val chat = ChatState(
        listOf(
            ChatMessage(true, "What is 18% of 2,450?"), ChatMessage(false, "18% of 2,450 is 441.", listOf("2450 * 18% = 441")),
            ChatMessage(true, "Find oat milk in the shop app and tell me the price"),
            ChatMessage(false, "", listOf("Opening Shop", "Typing \"oat milk\"")),
        ),
        busy = true, status = "Scrolling down",
    )

    @Test fun modelsLight() = shot("models-light") {
        Page("Pick a mind for your phone", null) { ModelsList(phone8, recommend(phone8), mapOf("gemma-4-e4b" to ModelState.Downloading(1_200_000_000, 3_659_530_240)), null, ModelActions()) }
    }

    @Test fun modelsLowEnd() = shot("models-low", Glass.SOLID) {
        val d = DeviceSpecs("Galaxy A05", 4, 9_000_000_000, 2.0, true)
        Page("Pick a mind for your phone", null) { ModelsList(d, recommend(d), emptyMap(), null, ModelActions()) }
    }

    @Test fun chatLight() = shot("chat-light") { ChatScreen(chat, "Gemma 4 E2B", ChatActions()) }

    @Test @Config(qualifiers = "+night") fun chatDark() = shot("chat-dark") { ChatScreen(chat, "Gemma 4 E2B", ChatActions()) }

    @Test fun chatBlur() = shot("chat-blur", Glass.BLUR) { ChatScreen(chat.copy(messages = chat.messages + chat.messages + chat.messages), "Gemma 4 E2B", ChatActions()) }

    @Test fun welcome() = shot("welcome") { ChatScreen(ChatState(), "Gemma 4 E2B", ChatActions()) }

    @Test @Config(qualifiers = "+night") fun settingsDark() = shot("settings-dark") {
        SettingsScreen(false, Access(true, false, false), "Gemma 4 E2B", 3, SettingsActions(), {})
    }

    @Test fun approval() = shot("approval") {
        Ground { ApprovalCard("Send this reply to Sara?", "Are you coming tonight?", "Yes, I'll be there at 8.", {}, {}) }
    }

    @Test fun aDraftCanBeEditedBeforeSending() {
        var draft by mutableStateOf("Yes")
        var sent: Boolean? = null
        rule.setContent { PocketMindTheme(Glass.TINT) { ApprovalCard("Send this reply to Sara?", "Coming?", draft, { draft = it }) { sent = it } } }
        rule.onNodeWithContentDescription("Reply").performTextInput("Oh ")
        rule.onNodeWithText("Send").performClick()
        assertTrue("Oh " in draft && "Yes" in draft)
        assertEquals(true, sent)
    }

    @Test fun widgetTextLandsInTheMessageBoxAndIsSent() {
        var sent = ""
        var used = false
        rule.setContent { PocketMindTheme(Glass.TINT) { ChatScreen(ChatState(prefill = "Save a note: "), "m", ChatActions(send = { sent = it }, prefillUsed = { used = true })) } }
        rule.onNodeWithContentDescription("Message").performTextInput("milk")
        rule.onNodeWithContentDescription("Send").performClick()
        assertEquals("Save a note: milk", sent)
        assertTrue(used)
    }

    @Test fun guardrailsAreOffUntilTurnedOnAndAreRemembered() {
        assertFalse(AppSettings(app).guardrails.value)
        app.settings.setGuardrails(true)
        assertTrue(AppSettings(app).guardrails.value)
    }

    @Test fun mainScreenStarts() {
        org.robolectric.Robolectric.buildActivity(MainActivity::class.java).setup()
    }

    // Phone actions

    private val phone get() = AndroidPhone(app) { error("unused") }

    @Test fun alarmAndTimerAskTheClockApp() {
        val shadow = shadowOf(app as Application)
        assertTrue(phone.setAlarm(19, 5, "Pills").ok)
        shadow.nextStartedActivity.let {
            assertEquals(AlarmClock.ACTION_SET_ALARM, it.action)
            assertEquals(19, it.getIntExtra(AlarmClock.EXTRA_HOUR, -1))
            assertEquals(5, it.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
        }
        assertEquals("Timer started for 1 h 30 s", phone.startTimer(3630, null).output)
        assertTrue(phone.copy("abc").ok)
        assertEquals("Clipboard: abc", phone.clipboard().output)
        assertFalse(phone.openApp("Nothing Here").ok)
        SETTINGS_PAGES.forEach { assertTrue(it, phone.openSettings(it).ok) }
        assertTrue(phone.setVolume(50).ok)
        assertTrue(phone.deviceStatus().output.startsWith("Battery"))
    }

    @Test fun messagesAreUnavailableWithoutAccess() = assertNull(phone.messages())

    // Reading screens

    @Test fun readsRowsSwitchesFieldsAndPasswords() {
        fun node(cls: String = "android.view.View", block: AccessibilityNodeInfo.() -> Unit = {}, vararg kids: AccessibilityNodeInfo): AccessibilityNodeInfo {
            val n = AccessibilityNodeInfo.obtain(View(app))
            n.className = cls; n.isVisibleToUser = true; n.isEnabled = true
            n.block()
            kids.forEach { shadowOf(n).addChild(it) }
            return n
        }
        val root = node(kids = arrayOf(
            node(block = { text = "Wi-Fi settings" }),
            node(block = { isClickable = true }, kids = arrayOf(node(block = { text = "Use Wi-Fi" }), node("android.widget.Switch", { isCheckable = true; isChecked = true }))),
            node(block = { isEditable = true; isClickable = true; hintText = "Search"; text = "home" }),
            node(block = { isEditable = true; isPassword = true; hintText = "Password"; text = "hunter2" }),
            node(block = { isClickable = true; viewIdResourceName = "com.x:id/btn_send" }),
            node(block = { isClickable = true; isVisibleToUser = false; text = "hidden" }),
        ))
        val e = ScreenReader().read(root).elements
        assertEquals(listOf("Wi-Fi settings", "Use Wi-Fi", "Search", "Password", "btn send"), e.map { it.label })
        assertTrue(e[1].checkable && e[1].checked && e[1].clickable)
        assertEquals("home", e[2].value)
        assertTrue(e[3].password && e[3].value.isEmpty())
        assertEquals(Risk.SENDING, Guardrails().riskOfTap(Screen("com.x", "X", "", e), e[4]))
    }

    // Widgets

    private fun draw(views: android.widget.RemoteViews, w: Int, h: Int, name: String): View {
        val parent = FrameLayout(rule.activity)
        val v = views.apply(rule.activity, parent)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        save(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }, name)
        return v
    }

    @Test fun widgetsDrawAndOpenTheApp() {
        val ask = draw(AskWidget.views(app, true), 660, 250, "widget-ask")
        draw(AskWidget.views(app, false), 660, 130, "widget-ask-small")
        app.notes.all().forEach { app.notes.delete(it.id) }
        app.notes.add("Buy milk"); app.notes.add("The spare key is with Omar")
        val notes = draw(NotesWidget.views(app), 500, 340, "widget-notes")
        assertEquals("• The spare key is with Omar\n• Buy milk", notes.findViewById<TextView>(R.id.notes).text.toString())
        ask.findViewById<View>(R.id.task_messages).performClick()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        val started = shadowOf(rule.activity).nextStartedActivity ?: shadowOf(app as Application).nextStartedActivity
        assertEquals(Shortcut.MESSAGES, Shortcut.from(started, app))
        // The same action from another app carries no secret, so it does nothing.
        assertNull(Shortcut.from(Intent(started.action), app))
        assertNull(Shortcut.from(Intent(), app))
    }
}
