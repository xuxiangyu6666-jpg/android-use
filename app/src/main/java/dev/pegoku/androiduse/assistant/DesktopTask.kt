package dev.pegoku.androiduse.assistant

// Only direct requests to launch an app. Background playback etc. remain ordinary chat.
private val hiddenFormatting = Regex("""[\u200B\uFEFF\u2060]""")
private val lineBreak = Regex("""[\r\n]+""")
private fun spokenText(text: String) = text.replace(hiddenFormatting, "").replace(lineBreak, " ").trim()

private val spokenLaunch = Regex("""(?:请\s*)?(?:帮我\s*)?(?:在\s*)?(后台|前台)\s*[，,：:]?\s*(?:帮我\s*)?((?:打开|启动|查看|查一下|搜索|读取|帮我看|看看)\s*.+)""")
private fun spokenTask(text: String, mode: String): String? {
    val (requested, task) = spokenLaunch.matchEntire(spokenText(text))?.destructured ?: return null
    if (requested != mode) return null
    return task.takeIf { (!it.endsWith("？") && !it.endsWith("?")) || dev.pegoku.androiduse.agent.BiliFeed.matches(it) }
}

private val runFirst = Regex("""(?:请\s*)?(?:帮我\s*)?在后台(?:运行|执行)\s*[，,。:：、]?\s*(.+)""")
private val runLast = Regex("""(.+?)[\s，,。；;、]*(?:请|帮我|请帮我)?在后台(?:运行|执行)""")

// Recognize a one-shot instruction on the current message, never saved as a mode.
private fun explicitRun(raw: String): String? {
    val s = raw.trimEnd('。','！','!').trimEnd()
    if (s.endsWith('?') || s.endsWith('？') || "前台" in s) return null
    val first = runFirst.matchEntire(s)?.groupValues?.get(1)?.trim()
    if (first != null) return first.takeIf {
        it.isNotBlank() && it.first() !in "吗的是呢，,。:：" && !it.startsWith("什么")
    }
    val task = runLast.matchEntire(s)?.groupValues?.get(1)?.trim() ?: return null
    if (listOf("不要","不能","禁止","别","不","请勿","取消","无需","停止","关闭","怎么","如何","是否","可以","允许","能否","能不能","不让","不想").any { it in task }) return null
    return task.takeIf { it.isNotBlank() && it.last() !in "让能想" }
}

/** Explicit commands go straight to the phone agent, without a chat model turn. */
internal fun desktopTask(text: String): String? {
    val command = text.trim()
    explicitRun(spokenText(command))?.let { return it }
    spokenTask(command,"后台")?.let { return it }
    prefixTask(command,"后台")?.let { return it }
    val prefix = command.takeWhile { !it.isWhitespace() }
    if (prefix != "/desktop" && prefix != "/background") return null
    return command.drop(prefix.length).trim().takeIf { it.isNotEmpty() }
}

private val backgroundPhrase = Regex(
    """(?i)\b(?:in (?:the )?background|off[- ]?screen|(?:on|using|in) (?:a |the )?virtual desktop|en segundo plano|en segon pla)\b""",
)
private val foregroundOrDenial = Regex(
    """(?i)\b(?:foreground|don['’]t|do not|not|never|no|sin|sense|primer plano|primer pla)\b""",
)
private val quoted = Regex("""["“`][^"”`]*["”`]|(?<!\w)'[^']*'(?!\w)""")

// A generated task never grants permission to change displays. Reject unresolved
// background requests instead of guessing that the owner intended main-screen use.
internal enum class Destination { MAIN, VIRTUAL, UNCLEAR }

internal fun plannedDestination(owner: String, hint: String?, task: String, defaultDesktop: Boolean): Destination {
    if (foregroundTask(owner) != null) return Destination.MAIN
    if (desktopTask(owner) != null || requestedBackground(owner, hint)) return Destination.VIRTUAL
    if (defaultDesktop) return Destination.VIRTUAL
    val raw = spokenText(owner).replace(quoted, "").replace(Regex("""\s+"""), "")
    val ambiguous = listOf("在后台", "后台运行", "后台执行", "后台打开", "后台查看", "后台操作", "只允许后台", "虚拟屏")
    if (ambiguous.any { it in raw } || desktopTask(task) != null) return Destination.UNCLEAR
    return Destination.MAIN
}

/** The model identifies the intent, but cannot supply its own authorization text. */
internal fun requestedBackground(ownerText: String, request: String?): Boolean {
    val phrase = request?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    val direct = ownerText.replace(quoted, " ")
    if (!direct.contains(phrase, ignoreCase = true) || !backgroundPhrase.containsMatchIn(phrase)) return false
    return backgroundPhrase.findAll(direct).any { match ->
        val clause = direct.substring(0, match.range.first).substringAfterLast('.').substringAfterLast('\n')
        !foregroundOrDenial.containsMatchIn(clause) && !direct.contains("foreground", ignoreCase = true)
    }
}

private fun prefixTask(raw: String, prefix: String): String? {
    val s = raw.trim()
    if (!s.startsWith(prefix)) return null
    val tail = s.drop(prefix.length)
    if (tail.firstOrNull()?.isWhitespace() != true && !tail.startsWith("：") && !tail.startsWith(":")) return null
    return tail.trimStart().removePrefix("：").removePrefix(":").trim().takeIf { it.isNotEmpty() }
}

internal fun foregroundTask(raw: String) = spokenTask(raw, "前台") ?: prefixTask(raw, "前台") ?: prefixTask(raw, "/foreground")

// Only a verified, launch-only owner request should override background automation.
internal fun useDesktop(raw: String, defaultDesktop: Boolean, installed: (String) -> Boolean = { false }): Boolean = when {
    foregroundTask(raw) != null -> false
    desktopTask(raw) != null -> true
    !defaultDesktop -> false
    dev.pegoku.androiduse.agent.LocalRoute.parse(raw) != null -> true
    else -> {
        val command = dev.pegoku.androiduse.LocalCommand.parse(raw)
        when {
            command == null -> true
            !command.startsWith("app:") -> false
            else -> {
                val name = command.removePrefix("app:")
                dev.pegoku.androiduse.device.launchPackage(name) == null && !installed(name)
            }
        }
    }
}
