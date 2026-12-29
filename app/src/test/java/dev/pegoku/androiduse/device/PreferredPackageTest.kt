package dev.pegoku.androiduse.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreferredPackageTest {
    @Test fun aliasesResolveToExpectedPackage() {
        listOf("GPT", " ChatGPT ", "Codex", "chat gpt", "com.openai.chatgpt").forEach {
            assertEquals("com.openai.chatgpt", preferredPackage(it))
        }
        listOf("B站", "哔哩哔哩", "BiliBili").forEach {
            assertEquals("tv.danmaku.bili", preferredPackage(it))
        }
        assertNull(preferredPackage("Codex Notes"))
        assertNull(preferredPackage("  "))
    }
}
