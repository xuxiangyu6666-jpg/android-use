package dev.pegoku.androiduse

import dev.pegoku.androiduse.agent.LocalRoute
import dev.pegoku.androiduse.agent.scrollProgress
import dev.pegoku.androiduse.assistant.*
import dev.pegoku.androiduse.device.permitsDisplay
import org.junit.Assert.*
import org.junit.Test

class BackgroundTest {
    @Test fun scopeCannotCrossDisplays() {
        for (id in listOf(-1,0,1,17)) {
            assertFalse(permitsDisplay(false,true,id))
            assertFalse(permitsDisplay(false,false,id))
            assertEquals(id > 0, permitsDisplay(true,true,id))
            assertEquals(id == 0, permitsDisplay(true,false,id))
        }
    }
    @Test fun chinesePrefixesAreExplicit() {
        assertEquals("打开设置", desktopTask("后台：打开设置"))
        assertEquals("打开微信",desktopTask("后台 打开微信"))
        assertEquals("返回桌面",foregroundTask("前台: 返回桌面"))
        for (s in listOf("后台播放音乐","讲讲后台：这个词","不要后台执行","后台：","“后台 打开微信”")) assertNull(desktopTask(s))
    }
    @Test fun defaultAndOverride() {
        assertFalse(useDesktop("打开微信",true))
        assertFalse(useDesktop("打开微信",false))
        assertTrue(useDesktop("后台：打开设置",false))
        assertFalse(useDesktop("前台：打开设置",true))
        assertFalse(useDesktop("返回桌面",true))
        assertTrue(useDesktop("后台：返回桌面",true))
    }
    @Test fun boundedScrollRecipe() {
        assertEquals(LocalRoute("设置","down",1),LocalRoute.parse("打开设置，向下滚动一次"))
        assertEquals(LocalRoute("B站","up",2),LocalRoute.parse("打开B站然后向上滑动两次"))
        for (s in listOf("打开设置，向下滚动十次","打开设置，向下滚动一次再修改密码","打开Codex，向下滚动一次","打开微信，发送消息","返回桌面"))
            assertNull(s,LocalRoute.parse(s))
    }

    @Test fun unpunctuatedScrollGoesLocal() {
        for (text in listOf("打开设置向下滚动一次","打开设置 向下滚动一次","请帮我打开设置向下滑动1次。","打开设置然后向下滚动一次")) {
            assertEquals(LocalRoute("设置","down",1),LocalRoute.parse(text))
            assertTrue(useDesktop(text,true))
        }
        assertEquals(LocalRoute("系统设置","up",2),LocalRoute.parse("打开系统设置向上滚动两次"))
    }
    @Test fun doNotTreatLongerRequestsAsScroll() {
        for (text in listOf("打开设置不要向下滚动一次","打开设置向下滚动四次","打开设置向下滚动一次并点击","不要打开设置向下滚动一次","打开设置向下滚动一次？"))
            assertNull(text, LocalRoute.parse(text))
    }

    @Test fun verifyScrollFromRows() {
        val old = listOf("设置" to 30, "显示" to 200, "声音" to 400)
        val next = listOf("设置" to 30, "声音" to 200, "应用" to 400)
        assertTrue(scrollProgress(old,next,true))
        assertTrue(scrollProgress(next,old,false))
        assertFalse(scrollProgress(old,next,false))
        assertFalse(scrollProgress(old,old,true))
        assertFalse(scrollProgress(old,old.dropLast(1) + ("新通知" to 400), true))
        assertFalse(scrollProgress(old,emptyList(),true))
        assertTrue(scrollProgress(old,listOf("设置" to 30,"蓝牙" to 200,"网络" to 400),true))
    }

    @Test fun showSimpleLaunchOnMainScreen() {
        for (name in listOf("哔哩哔哩","B站","B 站","bilibili","tv.danmaku.bili")) {
            assertEquals("tv.danmaku.bili",dev.pegoku.androiduse.device.launchPackage(name))
            assertFalse(useDesktop("打开$name",true) { error("should not enumerate installed apps") })
            assertFalse(useDesktop("请帮我启动 $name！",true))
            assertTrue(useDesktop("后台：打开$name",false))
            assertTrue(useDesktop("后台：打开$name",true))
        }
        assertFalse(useDesktop("打开设置",true))
    }
    @Test fun preserveAutomaticTasksAndOverrides() {
        for (text in listOf("打开哔哩哔哩向下滑动一次","打开B站搜索动画","打开设置向下滚动一次","打开哔哩哔哩，搜索视频","打开勿扰模式","打开 Codex")) {
            assertTrue(text,useDesktop(text,true))
            assertFalse(useDesktop("前台：$text",true))
        }
        assertTrue(useDesktop("打开设置向下滑动一次",true) { true })
    }
    @Test fun checkOtherLauncherLabels() {
        val apps = listOf("x","y").map { dev.pegoku.androiduse.device.AppInfo("相册",it,"Main") }
        assertTrue(useDesktop("打开相册",true) { dev.pegoku.androiduse.device.exactLauncher(it,apps) != null })
        assertFalse(useDesktop("打开相册",true) { dev.pegoku.androiduse.device.exactLauncher(it,apps.take(1)) != null })
    }

    @Test fun noColonRequired() {
        for (prefix in listOf("后台","在后台","请帮我在后台","后台帮我","后台，","在后台 ")) {
            val raw = prefix + "打开哔哩哔哩"
            assertEquals("打开哔哩哔哩",desktopTask(raw))
            assertTrue(useDesktop(raw,false))
        }
        assertEquals("启动B站",desktopTask("后台启动B站"))
        assertEquals("打开设置向下滑动一次",foregroundTask("前台打开设置向下滑动一次"))
        assertFalse(useDesktop("在前台打开设置向下滑动一次",true))
        for (s in listOf("怎么在后台打开B站","不要后台打开微信","后台播放音乐","后台打开B站？","“后台打开B站”"))
            assertNull(desktopTask(s))
    }

    @Test fun explicitBackgroundOnlyForOneMessage() {
        val task = "打开设置向下滑动一次"
        for (raw in listOf("在后台运行，$task","在后台运行$task","$task，在后台运行。","$task 在后台运行", "${task}在后台运行", "$task。请在后台执行！")) {
            assertEquals(raw,task,desktopTask(raw))
            assertTrue(useDesktop(raw,false))
            assertEquals(LocalRoute("设置","down",1),LocalRoute.parse(desktopTask(raw)!!))
            assertFalse(useDesktop(task,false))
        }
        for (text in listOf("打开哔哩哔哩","打开B站搜索动画","打开设置向下滑动一次","查询天气","打开相册"))
            assertFalse(text,useDesktop(text,false))
    }
    @Test fun ordinaryDiscussionDoesNotSelectVirtualDisplay() {
        for (s in listOf("在后台运行","不要在后台运行","打开设置，不要在后台运行","为什么不能在后台运行","在后台运行吗","在后台运行的应用","“在后台运行，打开B站”","打开设置在后台运行？"))
            assertNull(s, desktopTask(s))
    }
}
