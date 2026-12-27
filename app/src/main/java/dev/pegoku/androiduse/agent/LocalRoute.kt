package dev.pegoku.androiduse.agent

/** Deliberately narrow local grammar: only explicit launches and optional bounded navigation. */
internal data class LocalRoute(val app: String, val direction: String?, val count: Int) {
    companion object {
        private val route = Regex("""(?:请)?(?:帮我)?(?:打开|启动)\s*([\p{L}\p{N}._ +·-]{1,36}?)\s*(?:[，,]\s*)?(?:然后|并|再)?\s*向?([上下])(?:滚动|翻|滑动)([一二两三123]?)(?:次|页|下)?[。！!]?""")
        fun parse(task: String): LocalRoute? {
            val (app,dir,num) = route.matchEntire(task.trim())?.destructured ?: return null
            if (app.isBlank() || app.trim().equals("codex",true) ||
                dev.pegoku.androiduse.LocalCommand.parse("打开" + app.trim()) == null ||
                listOf("不要","禁止","停止","别","不许","无需","取消","并","再","向").any { app.trim().endsWith(it) }) return null
            val count = when (num) { "三","3" -> 3; "二","两","2" -> 2; else -> 1 }
            return LocalRoute(app.trim(),if (dir == "下") "down" else "up",count)
        }
    }
}

// Ignore focus, timestamps and incidental state changes. Labels remain in memory only.
internal fun scrollProgress(before: List<Pair<String, Int>>, after: List<Pair<String, Int>>, down: Boolean): Boolean {
    fun unique(rows: List<Pair<String,Int>>) = rows.filter { it.first.isNotBlank() }
        .groupBy({ it.first }, { it.second }).mapNotNull { (key, ys) ->
            ys.distinct().singleOrNull()?.let { key to it }
        }.toMap()
    val old = unique(before)
    val new = unique(after)
    val moves = old.mapNotNull { (key,y) -> new[key]?.let { if (down) y-it else it-y } }
    if (moves.any { it < -24 }) return false
    if (moves.any { it > 24 }) return true
    // A full-page step can leave only pinned headers in common.
    return (old.keys - new.keys).size >= 2 && (new.keys - old.keys).size >= 2
}
