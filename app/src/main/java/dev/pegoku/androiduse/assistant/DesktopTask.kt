package dev.pegoku.androiduse.assistant

/** Explicit commands go straight to the phone agent, without a chat model turn. */
internal fun desktopTask(text: String): String? {
    val command = text.trim()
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
