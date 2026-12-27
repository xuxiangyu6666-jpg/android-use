package dev.pegoku.androiduse.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class DesktopTaskTest {
    @Test fun requiresExplicitCommandAndTask() {
        assertEquals("check prices", desktopTask("/background check prices"))
        assertEquals("check prices", desktopTask("  /desktop   check prices "))
        assertEquals("open Maps\nfind parks", desktopTask("/desktop\nopen Maps\nfind parks"))
        for (text in listOf("/desktop", "/desktop   ", "/desktops open Maps", "explain /desktop", "normal task")) {
            assertNull(desktopTask(text))
        }
    }

    @Test fun requiresEvidenceFromThisMessage() {
        assertTrue(requestedBackground("Compare prices in the background", "in the background"))
        assertTrue(requestedBackground("Do this off-screen please", "Do this off-screen"))
        assertTrue(requestedBackground("Busca hoteles en segundo plano", "en segundo plano"))
        assertTrue(requestedBackground("En segon pla, obre Maps", "en segon pla"))
        assertFalse(requestedBackground("Check again", "in the background"))
        assertFalse(requestedBackground("", "off-screen"))
        assertFalse(requestedBackground("Play music in the background", null))
        assertFalse(requestedBackground("Change the background", "background"))
        assertFalse(requestedBackground("Open Amazon", "Open Amazon"))
    }

    @Test fun ignoresQuotesAndDenials() {
        assertFalse(requestedBackground("Search for 'in the background'", "in the background"))
        assertFalse(requestedBackground("Don't run this in the background", "in the background"))
        assertFalse(requestedBackground("Do NOT do this off-screen", "off-screen"))
        assertFalse(requestedBackground("No lo hagas en segundo plano", "en segundo plano"))
        assertFalse(requestedBackground("Run in the background? Actually use foreground", "in the background"))
    }

    @Test fun k80RecommendationOriginalMessage() {
        val raw = "在后台打开哔哩哔哩，告诉我首页推荐了哪些视频"
        assertEquals("打开哔哩哔哩，告诉我首页推荐了哪些视频",desktopTask(raw))
        assertTrue(useDesktop(raw,false))
    }
}
