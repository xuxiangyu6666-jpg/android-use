package dev.pegoku.androiduse.device

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import dev.pegoku.androiduse.ScreenMode
import dev.pegoku.androiduse.TaskUsage
import kotlinx.coroutines.ensureActive
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import android.view.KeyEvent
import dev.pegoku.androiduse.shell.ShellResult
import dev.pegoku.androiduse.shell.ShizukuShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.roundToInt

/** A captured screen: downscaled JPEG for the model plus the parsed accessibility tree. */
class Observation(
    val bitmap: Bitmap?,
    val jpegBase64: String?,
    /** Multiply device pixels by this to get screenshot pixels. */
    val scale: Float,
    val tree: UiTree?,
    val treeError: String?,
)

data class AppInfo(val label: String, val packageName: String, val activity: String)

class Device(
    private val context: Context,
    val offscreen: Boolean = false,
    allowLocked: () -> Boolean = { false },
) {
    internal val access = if (offscreen) {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        DesktopAccess({ keyguard.isDeviceLocked || keyguard.isKeyguardLocked }, allowLocked)
    } else null

    private var desktop: Desktop? = null
    private var displayId = if (offscreen) -1 else 0
    private val startActivity: String get() = if (offscreen) {
        check(displayId > 0)
        "am start --display $displayId -f 0x18000000"
    } else "am start"

    suspend fun close() {
        displayId = if (offscreen) -1 else 0
        desktop?.close()
        desktop = null
    }


    val mode = dev.pegoku.androiduse.Settings(context).screenMode
    var nativeReads = 0
        private set
    var nativeActions = 0
        private set
    var shellReads = 0
        private set
    var shellScrolls = 0
        private set
    var swipes = 0
        private set
    var nativeStatus = "未尝试"
        private set
    private val native get() = FairyAccessibility.forTask(displayId)
    private var screenWidth = 0
    private var screenHeight = 0
    var lastObservation: Observation? = null
        private set

    /**
     * The tree as it is now. Starts as the observed tree and is refreshed between batched actions,
     * so element ids the model saw can be mapped onto a screen that has shifted slightly.
     */
    private var currentTree: UiTree? = null

    suspend fun shell(command: String, timeoutMs: Long = 30_000): ShellResult {
        access?.checkAccess()
        return ShizukuShell.run(command, timeoutMs)
    }

    /** Wakes the screen and dismisses an insecure keyguard. Returns an error if the device is locked. */
    suspend fun prepare(): String? {
        if (offscreen) {
            check(android.os.Build.VERSION.SDK_INT >= 34) { "Desktop mode requires Android 14 or newer" }
            val policy = checkNotNull(access)
            policy.checkAccess()
            val session = Desktop()
            desktop = session
            displayId = try { session.open(policy.allowLocked) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error("系统未能创建独立虚拟屏。请检查 Shizuku 授权和系统兼容性。任务已停止，未切到主屏。") }
            screenWidth = Desktop.WIDTH
            screenHeight = Desktop.HEIGHT
            return null
        }
        shell("input keyevent KEYCODE_WAKEUP")
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (keyguard.isKeyguardLocked) {
            shell("wm dismiss-keyguard")
            delay(800)
            if (keyguard.isKeyguardLocked) return "The device is locked. Unlock it before running a task."
        }
        return null
    }

    /** Waits for the UI to stop changing after an action, instead of sleeping a fixed time. */
    suspend fun settle(idleMs: Long = 120, timeoutMs: Long = 800) {
        val start = System.nanoTime()
        val listener = native
        listener?.awaitChange(idleMs.coerceAtMost(timeoutMs))
        val idle = listener != null || !offscreen && runCatching { ShizukuShell.call { waitForIdle(idleMs, timeoutMs) } }.getOrDefault(false)
        if (!idle) delay((idleMs - (System.nanoTime() - start) / 1_000_000).coerceAtLeast(0))
        // Check animation progress with the persistent connection only. A fallback
        // uiautomator process can take seconds per sample, so use it just once.
        val deadline = System.nanoTime() + 900_000_000L
        var previous: Int? = null
        do {
            val tree = runCatching { dumpUi(fastOnly = true) }.getOrNull()
            if (tree == null) {
                refreshTree()
                return
            }
            currentTree = tree
            val signature = tree.signature()
            if (signature == previous) return
            previous = signature
            native?.awaitChange(100) ?: delay(100)
        } while (System.nanoTime() < deadline)
    }

    suspend fun observe(requestImage: Boolean = false, afterAction: Boolean = false): Observation {
        // A newly created virtual display has no foreground app to observe yet.
        if (offscreen && lastObservation == null && currentTree == null) {
            return Observation(null, null, 1f, null, "New virtual display").also { lastObservation = it }
        }
        if (mode == ScreenMode.VISUAL) return visualObservation()
        val previous = lastObservation?.tree
        var tree = runCatching { dumpUi(fastOnly = true) }.getOrNull()
        if (tree == null || tree.elements.isEmpty() || (afterAction && previous?.stateKey() == tree.stateKey())) {
            delay(160)
            tree = runCatching { dumpUi() }.getOrNull() ?: tree
        }
        kotlin.coroutines.coroutineContext.ensureActive()
        val stalled = afterAction && previous != null && tree?.stateKey() == previous.stateKey()
        currentTree = tree
        if (mode.needsImage(tree?.useful() == true, requestImage, stalled)) {
            try {
                return visualObservation()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { if (tree?.useful() != true) throw e }
        }
        currentTree = tree
        return Observation(null, null, 1f, tree, null).also { lastObservation = it }
    }

    private suspend fun visualObservation(): Observation = coroutineScope {
        val shotJob = async { screenshot() }
        val treeJob = async { runCatching { dumpUi() } }
        var full = shotJob.await()
        var treeResult = treeJob.await()
        // A window that is still appearing (popup menu, dialog) briefly reports an empty tree.
        // Give it a moment, then retake the screenshot so both describe the same state.
        // WebViews can expose no elements for the entire session. A fresh dump per
        // observation still discovers new dialogs without three extra waits every turn.
        val previous = lastObservation?.tree
        val current = treeResult.getOrNull()
        val retryLimit = when {
            previous != null && previous.elements.isEmpty() && previous.packageName == current?.packageName -> 0
            current?.packageName != null -> 1
            else -> 3
        }
        var retries = 0
        while ((!offscreen || lastObservation != null) && treeResult.getOrNull()?.elements.isNullOrEmpty() && retries++ < retryLimit) {
            delay(350)
            treeResult = runCatching { dumpUi() }
            if (!treeResult.getOrNull()?.elements.isNullOrEmpty()) {
                full.recycle()
                full = screenshot()
            }
        }
        screenWidth = full.width
        screenHeight = full.height
        val scale = minOf(1f, (if (mode == ScreenMode.SMART) 960f else MAX_SHOT_EDGE.toFloat()) / max(full.width, full.height))
        val shot = if (scale < 1f) {
            Bitmap.createScaledBitmap(full, (full.width * scale).roundToInt(), (full.height * scale).roundToInt(), true)
                .also { full.recycle() }
        } else full
        val jpeg = ByteArrayOutputStream().use { out ->
            shot.compress(Bitmap.CompressFormat.JPEG, 75, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
        val tree = treeResult.getOrNull()
        currentTree = tree
        Observation(shot, jpeg, scale, tree, treeResult.exceptionOrNull()?.message).also { lastObservation = it }
    }

    /** Deep links and Settings pages can navigate within the same package. */
    suspend fun awaitNavigation() {
        val before = currentTree?.signature()
        val deadline = System.nanoTime() + 1_200_000_000L
        while (before != null && System.nanoTime() < deadline) {
            val tree = runCatching { dumpUi(fastOnly = true) }.getOrNull() ?: break
            if (tree.signature() != before) break
            delay(100)
        }
        settle(200, 1_200)
    }

    suspend fun waitFor(condition: String, target: String?, timeoutMs: Long): Boolean {
        if (condition == "region_changed") return waitForRegion(requireNotNull(target), timeoutMs)
        require(condition in listOf("text", "gone", "package", "stable")) { "Unknown condition" }
        require(condition == "stable" || !target.isNullOrBlank()) { "Missing wait target" }
        var previous: Int? = null
        var since = 0L
        return Waits.until(timeoutMs) {
            // Windows can briefly have no accessibility root during navigation.
            // Never count a missing sample as disappearance or stable time.
            val tree = try {
                dumpUi(fastOnly = true)
            } catch (_: IllegalStateException) {
                previous = null
                return@until false
            }
            currentTree = tree
            when (condition) {
                "package" -> tree.packageName == target
                "stable" -> {
                    val signature = tree.signature()
                    if (signature != previous) since = System.nanoTime()
                    previous = signature
                    tree.elements.isNotEmpty() && System.nanoTime() - since >= 1_000_000_000L
                }
                else -> {
                    val found = tree.elements.any { e ->
                        listOf(e.text, e.description, e.label).any { it.contains(target!!, ignoreCase = true) }
                    }
                    tree.elements.isNotEmpty() && found == (condition == "text")
                }
            }
        }
    }

    private suspend fun waitForRegion(target: String, timeoutMs: Long): Boolean {
        val reference = checkNotNull(lastObservation?.bitmap) { "No screenshot. Use a text, package or stable wait." }
        val region = Region.parse(target, reference.width, reference.height)
        val before = region.pixels(reference)
        return Waits.until(timeoutMs, intervalMs = 350) {
            val full = screenshot()
            try {
                check(full.width == screenWidth && full.height == screenHeight) { "Screen dimensions changed" }
                val scaled = Bitmap.createScaledBitmap(full, reference.width, reference.height, true)
                try {
                    Waits.changed(before, region.pixels(scaled))
                } finally {
                    if (scaled !== full) scaled.recycle()
                }
            } finally {
                full.recycle()
            }
        }
    }

    /** Just a downscaled screenshot (no UI tree, so no UiAutomation connection), for the assistant's screen sharing. */
    suspend fun captureScreen(): Pair<Bitmap, String> {
        val full = screenshot()
        val scale = minOf(1f, (if (mode == ScreenMode.SMART) 960f else MAX_SHOT_EDGE.toFloat()) / max(full.width, full.height))
        val shot = if (scale < 1f) {
            Bitmap.createScaledBitmap(full, (full.width * scale).roundToInt(), (full.height * scale).roundToInt(), true)
                .also { full.recycle() }
        } else full
        val jpeg = ByteArrayOutputStream().use { out ->
            shot.compress(Bitmap.CompressFormat.JPEG, 75, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
        return shot to jpeg
    }

    /** Re-reads the UI tree without a screenshot (fast), used between batched actions. */
    suspend fun refreshTree() {
        currentTree = runCatching { dumpUi() }.getOrNull() ?: currentTree
    }

    private suspend fun screenshot(): Bitmap = withContext(Dispatchers.Default) {
        check(mode != ScreenMode.ECONOMY) { "极省模式已禁止截图" }
        kotlin.coroutines.coroutineContext[TaskUsage]?.let { it.shots++ }
        access?.checkAccess()
        if (offscreen) return@withContext checkNotNull(desktop).screenshot()
        val raw = ShizukuShell.bytes("screencap")
        decodeRaw(raw) ?: run {
            val png = ShizukuShell.bytes("screencap -p")
            BitmapFactory.decodeByteArray(png, 0, png.size) ?: error("Could not capture the screen")
        }
    }

    /** Parses `screencap` raw output: little-endian width, height, format[, colorspace] then RGBA pixels. */
    private fun decodeRaw(raw: ByteArray): Bitmap? {
        if (raw.size < 16) return null
        val header = ByteBuffer.wrap(raw, 0, 12).order(ByteOrder.LITTLE_ENDIAN)
        val width = header.int
        val height = header.int
        val format = header.int
        if (width <= 0 || height <= 0 || format != 1) return null
        val pixels = width.toLong() * height * 4
        val offset = raw.size - pixels
        if (offset !in 12..16) return null
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(ByteBuffer.wrap(raw, offset.toInt(), pixels.toInt()))
        }
    }

    private suspend fun dumpUi(fastOnly: Boolean = false): UiTree {
        access?.checkAccess()
        if (!offscreen && android.os.Build.VERSION.SDK_INT >= 30) {
            val bounds = context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
            screenWidth = bounds.width()
            screenHeight = bounds.height()
        }
        if (screenWidth == 0) {
            shell("wm size").output.let { Regex("""(\d+)x(\d+)""").findAll(it).lastOrNull() }?.destructured?.let { (w, h) ->
                screenWidth = w.toInt()
                screenHeight = h.toInt()
            }
        }
        val connected = native
        val serviceTree = try {
            nativeStatus = if (connected == null) "未连接" else "未找到目标窗口"
            connected?.snapshot(displayId)?.let {
                nativeStatus = "无可用控件"
                UiTree.parse(it,screenWidth,screenHeight)
            }
        } catch (_: Exception) {
            nativeStatus = "读取失败"
            null
        }
        if (serviceTree != null && serviceTree.useful()) {
            nativeStatus = "可用"
            nativeReads++
            return serviceTree
        }
        val xml = runCatching { ShizukuShell.dumpUi(displayId) }.getOrNull() ?: run {
            check(!offscreen) { "Virtual display UI unavailable" }
            check(!fastOnly) { "Fast UI dump unavailable" }
            val path = "/data/local/tmp/android-use-ui.xml"
            val result = shell("rm -f $path; timeout 15 uiautomator dump $path >/dev/null 2>&1; cat $path", 20_000)
            result.output.substringAfter("<?xml", "").takeIf { it.isNotEmpty() }?.let { "<?xml$it" }
        } ?: error("UI hierarchy unavailable (screen may be animating or secure)")
        return UiTree.parse(xml, screenWidth, screenHeight).also { if (it.useful()) shellReads++ }
    }

    private fun toDevice(x: Number, y: Number): Pair<Int, Int> {
        val scale = lastObservation?.scale ?: 1f
        return (x.toFloat() / scale).roundToInt() to (y.toFloat() / scale).roundToInt()
    }

    /** Resolves an id from the screen the model saw to the matching element on the current screen. */
    fun element(id: Int): UiElement {
        val seen = lastObservation?.tree?.get(id) ?: error("No element [$id] on the current screen")
        val now = currentTree ?: return seen
        if (now === lastObservation?.tree) return seen
        check(now.packageName == lastObservation?.tree?.packageName) { "App changed; request fresh controls" }
        val sameKind = now.elements.filter { it.enabled && it.className == seen.className && it.resourceId == seen.resourceId }
        return sameKind.firstOrNull { it.bounds == seen.bounds && it.enabled &&
            (seen.editable || (it.text == seen.text && it.description == seen.description && it.label == seen.label)) }
            ?: sameKind.filter {
                (seen.text.isNotEmpty() && it.text == seen.text) || (seen.description.isNotEmpty() && it.description == seen.description)
            }.singleOrNull()
            // Containers resize when the keyboard opens or closes; fall back to the best overlapping one.
            ?: sameKind.filter { seen.text.isEmpty() && seen.description.isEmpty() && seen.label.isEmpty() && it.text.isEmpty() && it.description.isEmpty() && it.label.isEmpty() }
                .map { it to overlap(it.bounds, seen.bounds) }
                .filter { it.second > 0.5f }
                .maxByOrNull { it.second }?.first
            ?: error("Element [$id] is no longer on screen; the screen changed")
    }

    /** Intersection area relative to the smaller rectangle. */
    private fun overlap(a: Rect, b: Rect): Float {
        val i = Rect()
        if (!i.setIntersect(a, b)) return 0f
        val smaller = minOf(a.width() * a.height(), b.width() * b.height()).coerceAtLeast(1)
        return i.width() * i.height().toFloat() / smaller
    }

    internal suspend fun liveTree(): UiTree = dumpUi(fastOnly = true).also { currentTree = it }

    internal suspend fun tapLabel(label: String): String {
        require(label.isNotBlank())
        val matches = liveTree().elements.filter { e ->
            e.enabled && listOf(e.text, e.description, e.label).any { it.equals(label, ignoreCase = true) }
        }
        val target = matches.singleOrNull() ?: error("Expected one enabled match, found ${matches.size}")
        return clickTarget(target, false)
    }

    suspend fun tapElement(id: Int, long: Boolean = false): String {
        val target = element(id)
        check(target.enabled) { "Control disabled" }
        return clickTarget(target,long)
    }

    private suspend fun clickTarget(target: UiElement, long: Boolean): String {
        access?.checkAccess()
        val pkg = currentTree?.packageName
        if (pkg != null && native?.click(displayId,pkg,target,long) == true) {
            nativeActions++
            return "Clicked [${target.id}] via accessibility"
        }
        val b = target.bounds
        return tapDevice(b.centerX(), b.centerY(), long)
    }

    suspend fun tapPoint(x: Number, y: Number, long: Boolean = false): String {
        val (dx, dy) = toDevice(x, y)
        return tapDevice(dx, dy, long)
    }

    private suspend fun tapDevice(x: Int, y: Int, long: Boolean): String {
        access?.checkAccess()
        val verb = if (long) "Long-pressed" else "Tapped"
        if (ShizukuShell.call { tap(displayId, x, y, if (long) 700L else 0L) }) return verb
        if (offscreen) return "$verb failed on virtual display"
        val cmd = if (long) "input swipe $x $y $x $y 700" else "input tap $x $y"
        return shell(cmd).describe(verb)
    }

    private suspend fun swipeDevice(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): Boolean {
        access?.checkAccess()
        val duration = durationMs.coerceIn(50, 5000)
        if (ShizukuShell.call { swipe(displayId, x1, y1, x2, y2, duration.toLong()) }) return true
        if (offscreen) return false
        return shell("input swipe $x1 $y1 $x2 $y2 $duration").ok
    }

    suspend fun swipe(x1: Number, y1: Number, x2: Number, y2: Number, durationMs: Int): String {
        val (a, b) = toDevice(x1, y1)
        val (c, d) = toDevice(x2, y2)
        return if (swipeDevice(a, b, c, d, durationMs)) "Swiped" else "Swipe failed"
    }

    private fun scrollArea(elementId: Int?): Rect =
        elementId?.let { element(it).bounds }
            ?: Rect(0, (screenHeight * 0.15).toInt(), screenWidth, (screenHeight * 0.85).toInt())

    /** One swipe moving the content in [direction]; [fraction] of the area is travelled. */
    private suspend fun swipeArea(area: Rect, direction: String, fraction: Float, durationMs: Int, exact: Boolean): Boolean {
        access?.checkAccess()
        val pkg = currentTree?.packageName
        if (direction in setOf("down","up")) {
            if (offscreen && pkg.isNullOrBlank()) return false
            if (pkg != null) {
                val down = direction == "down"
                if (native?.scroll(displayId,pkg,area,down,exact) == true) {
                    nativeActions++
                    return true
                }
                if (offscreen) {
                    access?.checkAccess()
                    val action = ShizukuShell.call {
                        scrollNode(displayId,pkg,area.left,area.top,area.right,area.bottom,down,exact)
                    }
                    if (action < 0) return false
                    if (action == 1) { shellScrolls++; return true }
                }
            }
        }
        val cx = area.centerX()
        val cy = area.centerY()
        val dy = (area.height() * fraction / 2).toInt()
        val dx = (area.width() * fraction / 2).toInt()
        // Direction is where the content moves into view, so the finger travels the opposite way.
        return when (direction) {
            "down" -> swipeDevice(cx, cy + dy, cx, cy - dy, durationMs)
            "up" -> swipeDevice(cx, cy - dy, cx, cy + dy, durationMs)
            "right" -> swipeDevice(cx + dx, cy, cx - dx, cy, durationMs)
            "left" -> swipeDevice(cx - dx, cy, cx + dx, cy, durationMs)
            else -> error("Unknown scroll direction: $direction")
        }.also { if (it) swipes++ }
    }

    suspend fun scroll(direction: String, elementId: Int?, pages: Int): String {
        val area = scrollArea(elementId)
        val count = pages.coerceIn(1, 10)
        repeat(count) { i ->
            if (!swipeArea(area, direction, 0.7f, 300, elementId != null)) return "Scroll failed"
            if (i < count - 1) settle(150, 1_500)
        }
        return "Scrolled $direction" + if (count > 1) " $count pages" else ""
    }

    /**
     * Scrolls until an element containing [query] is fully visible, re-reading only the UI tree
     * between swipes (no model round trips). Stops when the content stops moving.
     */
    suspend fun scrollTo(query: String, direction: String, elementId: Int?, maxSwipes: Int = 15): String {
        val area = scrollArea(elementId)
        val needle = query.trim().lowercase()
        fun visibleMatch(tree: UiTree?) = tree?.elements?.firstOrNull { e ->
            listOf(e.text, e.description, e.label).any { needle in it.lowercase() } && area.contains(e.bounds)
        }
        visibleMatch(currentTree)?.let { return "\"$query\" is already visible" }
        var previous = currentTree?.signature()
        for (swipes in 1..maxSwipes) {
            if (!swipeArea(area, direction, 0.6f, 250, elementId != null)) return "Scroll failed"
            settle(200, 1_500)
            if (visibleMatch(currentTree) != null) return "Scrolled $direction $swipes time(s); \"$query\" is now visible"
            val signature = currentTree?.signature()
            if (signature == previous) return "Reached the end after $swipes swipe(s) without finding \"$query\""
            previous = signature
        }
        return "Scrolled $direction $maxSwipes times without finding \"$query\""
    }

    suspend fun readEditor(offset: Int): String {
        access?.checkAccess()
        val expected = checkNotNull(currentTree?.packageName) { "No active app identified. Focus the editor first." }
        return ShizukuShell.call { readEditor(displayId, expected, offset) }
    }

    suspend fun typeText(rawText: String, clearFirst: Boolean, elementId: Int?, submit: Boolean): String {
        // A trailing newline would be typed as an extra line (e.g. in a chat box), never as "send".
        val text = rawText.trimEnd('\n', '\r')
        val notes = mutableListOf<String>()
        if (elementId != null) {
            tapElement(elementId)
            settle(150, 1_200)
        }
        access?.checkAccess()
        val pkg = currentTree?.packageName
        val byNode = pkg != null && native?.input(displayId,pkg,text,!clearFirst) == true
        if (byNode) nativeActions++
        val direct = byNode || runCatching { ShizukuShell.call { setText(displayId, text, !clearFirst) } }.getOrDefault(false)
        if (!direct) {
            if (offscreen) return "Typing failed: focus an editable field on the virtual display"
            if (clearFirst) {
                val existing = elementId?.let { runCatching { element(it).text.length }.getOrNull() } ?: 0
                val deletes = (existing + 10).coerceAtMost(200)
                shell("input keyevent KEYCODE_MOVE_END; input keyevent ${List(deletes) { "67" }.joinToString(" ")}")
            }
            if (text.isNotEmpty()) {
                if (text.all { it.code in 32..126 } && '%' !in text) {
                    val result = shell("input text ${quote(text.replace(" ", "%s"))}", 60_000)
                    if (!result.ok) return "Typing failed: ${result.output.take(300)}"
                } else {
                    withContext(Dispatchers.Main) {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("android-use", text))
                    }
                    delay(200)
                    pressKeyCode(KeyEvent.KEYCODE_PASTE)
                    notes += "text contained non-ASCII characters so it was pasted from the clipboard; verify it appeared"
                }
            }
        }
        if (submit) pressKeyCode(KeyEvent.KEYCODE_ENTER)
        return (listOf("Typed ${text.length} characters" + if (submit) " and pressed Enter" else "") + notes).joinToString("; ")
    }

    /** Fills several fields in one go: tap each, replace its content, move on. */
    suspend fun fillForm(fields: List<Pair<Int, String>>): String {
        val results = mutableListOf<String>()
        for ((index, field) in fields.withIndex()) {
            val (id, text) = field
            val result = runCatching { typeText(text, clearFirst = true, elementId = id, submit = false) }
                .getOrElse { "Error: ${it.message}" }
            results += "[$id] $result"
            if (result.startsWith("Error") || result.startsWith("Typing failed")) {
                results += "Stopped; ${fields.size - index - 1} field(s) not filled"
                break
            }
            if (index < fields.size - 1) refreshTree()
        }
        return results.joinToString("\n")
    }

    private suspend fun pressKeyCode(code: Int): Boolean {
        access?.checkAccess()
        return ShizukuShell.call { key(displayId, code) } || (!offscreen && shell("input keyevent $code").ok)
    }

    suspend fun pressKey(key: String): String {
        val normalized = key.trim().lowercase()
        if (offscreen && normalized !in setOf("back", "enter", "delete", "tab", "escape", "space", "page_up", "page_down")) {
            return "Unknown key: $key is unavailable on the virtual display"
        }
        if (normalized == "notifications") return shell("cmd statusbar expand-notifications").describe("Opened notifications")
        if (normalized == "quick_settings") return shell("cmd statusbar expand-settings").describe("Opened quick settings")
        val name = KEYS[normalized] ?: normalized.removePrefix("keycode_").uppercase().let { "KEYCODE_$it" }
        val code = KeyEvent.keyCodeFromString(name)
        if (code == KeyEvent.KEYCODE_UNKNOWN) return "Unknown key: $key"
        return if (pressKeyCode(code)) "Pressed $key" else "Pressing $key failed"
    }

    fun installedApps(): List<AppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0).map {
            AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name)
        }.distinctBy { it.packageName to it.activity }.sortedBy { it.label.lowercase() }
    }

    fun findApp(query: String): AppInfo? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val apps = installedApps()
        preferredPackage(q)?.let { pkg -> return apps.firstOrNull { it.packageName == pkg } }
        return apps.firstOrNull { it.packageName.lowercase() == q }
            ?: apps.firstOrNull { it.label.lowercase() == q }
            ?: apps.firstOrNull { it.label.lowercase().startsWith(q) }
            ?: apps.firstOrNull { it.label.lowercase().contains(q) }
            ?: apps.firstOrNull { it.packageName.lowercase().contains(q) }
    }

    // Known aliases also work on devices that restrict launcher enumeration.
    internal suspend fun launchKnownPackage(pkg: String): Boolean {
        val start = if (offscreen) startActivity else "am start --display 0 -f 0x10200000"
        val result = shell("$start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p ${quote(pkg)}")
        return result.ok && "Error" !in result.output
    }

    internal suspend fun launchSystemSettings(): Boolean {
        val r = shell("$startActivity -a android.settings.SETTINGS -p com.android.settings")
        return r.ok && "Error" !in r.output
    }

    suspend fun launchExact(app: AppInfo): String {
        val flags = if (offscreen) "" else " -f 0x10200000"
        val result = shell("$startActivity -n ${quote("${app.packageName}/${app.activity}")} -a android.intent.action.MAIN -c android.intent.category.LAUNCHER$flags")
        return if (result.ok && "Error" !in result.output) "Launched ${app.label} (${app.packageName})"
        else "Failed to launch ${app.label}: ${result.output.take(300)}"
    }

    suspend fun launchApp(query: String): String {
        val app = findApp(query) ?: return "No installed app matches \"$query\". Use list_apps to see what is installed."
        return launchExact(app)
    }

    suspend fun openUri(uri: String, packageName: String?): String {
        val pkg = packageName?.takeIf { it.isNotBlank() }?.let { " -p ${quote(it)}" }.orEmpty()
        val result = shell("$startActivity -a android.intent.action.VIEW -d ${quote(uri)}$pkg")
        return if (result.ok && "Error" !in result.output) "Opened $uri" else "Failed to open $uri: ${result.output.take(300)}"
    }

    /** Opens a Settings page directly through its intent action instead of navigating menus. */
    suspend fun openSettings(page: String, packageName: String?): String {
        val action = SETTINGS_PAGES[page] ?: return "Unknown settings page \"$page\". Known: ${SETTINGS_PAGES.keys.joinToString()}"
        val pkg = packageName?.takeIf { it.isNotBlank() }
        val extra = when {
            page == "app_details" -> " -d ${quote("package:${pkg ?: return "app_details needs a package"}")}"
            page == "app_notifications" -> " --es android.provider.extra.APP_PACKAGE ${quote(pkg ?: return "app_notifications needs a package")}"
            else -> ""
        }
        val result = shell("$startActivity -a $action$extra")
        return if (result.ok && "Error" !in result.output) "Opened Settings: $page" else "Failed to open $page settings: ${result.output.take(300)}"
    }

    /** Opens the SMS app with the recipient and text already filled in; the Send button still has to be tapped. */
    suspend fun composeSms(number: String, text: String, packageName: String?): String {
        val pkg = packageName?.takeIf { it.isNotBlank() }?.let { " -p ${quote(it)}" }.orEmpty()
        val uri = "smsto:" + number.filter { it.isDigit() || it == '+' }
        val result = shell("$startActivity -a android.intent.action.SENDTO -d ${quote(uri)} --es sms_body ${quote(text)}$pkg")
        return if (result.ok && "Error" !in result.output) {
            "Opened a message to $number with the text filled in. Check it on screen, then tap the Send button (do not press Enter)."
        } else "Failed to open the SMS composer: ${result.output.take(300)}"
    }

    suspend fun composeEmail(to: String, subject: String, body: String, packageName: String?): String {
        val uri = "mailto:" + Uri.encode(to, "@,") + "?subject=" + Uri.encode(subject) + "&body=" + Uri.encode(body)
        val pkg = packageName?.takeIf { it.isNotBlank() }?.let { " -p ${quote(it)}" }.orEmpty()
        val result = shell("$startActivity -a android.intent.action.SENDTO -d ${quote(uri)}$pkg")
        return if (result.ok && "Error" !in result.output) {
            "Opened an email draft to $to. Check the draft on screen and tap Send to send it."
        } else "Failed to open email composer: ${result.output.take(300)}"
    }

    private fun ShellResult.describe(action: String) =
        if (ok) action else "$action failed (exit $exitCode): ${output.take(300)}"

    companion object {
        private const val MAX_SHOT_EDGE = 1280

        val SETTINGS_PAGES = linkedMapOf(
            "main" to "android.settings.SETTINGS",
            "about_phone" to "android.settings.DEVICE_INFO_SETTINGS",
            "wifi" to "android.settings.WIFI_SETTINGS",
            "bluetooth" to "android.settings.BLUETOOTH_SETTINGS",
            "network" to "android.settings.WIRELESS_SETTINGS",
            "airplane_mode" to "android.settings.AIRPLANE_MODE_SETTINGS",
            "data_usage" to "android.settings.DATA_USAGE_SETTINGS",
            "display" to "android.settings.DISPLAY_SETTINGS",
            "sound" to "android.settings.SOUND_SETTINGS",
            "battery" to "android.intent.action.POWER_USAGE_SUMMARY",
            "storage" to "android.settings.INTERNAL_STORAGE_SETTINGS",
            "apps" to "android.settings.APPLICATION_SETTINGS",
            "app_details" to "android.settings.APPLICATION_DETAILS_SETTINGS",
            "app_notifications" to "android.settings.APP_NOTIFICATION_SETTINGS",
            "default_apps" to "android.settings.MANAGE_DEFAULT_APPS_SETTINGS",
            "location" to "android.settings.LOCATION_SOURCE_SETTINGS",
            "security" to "android.settings.SECURITY_SETTINGS",
            "privacy" to "android.settings.PRIVACY_SETTINGS",
            "accounts" to "android.settings.SYNC_SETTINGS",
            "date_time" to "android.settings.DATE_SETTINGS",
            "language" to "android.settings.LOCALE_SETTINGS",
            "accessibility" to "android.settings.ACCESSIBILITY_SETTINGS",
            "developer_options" to "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
            "nfc" to "android.settings.NFC_SETTINGS",
            "vpn" to "android.settings.VPN_SETTINGS",
        )

        private val KEYS = mapOf(
            "back" to "KEYCODE_BACK",
            "home" to "KEYCODE_HOME",
            "enter" to "KEYCODE_ENTER",
            "recents" to "KEYCODE_APP_SWITCH",
            "app_switch" to "KEYCODE_APP_SWITCH",
            "delete" to "KEYCODE_DEL",
            "backspace" to "KEYCODE_DEL",
            "search" to "KEYCODE_SEARCH",
            "tab" to "KEYCODE_TAB",
            "escape" to "KEYCODE_ESCAPE",
            "space" to "KEYCODE_SPACE",
            "page_up" to "KEYCODE_PAGE_UP",
            "page_down" to "KEYCODE_PAGE_DOWN",
            "volume_up" to "KEYCODE_VOLUME_UP",
            "volume_down" to "KEYCODE_VOLUME_DOWN",
            "menu" to "KEYCODE_MENU",
        )

        fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
    }
}
