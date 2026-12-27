package dev.pegoku.androiduse.shell

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo as Node
import dev.pegoku.androiduse.BuildConfig

/** -1 stops on wrong window, 0 allows a same-display gesture, 1 means accepted. */
internal fun verticalScroll(root: Node?, pkg: String, area: Rect, down: Boolean, exact: Boolean): Int {
    if (root == null || pkg.isBlank() || pkg == BuildConfig.APPLICATION_ID ||
        root.packageName?.toString() != pkg || area.isEmpty) return -1
    val direction = if (down) Node.AccessibilityAction.ACTION_SCROLL_DOWN.id
        else Node.AccessibilityAction.ACTION_SCROLL_UP.id
    val relative = if (down) Node.ACTION_SCROLL_FORWARD else Node.ACTION_SCROLL_BACKWARD
    val pending = ArrayDeque<Node>()
    pending.add(root)
    var selected: Node? = null
    var action = 0
    var best = 0L
    var budget = 800
    while (pending.isNotEmpty() && budget-- > 0) {
        val n = pending.removeFirst()
        if (n.windowId != root.windowId || n.packageName?.toString() != pkg || n.isPassword) continue
        if (n.isVisibleToUser && n.isEnabled) {
            val bounds = Rect().also(n::getBoundsInScreen)
            if ((if (exact) bounds == area else bounds.contains(area.centerX(),area.centerY())) &&
                bounds.intersect(area)) {
                val score = bounds.width().toLong() * bounds.height()
                val actions = n.actionList
                val vertical = actions.any { it.id == direction }
                val horizontal = actions.any { it.id == Node.AccessibilityAction.ACTION_SCROLL_LEFT.id ||
                    it.id == Node.AccessibilityAction.ACTION_SCROLL_RIGHT.id }
                if (score > best && (vertical || (!horizontal && n.isScrollable && actions.any { it.id == relative }))) {
                    best = score
                    selected = n
                    action = if (vertical) direction else relative
                }
            }
        }
        for (i in 0 until minOf(n.childCount, budget - pending.size)) n.getChild(i)?.let { pending.add(it) }
    }
    val node = selected ?: return 0
    if (!node.refresh() || node.packageName?.toString() != pkg || !node.isVisibleToUser ||
        !node.isEnabled || node.isPassword || node.windowId != root.windowId) return -1
    return if (node.performAction(action)) 1 else 0
}
