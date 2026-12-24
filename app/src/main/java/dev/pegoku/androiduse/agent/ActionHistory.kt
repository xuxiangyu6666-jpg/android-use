package dev.pegoku.androiduse.agent

import java.io.File
import kotlinx.serialization.json.*

/** Only derived facts enter chat. Never copy screen text, typed values, shell output or commands. */
internal object ActionHistory {
    const val MARKER = "\nPhone activity (attempts, not proof of saved changes): "

    private fun JsonObject.value(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
    private fun parse(line: String) = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull()

    fun summary(file: File): String = runCatching {
        val actions = mutableListOf<String>()
        var elapsed = 0L
        var model = 0L
        var observe = 0L
        var empty = 0
        var observations = 0
        var pending: String? = null
        var failed = 0
        var denied = 0
        file.useLines { lines ->
            for (line in lines) {
                val event = parse(line) ?: continue
                elapsed = event.value("elapsedMs")?.toLongOrNull() ?: elapsed
                when (event.value("kind")) {
                    "task_end", "run_end" -> break
                    "model_end" -> model += event.value("durationMs")?.toLongOrNull() ?: 0
                    "model_start" -> observe += event.value("observeMs")?.toLongOrNull() ?: 0
                    "observation" -> {
                        observations++
                        if (event.value("text")?.contains("UI elements:\n(none listed") == true) empty++
                    }
                    "action_start", "batch_action_start" -> {
                        val tool = event.value("tool") ?: continue
                        if (tool == "batch" || tool == "finish") continue
                        pending = tool
                        if (tool == "swipe" || tool == "scroll") {
                            val args = parse(event.value("arguments").orEmpty())
                            if (args != null) pending = "$tool ${scrollDirection(tool, args)}"
                        }
                    }
                    "action_end", "batch_action_end" -> {
                        val action = pending ?: continue
                        val result = event.value("result").orEmpty()
                        val status = when {
                            result.startsWith("Denied", true) || result.startsWith("Error: Denied", true) -> { denied++; " denied" }
                            result.startsWith("Error") || result.startsWith("Skipped") || result.endsWith(" failed") -> { failed++; " failed/skipped" }
                            else -> ""
                        }
                        actions += action + status
                        pending = null
                    }
                }
            }
        }
        if (actions.isEmpty() && pending == null) return ""
        buildString {
            append(MARKER)
            append("${elapsed / 1000}s total, ${model / 1000}s in completed model calls, ${observe / 1000}s observing. ")
            if (empty > 0) append("$empty/$observations screens had no listed UI elements. ")
            append("Counts: ")
            append(actions.groupingBy { it.substringBefore(' ') }.eachCount().entries.joinToString { "${it.key} ×${it.value}" })
            append(". $failed failed/skipped, $denied denied. Last actions in order: ")
            append(actions.takeLast(16).joinToString(", "))
            pending?.let { append(". No result recorded for $it") }
        }.take(1200)
    }.getOrDefault("")

    /** Restore legacy chats only when both the chat and exact task match unambiguously. */
    fun restore(directory: File, chatId: Long, history: List<JsonElement>): List<JsonElement> {
        val tasks = mutableMapOf<String, String>()
        for (item in history.filterIsInstance<JsonObject>()) {
            if (item.value("name") != "operate_phone") continue
            val task = parse(item.value("arguments").orEmpty())?.value("task") ?: continue
            tasks[item.value("call_id") ?: continue] = task
        }
        val missing = history.filterIsInstance<JsonObject>().mapNotNull { item ->
            if (item.value("type") != "function_call_output" || MARKER in item.value("output").orEmpty()) return@mapNotNull null
            val id = item.value("call_id") ?: return@mapNotNull null
            val task = tasks[id] ?: return@mapNotNull null
            if (tasks.values.count { it == task } == 1) id to task else null
        }.toMap()
        if (missing.isEmpty()) return history
        val files = directory.listFiles().orEmpty().filter { it.extension == "jsonl" }.mapNotNull { file ->
            val start = runCatching { file.bufferedReader().use { it.readLine()?.let(::parse) } }.getOrNull()
            if (start?.value("chatId") != chatId.toString()) return@mapNotNull null
            start.value("task") to file
        }.groupBy({ it.first }, { it.second })
        return history.map { item ->
            if (item !is JsonObject || item.value("type") != "function_call_output") return@map item
            val task = missing[item.value("call_id")] ?: return@map item
            val file = files[task]?.singleOrNull() ?: return@map item
            JsonObject(item + ("output" to JsonPrimitive(item.value("output").orEmpty() + summary(file))))
        }
    }
}
