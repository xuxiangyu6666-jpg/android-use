package dev.pegoku.androiduse.device

/** Explicit aliases should never fall through to an unrelated fuzzy match. */
internal fun preferredPackage(name: String): String? = when (name.trim().lowercase()) {
    "gpt", "chatgpt", "chat gpt", "openai", "codex", "com.openai.chatgpt" -> "com.openai.chatgpt"
    "b站", "哔哩哔哩", "bilibili", "tv.danmaku.bili" -> "tv.danmaku.bili"
    else -> null
}
