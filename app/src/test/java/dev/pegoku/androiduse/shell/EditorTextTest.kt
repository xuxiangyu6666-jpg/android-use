package dev.pegoku.androiduse.shell

import org.junit.Assert.*
import org.junit.Test

class EditorTextTest {
    @Test fun noStaleOrUnrelatedClip() {
        assertFalse(EditorText.fresh(100, 110, 100, "app", "app"))
        assertFalse(EditorText.fresh(100, 110, 105, "app", "app"))
        assertFalse(EditorText.fresh(100, 110, 111, "app", "other"))
        assertFalse(EditorText.fresh(100, 110, 111, "app", null))
        assertTrue(EditorText.fresh(100, 110, 111, "app", "app"))
    }

    @Test fun preservesIndentationAndSplitsBetweenCodePoints() {
        val first = " ".repeat(EditorText.PAGE - 1)
        val last = "📱\n  - item\n"
        val text = first + last
        val page = EditorText.page(text, 0)
        assertTrue(page.contains("offset ${first.length}"))
        assertEquals(first, page.substringAfter('\n'))
        assertEquals(last, EditorText.page(text, first.length).substringAfter('\n'))
        assertEquals("", EditorText.page("", 0).substringAfter('\n'))
        assertThrows(IllegalArgumentException::class.java) { EditorText.page(text, -1) }
    }
}
