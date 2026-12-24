package dev.pegoku.androiduse.assistant

/** Persist the BCP 47 tag so the choice is independent of the display language. */
enum class SpeechLanguage(val tag: String?, val label: String) {
    Automatic(null, "Automatic"),
    EnglishUS("en-US", "English (US)"),
    EnglishUK("en-GB", "English (UK)"),
    Spanish("es-ES", "Español (España)"),
    SpanishMexico("es-MX", "Español (México)"),
    Catalan("ca-ES", "Català");

    companion object {
        fun fromTag(tag: String?) = entries.firstOrNull { it.tag == tag } ?: Automatic
    }
}
