package dev.pegoku.androiduse.shell

import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Binder
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.Surface
import android.util.Log
import java.io.File
import dev.pegoku.androiduse.IShellService
import dev.pegoku.androiduse.IScriptHost
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Runs inside a process spawned by Shizuku with the shell (adb) uid, so it can
 * use `screencap`, `am`, UiAutomation, etc. without root.
 */
class ShellService @JvmOverloads constructor(private val context: Context? = null) : IShellService.Stub() {

    private val automation: Automation? by lazy {
        runCatching { Automation() }.onFailure { Log.w(TAG, "UiAutomation unavailable, falling back to shell tools", it) }.getOrNull()
    }

    @Volatile private var desktop: VirtualDisplay? = null

    @Synchronized
    override fun createDesktop(surface: Surface, width: Int, height: Int, density: Int, allowLocked: Boolean): Int {
        val token = Binder.clearCallingIdentity()
        try {
            check(Build.VERSION.SDK_INT >= 34) { "Independent display focus requires Android 14 or newer" }
            checkNotNull(automation) { "UiAutomation is unavailable" }
            check(desktop == null) { "A virtual display is already active" }
            // DisplayManager verifies that the package belongs to the calling shell UID.
            val shell = checkNotNull(context) { "Update Shizuku to use virtual displays" }
                .createPackageContext("com.android.shell", 0)
            val manager = shell.getSystemService(DisplayManager::class.java)
            // ALWAYS_UNLOCKED is valid only in a separate display group. This never dismisses
            // the phone's keyguard. Request neither flag without explicit opt-in.
            val lockFlags = if (allowLocked) (1 shl 11) or (1 shl 12) else 0
            val flags = lockFlags or DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                (1 shl 6) or (1 shl 8) or (1 shl 10) or (1 shl 14) or (1 shl 16)
            // Hidden DisplayManager flags: touch, destroy content on removal, trusted,
            // independent focus, and (where supported) do not steal top focus.
            @android.annotation.SuppressLint("WrongConstant") // Shell-only flags are absent from the public SDK.
            val created = checkNotNull(manager.createVirtualDisplay("Android Use", width, height, density, surface, flags)) {
                "Android refused the virtual display"
            }
            val display = created.display
            // Display.FLAG_TRUSTED | FLAG_OWN_FOCUS | FLAG_STEAL_TOP_FOCUS_DISABLED
            val required = (1 shl 7) or (1 shl 11) or (1 shl 12)
            val alwaysUnlocked = display.flags and (1 shl 9) != 0
            if (alwaysUnlocked != allowLocked) {
                created.release()
                error("Android did not grant the requested desktop lock mode")
            }
            if (display.displayId <= 0 || display.flags and required != required) {
                created.release()
                error("This device did not grant independent display focus")
            }
            desktop = created
            return display.displayId
        } finally {
            surface.release()
            Binder.restoreCallingIdentity(token)
        }
    }

    @Synchronized
    override fun releaseDesktop() {
        val token = Binder.clearCallingIdentity()
        try {
            desktop?.release()
        } finally {
            desktop = null
            Binder.restoreCallingIdentity(token)
        }
    }

    private fun valid(id: Int) = if (id == 0) desktop == null
        else desktop?.display?.let { it.displayId == id && it.isValid } == true

    override fun destroy() {
        releaseDesktop()
        automation?.disconnect()
        exitProcess(0)
    }

    override fun dumpUi(displayId: Int): ParcelFileDescriptor? {
        check(valid(displayId))
        val xml = runCatching { automation?.dump(displayId) }.onFailure { Log.w(TAG, "dump failed", it) }.getOrNull() ?: return null
        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        thread(name = "ui-dump") {
            runCatching { ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { it.write(xml.toByteArray()) } }
        }
        return readEnd
    }

    override fun waitForIdle(idleMs: Long, timeoutMs: Long): Boolean = automation?.waitForIdle(idleMs, timeoutMs) ?: false

    override fun tap(displayId: Int, x: Int, y: Int, durationMs: Long): Boolean = valid(displayId) && guarded { tap(displayId, x, y, durationMs) }

    override fun swipe(displayId: Int, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean = valid(displayId) && guarded { swipe(displayId, x1, y1, x2, y2, durationMs) }

    @Synchronized
    override fun scrollNode(displayId: Int, pkg: String, left: Int, top: Int, right: Int, bottom: Int, down: Boolean, exact: Boolean): Int {
        if (displayId <= 0 || !valid(displayId) || pkg.isBlank() || Build.VERSION.SDK_INT < 34) return -1
        return automation?.scrollNode(displayId, pkg, Rect(left, top, right, bottom), down, exact) ?: -1
    }

    override fun key(displayId: Int, keyCode: Int): Boolean = valid(displayId) && guarded { key(displayId, keyCode) }

    override fun readEditor(displayId: Int, expectedPackage: String, offset: Int): String {
        check(valid(displayId) && expectedPackage.isNotBlank() && offset >= 0)
        val token = Binder.clearCallingIdentity()
        try {
            return checkNotNull(automation).readEditor(displayId, expectedPackage, offset, context)
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    override fun setText(displayId: Int, text: String, append: Boolean): Boolean = valid(displayId) && guarded { setText(displayId, text, append) }

    private inline fun guarded(block: Automation.() -> Boolean): Boolean =
        runCatching { automation?.block() ?: false }.onFailure { Log.w(TAG, "automation call failed", it) }.getOrDefault(false)

    override fun run(command: String, timeoutMs: Long): String = runProcess(ProcessBuilder("sh", "-c", command), timeoutMs)

    override fun script(command: String, timeoutMs: Long, host: IScriptHost): String =
        ScriptRunner.run(command, timeoutMs, host::active, host::invoke)

    override fun exec(argv: Array<String>, timeoutMs: Long): String = runProcess(ProcessBuilder(*argv), timeoutMs)

    private fun runProcess(builder: ProcessBuilder, timeoutMs: Long): String {
        val process = builder.redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = thread(name = "shell-reader") {
            process.inputStream.bufferedReader().use { input ->
                val buffer = CharArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    synchronized(output) {
                        if (output.length < MAX_OUTPUT_CHARS) output.append(buffer, 0, minOf(n, MAX_OUTPUT_CHARS - output.length))
                    }
                }
            }
        }
        val finished = process.waitFor(timeoutMs.coerceAtLeast(1), TimeUnit.MILLISECONDS)
        if (!finished) process.destroyForcibly()
        reader.join(1000)
        val code = if (finished) process.exitValue() else TIMEOUT_EXIT_CODE
        return synchronized(output) { "$code\n$output" }
    }

    override fun stream(command: String): ParcelFileDescriptor {
        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        thread(name = "shell-stream") {
            runCatching {
                val process = ProcessBuilder("sh", "-c", command).redirectError(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                    process.inputStream.use { it.copyTo(out, 64 * 1024) }
                }
                process.waitFor()
            }.onFailure { runCatching { writeEnd.closeWithError(it.message ?: "stream failed") } }
        }
        return readEnd
    }

    companion object {
        private const val TAG = "AndroidUseShell"
        const val TIMEOUT_EXIT_CODE = 124
        private const val MAX_OUTPUT_CHARS = 200_000
    }
}
