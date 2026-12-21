package dev.pegoku.androiduse.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopTaskTest {
    @Test fun requiresExplicitCommandAndTask() {
        assertEquals("check prices", desktopTask("  /desktop   check prices "))
        assertEquals("open Maps\nfind parks", desktopTask("/desktop\nopen Maps\nfind parks"))
        for (text in listOf("/desktop", "/desktop   ", "/desktops open Maps", "explain /desktop", "normal task")) {
            assertNull(desktopTask(text))
        }
    }
}
