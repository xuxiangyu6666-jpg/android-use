package dev.pegoku.androiduse.device

/** Explicit aliases should never fall through to an unrelated fuzzy match. */
internal fun preferredPackage(name: String): String? = when (name.trim().lowercase()) {
    "gpt", "chatgpt", "chat gpt", "openai", "codex", "com.openai.chatgpt" -> "com.openai.chatgpt"
    "b站", "哔哩哔哩", "bilibili", "tv.danmaku.bili" -> "tv.danmaku.bili"
    "微信", "wechat", "com.tencent.mm" -> "com.tencent.mm"
    else -> null
}

internal fun launchPackage(name: String): String? = when (name.trim()) {
    "设置", "系统设置" -> "com.android.settings"
    else -> preferredPackage(name.replace(" ", ""))
}

internal fun exactLauncher(name: String, apps: List<AppInfo>): AppInfo? =
    apps.filter { it.label.equals(name, true) || it.packageName == name }
        .distinctBy { it.packageName }.singleOrNull()
