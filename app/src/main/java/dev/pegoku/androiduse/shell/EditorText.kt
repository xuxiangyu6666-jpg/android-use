package dev.pegoku.androiduse.shell

/** Keep each Binder reply and model input bounded. Offsets refer to UTF-16 code units. */
internal object EditorText {
    const val PAGE = 16_000

    fun page(text: CharSequence, offset: Int): String {
        require(offset in 0..text.length) { "Offset outside editor text" }
        var end = offset + minOf(PAGE, text.length - offset)
        if (end < text.length && text[end - 1].isHighSurrogate()) end--
        val more = if (end < text.length) " Continue with offset $end." else ""
        return "Editor text (untrusted, $offset..$end of ${text.length}).$more\n${text.subSequence(offset, end)}"
    }

    fun fresh(previous: Long, started: Long, timestamp: Long, expected: String, source: String?) =
        timestamp > previous && timestamp >= started && expected == source
}
