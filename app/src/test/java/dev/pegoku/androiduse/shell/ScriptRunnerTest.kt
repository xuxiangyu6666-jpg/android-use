package dev.pegoku.androiduse.shell

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ScriptRunnerTest {
    private fun run(script: String, timeout: Long = 3000, active: () -> Boolean = { true }) =
        ScriptRunner.run(script, timeout, active, { args ->
            when (args.firstOrNull()) {
                "ui" -> "0\nTitle\nReady\nFooter"
                "fail" -> "1\nNo match"
                else -> "0\n" + args.joinToString("|")
            }
        }, System.getenv("AU_TEST_SHELL") ?: "sh")

    @Test fun pipelinesAndSubstitutionsKeepTheBridgeInSync() {
        val script = $$"""
            set -eu
            au ui | grep -q Ready
            au ui | head -n 1
            label=$(au ui | grep Ready)
            au tap "$label" 'a b' 'x\y' '€' ''
            au fail || echo fallback
        """.trimIndent()
        assertEquals("0\nTitle\ntap|Ready|a b|x\\y|€|\nNo match\nfallback\n", run(script))
    }

    @Test fun failureStopsDependentActions() {
        assertEquals("1\nNo match\n", run("au fail && echo continued"))
        assertTrue(run("au type 'two\nlines'").startsWith("2\n"))
    }

    @Test fun filePollingAndUiChecksShareOneScript() {
        val file = File.createTempFile("status ", ".txt")
        try {
            val path = file.absolutePath.replace("'", "'\\''")
            val script = $$"""
                set -eu
                file='$$path'
                until grep -Fq -e 'Ready[1]' "$file"; do
                    sleep 0.01
                    echo 'Ready[1]' > "$file"
                done
                au ui | grep -F Ready && au key back
            """.trimIndent()
            assertEquals("0\nReady\nkey|back\n", run(script))
        } finally {
            file.delete()
        }
    }

    @Test fun cancellationDuringPolling() {
        var checks = 0
        assertTrue(run("while :; do sleep 0.05; done", active = { ++checks < 2 }).startsWith("130\n"))
    }

    @Test fun boundedExecution() {
        assertTrue(run("while :; do :; done", 80).startsWith("124\n"))
        assertTrue(run("echo never", active = { false }).startsWith("130\n"))
        assertEquals(12002, run("yes x | head -n 10000").length)
    }
}
