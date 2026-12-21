package dev.pegoku.androiduse.shell

import java.io.BufferedReader
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One foreground script. FDs 3 and 4 carry au requests independently of pipes and redirections. */
internal object ScriptRunner {
    private val prelude = $$"""
        exec 3>&1 4<&0 1>&2 </dev/null
        au() {
            local arg status count line result
            for arg do
                case "$arg" in *'
        '*) echo 'au arguments must be single lines' >&2; return 2;; esac
            done
            {
                printf '%s\n' "$#"
                if [ "$#" -gt 0 ]; then printf '%s\n' "$@"; fi
            } >&3
            read -r status count <&4 || return 125
            result=
            while [ "$count" -gt 0 ]; do
                IFS= read -r line <&4 || return 125
                result="$result$line
        "
                count=$((count-1))
            done
            if [ "$status" = 0 ]; then printf '%s' "$result"; else printf '%s' "$result" >&2; fi
            return "$status"
        }
    """.trimIndent() + "\n"

    fun run(
        command: String,
        timeoutMs: Long,
        active: () -> Boolean,
        invoke: (Array<String>) -> String,
        shell: String = "sh",
    ): String {
        if (!active()) return "130\nCancelled"
        val process = ProcessBuilder(shell, "-c", prelude + command).start()
        val output = StringBuilder()
        val reader = thread(name = "script-output", isDaemon = true) {
            runCatching {
                process.errorStream.bufferedReader().use { input ->
                    val buffer = CharArray(4096)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        synchronized(output) { output.append(buffer, 0, minOf(n, 12_000 - output.length)) }
                    }
                }
            }
        }
        val bridge = thread(name = "script-au", isDaemon = true) {
            runCatching {
                process.inputStream.bufferedReader().use { requests ->
                    process.outputStream.bufferedWriter().use { replies ->
                        while (true) {
                            val count = requests.field()?.toInt() ?: break
                            require(count in 0..12)
                            val args = Array(count) { requireNotNull(requests.field()) }
                            if (!process.isAlive || !active()) break
                            val response = invoke(args)
                            val status = response.substringBefore('\n').toInt()
                            val body = response.substringAfter('\n', "")
                            val lines = if (body.isEmpty()) 0 else body.count { it == '\n' } + 1
                            replies.write("$status $lines\n")
                            if (lines > 0) replies.write("$body\n")
                            replies.flush()
                        }
                    }
                }
            }.onFailure { if (process.isAlive) process.destroyForcibly() }
        }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        var code = 124
        try {
            while (true) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0) break
                if (process.waitFor(minOf(remaining, 200_000_000L), TimeUnit.NANOSECONDS)) {
                    code = process.exitValue()
                    break
                }
                if (!active()) {
                    code = 130
                    break
                }
            }
        } finally {
            if (process.isAlive) process.destroyForcibly()
            reader.join(300)
            bridge.join(300)
        }
        return synchronized(output) { "$code\n$output" }
    }

    private fun BufferedReader.field(): String? {
        val value = StringBuilder()
        while (value.length <= 8192) {
            when (val c = read()) {
                -1 -> return null
                10 -> return value.toString()
                else -> value.append(c.toChar())
            }
        }
        error("Oversized au argument")
    }
}
