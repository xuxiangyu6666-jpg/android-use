package dev.pegoku.androiduse.shell

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import dev.pegoku.androiduse.BuildConfig

internal object WindowSnapshot {
    const val MAX_DEPTH = 60
    fun dump(windows: List<AccessibilityWindowInfo>, displayId: Int, fallback: () -> AccessibilityNodeInfo?): String? {
        val out = StringBuilder(64 * 1024)
        out.append("<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation=\"0\">")
        if (windows.isEmpty() && displayId == 0) {
            appendNode(out, fallback() ?: return null, 0, 0, emptyList())
        } else {
            val screen = Rect().also { windows.forEach { w -> it.union(Rect().also(w::getBoundsInScreen)) } }
            val covered = mutableListOf<Rect>()
            val roots = mutableListOf<Pair<AccessibilityNodeInfo, List<Rect>>>()
            for (window in windows) {
                val bounds = Rect().also(window::getBoundsInScreen)
                val root = if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
                    window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                ) null else window.root
                // Skip thin system bars (status / navigation) but keep e.g. the notification shade.
                val systemBar = window.type == AccessibilityWindowInfo.TYPE_SYSTEM && bounds.height() < screen.height() / 6
                // Our own windows (the assistant overlay, approval card) are never part of what the agent works on.
                if (root?.packageName == BuildConfig.APPLICATION_ID) continue
                if (root != null && !systemBar) roots += root to covered.toList()
                covered += bounds
            }
            // Put the app's active window first so the hierarchy's package is the foreground app.
            val activeId = windows.firstOrNull { it.isActive }?.id
            val activeIndex = roots.indexOfFirst { (root, _) -> root.windowId == activeId }
            val ordered = if (activeIndex > 0) listOf(roots[activeIndex]) + roots.filterIndexed { i, _ -> i != activeIndex } else roots
            ordered.forEachIndexed { index, (root, above) -> appendNode(out, root, index, 0, above) }
        }
        out.append("</hierarchy>")
        return out.toString()
    }

    private fun appendNode(out: StringBuilder, node: AccessibilityNodeInfo, index: Int, depth: Int, coveredBy: List<Rect>) {
        val bounds = Rect().also(node::getBoundsInScreen)
        if (coveredBy.any { it.contains(bounds) }) return
        out.append("<node index=\"").append(index).append('"')
        attr(out, "text", if (node.isPassword) null else node.text)
        attr(out, "resource-id", node.viewIdResourceName)
        attr(out, "class", node.className)
        attr(out, "package", node.packageName)
        attr(out, "content-desc", if (node.isPassword) null else node.contentDescription)
        out.append(" checkable=\"").append(node.isCheckable).append('"')
        out.append(" checked=\"").append(node.isChecked).append('"')
        out.append(" clickable=\"").append(node.isClickable).append('"')
        out.append(" enabled=\"").append(node.isEnabled).append('"')
        out.append(" focusable=\"").append(node.isFocusable).append('"')
        out.append(" focused=\"").append(node.isFocused).append('"')
        out.append(" scrollable=\"").append(node.isScrollable).append('"')
        out.append(" long-clickable=\"").append(node.isLongClickable).append('"')
        out.append(" password=\"").append(node.isPassword).append('"')
        out.append(" selected=\"").append(node.isSelected).append('"')
        out.append(" bounds=\"[").append(bounds.left).append(',').append(bounds.top).append("][")
            .append(bounds.right).append(',').append(bounds.bottom).append("]\">")
        if (depth < MAX_DEPTH) {
            var childIndex = 0
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                if (child.isVisibleToUser) appendNode(out, child, childIndex++, depth + 1, coveredBy)
            }
        }
        out.append("</node>")
    }

    private fun attr(out: StringBuilder, name: String, value: CharSequence?) {
        out.append(' ').append(name).append("=\"")
        value?.forEach { c ->
            when (c) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\n' -> out.append("&#10;")
                else -> if (c >= ' ' || c == '\t') out.append(c)
            }
        }
        out.append('"')
    }

}
