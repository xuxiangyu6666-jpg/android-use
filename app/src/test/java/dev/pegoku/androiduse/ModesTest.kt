package dev.pegoku.androiduse

import dev.pegoku.androiduse.agent.Tools
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ModesTest {
    @Test fun defaultAndStoredMode() {
        assertEquals(ScreenMode.SMART, ScreenMode.load(null))
        assertEquals(ScreenMode.SMART, ScreenMode.load("old"))
        for (mode in ScreenMode.entries) assertEquals(mode, ScreenMode.load(mode.name))
    }
    @Test fun economyAndVisualDoNotDependOnFallbacks() {
        val both = listOf(true,false)
        for (a in both) for (b in both) for (c in both) {
            assertFalse(ScreenMode.ECONOMY.needsImage(a,b,c))
            assertTrue(ScreenMode.VISUAL.needsImage(a,b,c))
        }
    }
    @Test fun smartUsesTextUntilNeeded() {
        assertFalse(ScreenMode.SMART.needsImage(true,false,false))
        assertTrue(ScreenMode.SMART.needsImage(false,false,false))
        assertTrue(ScreenMode.SMART.needsImage(true,true,false))
        assertTrue(ScreenMode.SMART.needsImage(true,false,true))
        assertFalse(ScreenMode.visualTask("打开设置"))
        assertTrue(ScreenMode.visualTask("请识别图片中的内容"))
    }
    @Test fun imageRequestExposedOnlyWhenEnabled() {
        fun names(enabled: Boolean) = Tools.definitions(false,false,enabled).map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertFalse("inspect_screen" in names(false))
        assertTrue("inspect_screen" in names(true))
        assertTrue("batch" in names(false))
        assertFalse("shell" in names(false))
    }
    @Test fun onlySimpleCommands() {
        assertEquals("home",LocalCommand.parse("请返回桌面。"))
        assertEquals("app:B 站",LocalCommand.parse("打开 B 站"))
        assertEquals("volume_down",LocalCommand.parse("音量减一格"))
        assertEquals("volume_up",LocalCommand.parse("音量加一格"))
        for (s in listOf("打开 Codex","打开微信再发消息","不要打开微信","打开B站然后返回桌面","返回桌面并截图","打开微信，给他打电话","音量加一格？","打开微信并搜索文件"))
            assertNull(s,LocalCommand.parse(s))
    }
    @Test fun scopedUpdatesKeepIds() {
        val full = (1..100).joinToString("\n") { "[$it] item $it tap" }
        val patch = controlsDelta(full,full.replace("[42] item 42","[42] changed"))
        assertTrue(patch!!.contains("[42] changed"))
        assertFalse(patch.contains("[41]"))
        assertNull(controlsDelta(full,full.replace("[42]","[201]")))
        assertNull(controlsDelta(full,full+"\n[101] new"))
        assertNull(controlsDelta(full,full.replace("item","other")))
        assertTrue(controlsDelta(full,full)!!.length < 50)
    }
    @Test fun statsDistinguishCaptureFromUpload() {
        val u = TaskUsage()
        u.shots = 2
        u.sent = 1
        u.requests = 3
        u.tokens = 200
        val s = u.summary(ScreenMode.SMART)
        assertTrue(s.contains("执行请求 3 次 · 截图 2 张 · 发图 1 张"))
        assertTrue(s.contains("200 tokens"))
    }
}
