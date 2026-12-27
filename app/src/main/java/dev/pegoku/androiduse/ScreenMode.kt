package dev.pegoku.androiduse

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

enum class ScreenMode(val title: String, val description: String) {
    ECONOMY("极省模式", "只读控件，不自动截图。遇到纯图片或画布可能无法完成。"),
    SMART("智能模式", "优先读取控件。画面信息不足、操作无效或需要看图时才截图。"),
    VISUAL("视觉模式", "每轮操作都附上高清截图和控件，适合复杂自绘页面。");

    fun needsImage(useful: Boolean, requested: Boolean, stalled: Boolean) =
        this == VISUAL || (this == SMART && (!useful || requested || stalled))

    companion object {
        fun load(value: String?) = entries.firstOrNull { it.name == value } ?: SMART
        fun visualTask(task: String) = listOf("图片里","看图","截图","画面颜色","图片内容","识别图片","图中","屏幕颜色","图标颜色").any { it in task }
    }
}

class TaskUsage : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<TaskUsage>
    var requests = 0
    var shots = 0
    var sent = 0
    var tokens = 0L
    private val start = System.nanoTime()
    fun summary(mode: ScreenMode) = buildString {
        append(mode.title).append(" · 执行请求 ").append(requests)
        append(" 次 · 截图 ").append(shots).append(" 张 · 发图 ").append(sent).append(" 张")
        if (tokens > 0) append(" · 已报告 ").append(tokens).append(" tokens")
        append(" · ").append((System.nanoTime() - start) / 100_000_000L / 10.0).append(" 秒")
    }
}

internal object LocalCommand {
    fun parse(text: String): String? {
        val s = text.trim().trimEnd('。','！','!').removePrefix("请").trimStart().removePrefix("帮我").trim()
        return when (s) {
            "回桌面","返回桌面","回到桌面","回到主屏幕","返回主屏幕" -> "home"
            "调高音量","音量调高一格","音量加一格","音量加大一点","调大音量" -> "volume_up"
            "调低音量","音量调低一格","音量减一格","音量调小一点","调小音量" -> "volume_down"
            else -> {
                val name = Regex("""(?:打开|启动)\s*([\p{L}\p{N}._ +·-]{1,36})""").matchEntire(s)?.groupValues?.get(1)?.trim() ?: return null
                if (name.equals("codex",true) || name.isBlank() || listOf("然后","并且","并打开","之后","再","接着","发送","发消息","帮我","并返回","并搜索").any { it in name }) null else "app:$name"
            }
        }
    }
}

// A delta is always relative to the one baseline still included in the stateless request.
internal fun controlsDelta(base: String, current: String): String? {
    if (base.isBlank() || current.isBlank()) return null
    if (base == current) return "Same controls and ids as baseline."
    if (current.length < 700) return null
    val old = base.lines()
    val now = current.lines()
    if (old.size != now.size) return null
    val changed = mutableListOf<String>()
    for (i in old.indices) {
        if (old[i] == now[i]) continue
        if (!now[i].startsWith("[") || old[i].substringBefore(']') != now[i].substringBefore(']')) return null
        changed += now[i]
    }
    val patch = changed.joinToString("\n")
    if (patch.length > current.length / 8) return null
    return "Replace these baseline ids, all others unchanged:\n$patch"
}
