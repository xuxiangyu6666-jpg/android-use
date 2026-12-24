package dev.pegoku.androiduse.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeechLanguageTest {
    @Test fun defaultsToAutomatic() {
        assertNull(SpeechLanguage.Automatic.tag)
        assertEquals(SpeechLanguage.Automatic, SpeechLanguage.fromTag(null))
        assertEquals(SpeechLanguage.Automatic, SpeechLanguage.fromTag("unknown"))
    }

    @Test fun manualChoicesRoundTripAsLanguageTags() {
        for (choice in SpeechLanguage.entries) {
            assertEquals(choice, SpeechLanguage.fromTag(choice.tag))
        }
        assertEquals(SpeechLanguage.Spanish, SpeechLanguage.fromTag("es-ES"))
        assertEquals(SpeechLanguage.Catalan, SpeechLanguage.fromTag("ca-ES"))
        assertEquals(SpeechLanguage.EnglishUK, SpeechLanguage.fromTag("en-GB"))
    }
}
