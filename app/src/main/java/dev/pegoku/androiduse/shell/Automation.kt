package dev.pegoku.androiduse.shell

import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.UiAutomation
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.graphics.Rect
import android.os.Bundle
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import dev.pegoku.androiduse.BuildConfig
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * A persistent UiAutomation connection inside the Shizuku shell process. Much faster than
 * spawning `uiautomator dump` / `input` per action, and gives a real "wait until idle".
 */
// Runs in the Shizuku shell process (not the app), with hidden-API checks lifted by HiddenApiBypass,
// so the app's target-SDK restrictions on these reflective calls don't apply.
@SuppressLint("PrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
internal class Automation {
    private val automation: UiAutomation = run {
        HiddenApiBypass.addHiddenApiExemptions("")
        val thread = HandlerThread("ui-automation").apply { start() }
        val connection = Class.forName("android.app.UiAutomationConnection").getDeclaredConstructor().newInstance()
        val automation = UiAutomation::class.java
            .getDeclaredConstructor(Looper::class.java, Class.forName("android.app.IUiAutomationConnection"))
            .newInstance(thread.looper, connection)
        UiAutomation::class.java.getDeclaredMethod("connect", Int::class.javaPrimitiveType)
            .invoke(automation, UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        automation
    }

    fun disconnect() = runCatching { UiAutomation::class.java.getDeclaredMethod("disconnect").invoke(automation) }

    fun waitForIdle(idleMs: Long, timeoutMs: Long): Boolean =
        runCatching { automation.waitForIdle(idleMs, timeoutMs) }.isSuccess

    /**
     * Same shape as `uiautomator dump`, but covering every visible window (popup menus, dialogs and
     * the app below them) from the top down. Nodes hidden behind a higher window, such as the
     * keyboard, are left out. The active app window comes first so its package is reported.
     */
    private fun windows(displayId: Int): List<AccessibilityWindowInfo> {
        if (displayId == 0) return runCatching { automation.windows }.getOrDefault(emptyList())
        if (Build.VERSION.SDK_INT < 34) error("Independent focus requires Android 14")
        return automation.windowsOnAllDisplays[displayId].orEmpty()
    }

    fun dump(displayId: Int): String? {
        val windows = windows(displayId)
        return WindowSnapshot.dump(windows, displayId) { automation.rootInActiveWindow }
    }

    fun scrollNode(id: Int, pkg: String, area: Rect, down: Boolean, exact: Boolean): Int {
        if (id <= 0 || Build.VERSION.SDK_INT < 34) return -1
        val window = windows(id).filter { it.displayId == id && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxByOrNull { it.layer } ?: return -1
        return verticalScroll(window.root, pkg, area, down, exact)
    }

    private val setDisplayId by lazy {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }

    private fun inject(displayId: Int, event: InputEvent): Boolean {
        if (displayId != 0) setDisplayId.invoke(event, displayId)
        return automation.injectInputEvent(event, true)
    }

    fun tap(displayId: Int, x: Int, y: Int, durationMs: Long): Boolean {
        val down = SystemClock.uptimeMillis()
        if (!touch(displayId, MotionEvent.ACTION_DOWN, down, down, x, y)) return false
        // A real finger stays down for a moment; zero-length taps get dropped by some views under load.
        SystemClock.sleep(if (durationMs > 0) durationMs else 40)
        return touch(displayId, MotionEvent.ACTION_UP, down, SystemClock.uptimeMillis(), x, y)
    }

    fun swipe(displayId: Int, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean {
        val down = SystemClock.uptimeMillis()
        if (!touch(displayId, MotionEvent.ACTION_DOWN, down, down, x1, y1)) return false
        val steps = (durationMs / 10).coerceIn(2, 200).toInt()
        for (i in 1..steps) {
            val f = i.toFloat() / steps
            SystemClock.sleep(durationMs / steps)
            touch(displayId, MotionEvent.ACTION_MOVE, down, SystemClock.uptimeMillis(), (x1 + (x2 - x1) * f).toInt(), (y1 + (y2 - y1) * f).toInt())
        }
        return touch(displayId, MotionEvent.ACTION_UP, down, SystemClock.uptimeMillis(), x2, y2)
    }

    private fun touch(displayId: Int, action: Int, downTime: Long, time: Long, x: Int, y: Int): Boolean {
        val event = MotionEvent.obtain(downTime, time, action, x.toFloat(), y.toFloat(), 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        return try {
            inject(displayId, event)
        } finally {
            event.recycle()
        }
    }

    fun key(displayId: Int, keyCode: Int): Boolean {
        val time = SystemClock.uptimeMillis()
        val down = KeyEvent(time, time, KeyEvent.ACTION_DOWN, keyCode, 0).apply { source = InputDevice.SOURCE_KEYBOARD }
        val up = KeyEvent(time, time, KeyEvent.ACTION_UP, keyCode, 0).apply { source = InputDevice.SOURCE_KEYBOARD }
        return inject(displayId, down) && inject(displayId, up)
    }

    private fun focusedNode(displayId: Int): AccessibilityNodeInfo? =
        if (displayId == 0) automation.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            else windows(displayId).firstNotNullOfOrNull { window ->
                if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION)
                    window.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) else null
            }

    private fun ctrl(code: Int) {
        val time = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val event = KeyEvent(time, SystemClock.uptimeMillis(), action, code, 0, meta).apply {
                source = InputDevice.SOURCE_KEYBOARD
            }
            check(inject(0, event)) { "Editor shortcut unavailable" }
        }
    }

    // A package context created from the system context can still report "android" to
    // AppOps. Attribute clipboard calls to the actual Shizuku shell UID instead.
    fun shellClipboard(context: Context): ClipboardManager {
        val shell = object : ContextWrapper(context) {
            override fun getOpPackageName() = "com.android.shell"
            override fun getPackageName() = "com.android.shell"
        }
        return ClipboardManager::class.java.getDeclaredConstructor(Context::class.java, Handler::class.java)
            .newInstance(shell, Handler(Looper.getMainLooper()))
    }

    fun readEditor(displayId: Int, expected: String, offset: Int, context: Context?): String {
        val focused = focusedNode(displayId)
        check(focused?.isPassword != true) { "Cannot read a password field" }
        if (displayId != 0) {
            check(focused != null && focused.isEditable && focused.packageName?.toString() == expected) {
                "Focus an accessible editor on the virtual display. The shared clipboard is unavailable there."
            }
            return EditorText.page(if (focused.isShowingHintText) "" else focused.text ?: "", offset)
        }
        fun checkApp() {
            check(automation.rootInActiveWindow?.packageName?.toString() == expected) { "Active app changed" }
        }
        checkApp()
        val manager = shellClipboard(checkNotNull(context) { "Clipboard unavailable" })
        // The shell process has SET_CLIP_SOURCE. Verify origin before reading any clipboard data.
        val source = ClipboardManager::class.java.getMethod("getPrimaryClipSource")
        ctrl(KeyEvent.KEYCODE_A)
        SystemClock.sleep(100)
        checkApp()
        val previous = manager.primaryClipDescription?.timestamp ?: 0L
        val started = System.currentTimeMillis()
        ctrl(KeyEvent.KEYCODE_C)
        repeat(24) {
            SystemClock.sleep(50)
            val stamp = manager.primaryClipDescription?.timestamp ?: return@repeat
            if (stamp <= previous || stamp < started) return@repeat
            checkApp()
            check(EditorText.fresh(previous, started, stamp, expected, source.invoke(manager) as? String)) {
                "Copy came from another app"
            }
            val clip = manager.primaryClip ?: return@repeat
            check(clip.description.timestamp == stamp && clip.itemCount == 1 &&
                clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") != true) {
                "Clipboard changed or contains sensitive data"
            }
            val text = checkNotNull(clip.getItemAt(0).text) { "No plain text copied" }
            return EditorText.page(text, offset)
        }
        error("No fresh copy. Focus the editor or ask the owner for the text. Do not retry by scrolling.")
    }

    fun setText(displayId: Int, text: String, append: Boolean): Boolean {
        val focused = focusedNode(displayId) ?: return false
        if (!focused.isEditable) return false
        // A field showing only its hint reports the hint as text; don't append to that.
        val existing = focused.text?.toString().orEmpty().takeUnless { focused.isShowingHintText }.orEmpty()
        val value = if (append) existing + text else text
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        if (!focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
        // Put the cursor at the end so a following Enter/typing behaves naturally.
        val selection = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, value.length)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, value.length)
        }
        focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
        return true
    }

    private companion object {
        const val MAX_DEPTH = 60
    }
}
