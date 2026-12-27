package dev.pegoku.androiduse.device

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.view.accessibility.AccessibilityWindowInfo as Window
import dev.pegoku.androiduse.agent.TaskRunner
import dev.pegoku.androiduse.shell.WindowSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal fun permitsDisplay(running: Boolean, desktop: Boolean, display: Int) =
    running && (if (desktop) display > 0 else display == 0)

/** No event text is retained. Only the executing task may inspect the selected display. */
class FairyAccessibility : AccessibilityService() {
    companion object {
        private val instance = MutableStateFlow<FairyAccessibility?>(null)
        internal val connection = instance.asStateFlow()
        internal fun forTask(id: Int): FairyAccessibility? {
            val state = TaskRunner.state.value
            return instance.value?.takeIf { permitsDisplay(state.running, state.offscreen, id) }
        }
    }
    private val changes = MutableStateFlow(0L)
    override fun onServiceConnected() { super.onServiceConnected(); instance.value = this }
    override fun onDestroy() { instance.compareAndSet(this, null); super.onDestroy() }
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance.compareAndSet(this, null)
        return super.onUnbind(intent)
    }
    override fun onInterrupt() {}
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val display = if (Build.VERSION.SDK_INT >= 33) event?.displayId ?: return else 0
        if (forTask(display) === this) changes.value++
    }
    internal suspend fun awaitChange(ms: Long) {
        val old = changes.value
        withTimeoutOrNull(ms) { changes.first { it != old } }
    }
    private fun selected(id: Int): List<Window> {
        check(forTask(id) === this)
        return if (Build.VERSION.SDK_INT >= 30) windowsOnAllDisplays[id].orEmpty().filter { it.displayId == id }
        else if (id == 0) windows else emptyList()
    }
    internal fun snapshot(id: Int): String? {
        val list = selected(id)
        if (list.isEmpty()) return null
        return WindowSnapshot.dump(list, id) { null }
    }
    private fun root(id: Int, pkg: String): Node? {
        if (pkg == packageName) return null
        val window = selected(id).filter { it.type == Window.TYPE_APPLICATION }
            .maxByOrNull { it.layer } ?: return null
        return window.root?.takeIf { it.packageName?.toString() == pkg }
    }
    private fun find(root: Node, target: UiElement): Node? {
        val queue = ArrayDeque<Node>()
        queue.add(root)
        var remaining = 1000
        while (queue.isNotEmpty() && remaining-- > 0) {
            val n = queue.removeFirst()
            val box = Rect().also(n::getBoundsInScreen)
            if (n.isVisibleToUser && n.isEnabled && n.className?.toString()?.substringAfterLast('.') == target.className &&
                box == target.bounds && n.viewIdResourceName.orEmpty().substringAfter(":id/") == target.resourceId &&
                (target.text.isEmpty() || target.text == n.text?.toString()?.trim()) &&
                (target.description.isEmpty() || target.description == n.contentDescription?.toString()?.trim())) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }
    internal fun click(id: Int, pkg: String, target: UiElement, long: Boolean): Boolean {
        val top = root(id,pkg) ?: return false
        val node = find(top,target) ?: return false
        if (node.isPassword || !node.refresh() || !node.isEnabled || !node.isVisibleToUser) return false
        if (if (long) !node.isLongClickable else !node.isClickable) return false
        return node.performAction(if (long) Node.ACTION_LONG_CLICK else Node.ACTION_CLICK)
    }
    internal fun scroll(id: Int, pkg: String, area: Rect, down: Boolean, exact: Boolean) =
        dev.pegoku.androiduse.shell.verticalScroll(root(id,pkg), pkg, area, down, exact) == 1
    internal fun input(id: Int, pkg: String, value: String, append: Boolean): Boolean {
        val field = root(id,pkg)?.findFocus(Node.FOCUS_INPUT) ?: return false
        if (field.isPassword) error("不在密码框中自动输入")
        if (!field.isEditable || !field.isVisibleToUser || !field.isEnabled || field.packageName?.toString() != pkg) return false
        val previous = if (append) field.text?.toString().orEmpty() else ""
        return field.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, previous + value)
        })
    }
}
