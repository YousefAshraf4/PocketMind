package com.pocketmind.app.phone

import android.annotation.SuppressLint
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.pocketmind.app.PocketMindApp
import com.pocketmind.core.Screen
import com.pocketmind.core.ScreenDriver
import com.pocketmind.core.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the screen and works it for the agent. It only acts on items inside other apps' windows,
 * never at raw screen positions, so it can't press PocketMind's own Allow button.
 */
class ScreenService : AccessibilityService(), ScreenDriver {
    private var lastChange = 0L
    private var nodes: Map<Int, AccessibilityNodeInfo> = emptyMap()
    private var scroller: AccessibilityNodeInfo? = null
    val overlay by lazy { TaskOverlay(this) }

    override fun onServiceConnected() { instance = this }
    override fun onInterrupt() {}
    override fun onAccessibilityEvent(event: AccessibilityEvent) { lastChange = SystemClock.uptimeMillis() }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        // Turning the service off in Settings also ends whatever it was doing.
        (application as PocketMindApp).assistant.stop()
        return super.onUnbind(intent)
    }

    private suspend fun settle() {
        val start = SystemClock.uptimeMillis()
        delay(350)
        while (SystemClock.uptimeMillis() - start < 3000 && SystemClock.uptimeMillis() - lastChange < 400) delay(100)
    }

    override suspend fun read(): Screen? = withContext(Dispatchers.Main) {
        settle()
        val window = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.maxByOrNull { it.layer }
        val root = window?.root ?: rootInActiveWindow ?: return@withContext null
        val reader = ScreenReader().read(root)
        nodes = reader.nodes
        scroller = reader.scroller
        val pkg = root.packageName?.toString().orEmpty()
        if (reader.elements.isEmpty() && !reader.spinning) return@withContext null
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        val area = Rect().also { window?.getBoundsInScreen(it) }
        val display = resources.displayMetrics
        val small = window != null && area.width().toLong() * area.height() < display.widthPixels.toLong() * display.heightPixels * 7 / 10
        Screen(
            packageName = pkg, appName = app, title = window?.title?.toString().orEmpty(), elements = reader.elements,
            scrollable = reader.scroller != null, isPopup = small,
            loading = reader.spinning && reader.nodes.size < 3,
        )
    }

    override suspend fun tap(id: Int): Boolean = withContext(Dispatchers.Main) {
        var node = nodes[id]?.takeIf { it.refresh() }
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return@withContext true
            node = node.parent
        }
        false
    }

    override suspend fun type(id: Int, text: String, pressEnter: Boolean): Boolean = withContext(Dispatchers.Main) {
        val node = nodes[id]?.takeIf { it.refresh() } ?: return@withContext false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return@withContext false
        if (!pressEnter) return@withContext true
        delay(300)
        Build.VERSION.SDK_INT >= 30 && node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }

    override suspend fun scroll(down: Boolean): Boolean = withContext(Dispatchers.Main) {
        scroller?.takeIf { it.refresh() }?.performAction(
            if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
        ) == true
    }

    override suspend fun back() = performGlobalAction(GLOBAL_ACTION_BACK)

    override suspend fun openApp(name: String): ToolResult =
        withContext(Dispatchers.Main) { (application as PocketMindApp).phone.openApp(name) }.also { delay(700) }

    /** The broadcast needs a system permission only from Android 12, where it isn't used. */
    @SuppressLint("MissingPermission")
    suspend fun closeShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else @Suppress("DEPRECATION") sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
        // The app behind the panel can only be read once the panel has gone.
        withTimeoutOrNull(5000) {
            do delay(300) while (windows.none { it.type == AccessibilityWindowInfo.TYPE_APPLICATION })
        }
    }

    companion object {
        @Volatile var instance: ScreenService? = null
            private set
    }
}
