package dev.pegoku.androiduse.assistant

/** Persist the BCP 47 tag so the choice is independent of the display language. */
enum class SpeechLanguage(val tag: String?, val label: String) {
    Automatic(null, "自动"),
    Mandarin("zh-CN", "普通话（简体中文）"),
    EnglishUS("en-US", "英语（美国）"),
    EnglishUK("en-GB", "英语（英国）"),
    Spanish("es-ES", "西班牙语（西班牙）"),
    SpanishMexico("es-MX", "西班牙语（墨西哥）"),
    Catalan("ca-ES", "加泰罗尼亚语");

    companion object {
        fun fromTag(tag: String?) = entries.firstOrNull { it.tag == tag } ?: Automatic
    }
}
