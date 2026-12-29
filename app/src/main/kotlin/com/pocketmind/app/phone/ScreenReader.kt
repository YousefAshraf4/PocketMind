package com.pocketmind.app.phone

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.pocketmind.core.Element

/** Turns Android's tree of views into a short list the model can read. */
class ScreenReader {
    val elements = mutableListOf<Element>()
    val nodes = mutableMapOf<Int, AccessibilityNodeInfo>()
    var scroller: AccessibilityNodeInfo? = null
        private set
    var spinning = false
        private set
    private var scrollerArea = 0L

    fun read(root: AccessibilityNodeInfo): ScreenReader {
        visit(root, insideButton = false, depth = 0)
        return this
    }

    private fun visit(node: AccessibilityNodeInfo, insideButton: Boolean, depth: Int) {
        if (depth > 60 || elements.size >= 250 || !node.isVisibleToUser) return
        if (node.isScrollable) {
            val b = Rect().also(node::getBoundsInScreen)
            val area = b.width().toLong() * b.height()
            if (area > scrollerArea) { scroller = node; scrollerArea = area }
        }
        if (node.className?.endsWith("ProgressBar") == true && node.rangeInfo == null) spinning = true

        val usable = node.isEnabled && (node.isClickable || node.isEditable || node.isCheckable)
        when {
            node.isEditable -> add(
                node,
                Element(
                    id = nodes.size + 1,
                    label = listOfNotNull(node.hintText, node.contentDescription, node.labeledBy?.text).firstOrNull { it.isNotBlank() }?.oneLine() ?: idName(node),
                    editable = true, clickable = true, password = node.isPassword,
                    value = if (node.isPassword || node.isShowingHintText) "" else node.text?.oneLine().orEmpty(),
                ),
            )
            // A switch inside a row that can be tapped is described by the row.
            usable && !(insideButton && !node.isClickable) -> {
                val toggle = if (node.isCheckable) node else findToggle(node, 0)
                val own = listOfNotNull(node.text, node.contentDescription).firstOrNull { it.isNotBlank() }?.oneLine()
                val label = own ?: words(node, 0).distinct().joinToString(", ").take(240).ifBlank { idName(node) }
                add(node, Element(nodes.size + 1, label, clickable = true, checkable = toggle != null, checked = toggle?.isTicked() == true))
            }
            !insideButton -> {
                val label = listOfNotNull(node.text, node.contentDescription).firstOrNull { it.isNotBlank() }?.oneLine()
                if (label != null && elements.lastOrNull()?.label != label) elements += Element(0, label)
            }
        }
        for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it, insideButton || (usable && !node.isScrollable), depth + 1) }
    }

    private fun add(node: AccessibilityNodeInfo, element: Element) {
        nodes[element.id] = node
        elements += element
    }

    private fun words(node: AccessibilityNodeInfo, depth: Int): List<String> {
        if (depth > 8) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            if (!c.isVisibleToUser || c.isClickable) continue
            val label = listOfNotNull(c.text, c.contentDescription).firstOrNull { it.isNotBlank() }?.oneLine()
            if (label != null) out += label
            out += words(c, depth + 1)
        }
        return out
    }

    private fun findToggle(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 4) return null
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            if (c.isClickable) continue
            if (c.isCheckable) return c
            findToggle(c, depth + 1)?.let { return it }
        }
        return null
    }

    /** Icons with no description often still have a telling name in the app's code, like "btn_send". */
    private fun idName(node: AccessibilityNodeInfo) =
        node.viewIdResourceName?.substringAfterLast('/')?.replace('_', ' ')?.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")?.lowercase().orEmpty()

    @Suppress("DEPRECATION")
    private fun AccessibilityNodeInfo.isTicked() = isChecked

    private fun CharSequence.oneLine() = toString().replace(Regex("\\s+"), " ").trim()
}
