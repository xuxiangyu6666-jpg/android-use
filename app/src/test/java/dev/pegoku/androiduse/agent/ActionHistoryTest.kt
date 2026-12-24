package dev.pegoku.androiduse.agent

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ActionHistoryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun interruptedRunReportsAttemptsWithoutPrivateData() {
        val trace = RunTrace(folder.newFile("run.jsonl"))
        trace.event("observation", "text" to "UI elements:\n(none listed) secret")
        trace.event("model_start", "observeMs" to "2200")
        trace.event("model_end", "durationMs" to "3400")
        trace.event("action_start", "tool" to "batch")
        trace.event("batch_action_start", "tool" to "type_text", "arguments" to "secret")
        trace.event("batch_action_end", "result" to "Typed secret")
        trace.event("action_end", "result" to "secret")
        trace.event("action_start", "tool" to "shell", "arguments" to "secret")
        trace.event("action_end", "result" to "Denied by the safety reviewer: secret")
        trace.event("action_start", "tool" to "swipe", "arguments" to """{"y1":900,"y2":300}""")
        trace.event("run_end")
        val summary = trace.activitySummary()
        assertTrue(summary.contains("3s in completed model calls, 2s observing"))
        assertTrue(summary.contains("1/1 screens"))
        assertTrue(summary.contains("type_text, shell denied"))
        assertTrue(summary.contains("No result recorded for swipe down"))
        assertFalse(summary.contains("secret"))
    }

    @Test fun restoreRequiresUniqueTaskInSameChatAndIsIdempotent() {
        val history = Json.parseToJsonElement("""[
            {"type":"function_call","call_id":"c","name":"operate_phone","arguments":"{\"task\":\"edit\"}"},
            {"type":"function_call_output","call_id":"c","output":"Stopped"}
        ]""").jsonArray
        fun record(name: String) {
            val trace = RunTrace(folder.newFile(name))
            trace.event("run_start", "chatId" to "123", "task" to "edit")
            trace.event("action_start", "tool" to "tap")
            trace.event("action_end", "result" to "Tapped")
        }
        record("a.jsonl")
        assertEquals(history, ActionHistory.restore(folder.root, 456, history))
        val recovered = ActionHistory.restore(folder.root, 123, history)
        assertTrue(recovered.last().jsonObject["output"]!!.jsonPrimitive.content.contains("tap ×1"))
        assertEquals(recovered, ActionHistory.restore(folder.root, 123, recovered))
        record("b.jsonl")
        assertEquals(history, ActionHistory.restore(folder.root, 123, history))
    }
}
