package dev.pegoku.androiduse.agent

import dev.pegoku.androiduse.IScriptHost
import dev.pegoku.androiduse.device.Device
import dev.pegoku.androiduse.device.Waits
import dev.pegoku.androiduse.shell.ShellResult
import dev.pegoku.androiduse.shell.ShizukuShell
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Only installed for one approved script. Calls back into the same Device that produced the screenshot. */
internal class DeviceScript(private val device: Device) {
    suspend fun run(command: String, timeoutMs: Long): ShellResult {
        val session = Job(currentCoroutineContext()[Job])
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        val host = object : IScriptHost.Stub() {
            override fun active() = session.isActive && !TaskRunner.paused.value && System.nanoTime() < deadline &&
                runCatching { device.access?.checkAccess() }.isSuccess

            override fun invoke(argv: Array<String>): String {
                if (!active()) return "130\nScript interrupted"
                return try {
                    runBlocking(session) {
                        withTimeout((deadline - System.nanoTime()) / 1_000_000) {
                            dispatch(argv.toList())
                        }
                    }
                } catch (e: Exception) {
                    "2\n${e.message ?: "Command failed"}"
                }
            }
        }
        try {
            val raw = ShizukuShell.call { script(command, timeoutMs, host) }
            return ShellResult(raw.substringBefore('\n').toInt(), raw.substringAfter('\n'))
        } finally {
            session.cancel()
        }
    }

    private suspend fun dispatch(args: List<String>): String {
        val op = args.firstOrNull() ?: "help"
        val a = args.drop(1)
        fun size(n: Int) = require(a.size == n) { "Wrong arguments. $HELP" }
        fun pixel(i: Int): Int {
            val image = checkNotNull(device.lastObservation?.bitmap) { "No image; use element ids." }
            val bound = if (i % 2 == 0) image.width else image.height
            return a[i].toInt().also { require(it in 0 until bound) { "Outside screenshot" } }
        }
        val result = when (op) {
            "help" -> return "0\n$HELP"
            "ui", "package" -> {
                size(0)
                val tree = device.liveTree()
                val output = if (op == "ui") tree.describe(checkNotNull(device.lastObservation).scale)
                    else tree.packageName.orEmpty()
                check(output.isNotBlank()) { "No accessible content" }
                return "0\n${output.trimEnd().take(80_000)}"
            }
            "read-editor" -> {
                require(a.size <= 1) { HELP }
                return "0\n" + device.readEditor(a.firstOrNull()?.toInt() ?: 0)
            }
            "wait" -> {
                val condition = a.firstOrNull() ?: error(HELP)
                size(if (condition == "stable") 2 else 3)
                val ms = Waits.millis(a.last().toDouble())
                val target = if (a.size == 3) a[1] else null
                return if (device.waitFor(condition, target, ms)) "0\n" else "1\nTimed out waiting for $condition"
            }
            "launch" -> { size(1); device.launchApp(a[0]) }
            "key" -> { size(1); device.pressKey(a[0]) }
            "type" -> { size(1); device.typeText(a[0], clearFirst = false, elementId = null, submit = false) }
            "tap", "hold" -> { size(2); device.tapPoint(pixel(0), pixel(1), op == "hold") }
            "tap-text" -> { size(1); device.tapLabel(a[0]) }
            "swipe" -> {
                size(5)
                val ms = a[4].toInt()
                require(ms in 1..3000) { "Swipe duration must be 1..3000 ms" }
                device.swipe(pixel(0), pixel(1), pixel(2), pixel(3), ms)
            }
            else -> error(HELP)
        }
        val failed = result.startsWith("Unknown key") || result.startsWith("No installed app") ||
            result.startsWith("Failed") || result.contains(" failed")
        return if (failed) "1\n$result" else "0\n"
    }

    companion object {
        const val HELP = "au ui | package | read-editor [OFFSET] | launch APP | tap X Y | hold X Y | tap-text EXACT_LABEL | " +
            "type TEXT | key NAME | swipe X1 Y1 X2 Y2 MS | wait text|gone|package TARGET SEC | " +
            "wait stable SEC | wait region_changed X,Y,W,H SEC"
    }
}
