package com.pocketmind.app.phone

import android.accessibilityservice.AccessibilityService
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.pocketmind.app.R
import com.pocketmind.core.Answer
import com.pocketmind.core.Approval
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Floats over other apps during a task. Shows the current step, a Stop button and any question. */
class TaskOverlay(private val service: AccessibilityService) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private var shown: View? = null
    private var stepText: TextView? = null
    private var onStop: () -> Unit = {}

    private fun dp(v: Int) = (v * service.resources.displayMetrics.density).toInt()

    private fun text(value: String, size: Float, color: Int) = TextView(service).apply {
        text = value
        textSize = size
        setTextColor(service.getColor(color))
        typeface = service.resources.getFont(R.font.figtree)
    }

    private fun button(label: String, main: Boolean, click: () -> Unit) = Button(service).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        minHeight = dp(48)
        typeface = service.resources.getFont(R.font.figtree)
        stateListAnimator = null
        background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            color = ColorStateList.valueOf(service.getColor(if (main) R.color.pm_action else R.color.pm_ground_bottom))
        }
        setTextColor(service.getColor(if (main) R.color.pm_on_action else R.color.pm_ink))
        setPadding(dp(20), 0, dp(20), 0)
        setOnClickListener { click() }
    }

    private fun card() = LinearLayout(service).apply {
        elevation = dp(8).toFloat()
        background = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            color = ColorStateList.valueOf(service.getColor(R.color.pm_glass_solid))
            setStroke(dp(1), service.getColor(R.color.pm_glass_edge))
        }
    }

    private fun show(view: View, gravity: Int) {
        hide()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { this.gravity = gravity; y = dp(16) }
        val frame = LinearLayout(service).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            clipToPadding = false
            addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        windows.addView(frame, params)
        shown = frame
    }

    private fun hide() {
        shown?.let { runCatching { windows.removeView(it) } }
        shown = null
        stepText = null
    }

    suspend fun start(stop: () -> Unit) = withContext(Dispatchers.Main) { onStop = stop; showStep("Starting") }

    fun step(message: String) {
        service.mainExecutor.execute { stepText?.text = message }
    }

    private fun showStep(message: String) {
        val label = text(message, 16f, R.color.pm_ink).apply { maxLines = 2 }
        show(
            card().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(8), dp(8), dp(8))
                addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(button("Stop", main = true) { onStop() })
            },
            Gravity.TOP,
        )
        stepText = label
    }

    suspend fun ask(approval: Approval): Answer = withContext(Dispatchers.Main) {
        val answer = CompletableDeferred<Boolean>()
        show(
            card().apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(20), dp(22), dp(18))
                addView(text(approval.question, 19f, R.color.pm_ink))
                addView(text(approval.detail, 16f, R.color.pm_ink_secondary).apply { setPadding(0, dp(6), 0, dp(16)) })
                addView(LinearLayout(service).apply {
                    val half = LinearLayout.LayoutParams(0, dp(48), 1f)
                    addView(button("Don't allow", main = false) { answer.complete(false) }, half)
                    addView(button("Allow", main = true) { answer.complete(true) }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(10) })
                })
            },
            Gravity.BOTTOM,
        )
        try {
            Answer(answer.await()).also { showStep("Working") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            withContext(NonCancellable) { hide() }
            throw e
        }
    }

    suspend fun stop() = withContext(NonCancellable + Dispatchers.Main) { hide() }
}
