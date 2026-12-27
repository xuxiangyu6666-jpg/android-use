package dev.pegoku.androiduse

import dev.pegoku.androiduse.agent.BiliFeed
import dev.pegoku.androiduse.assistant.*
import org.junit.Assert.*
import org.junit.Test

class FeedRouteTest {
    private val message = "在后台打开哔哩哔哩，告诉我首页推荐了哪些视频"
    @Test fun ownerChoosesDisplayEvenWithRewrittenTask() {
        for (text in listOf(message, message+"？", "\u200b$message", message.replace("，","，\n"),"打开B站查看首页推荐视频，在后台运行")) {
            assertEquals(Destination.VIRTUAL,plannedDestination(text,null,"打开哔哩哔哩（tv.danmaku.bili）",false))
            assertTrue(BiliFeed.matches(desktopTask(text)!!))
        }
        assertEquals(Destination.MAIN,plannedDestination("打开B站","在后台","打开B站",false))
        assertEquals(Destination.UNCLEAR,plannedDestination("打开B站",null,message,false))
        assertEquals(Destination.UNCLEAR,plannedDestination("只允许后台查看视频",null,"打开B站",false))
    }
    @Test fun unrelatedActionsDoNotMatch() {
        for (task in listOf("打开B站","打开哔哩哔哩播放推荐视频","打开B站搜索视频","打开B站查看首页推荐视频并点赞"))
            assertFalse(BiliFeed.matches(task))
    }
    @Test fun requireVisibleTitlesAndHome() {
        val rows = listOf("首页","推荐","一台打印机的组装过程","机械原理教学入门")
        assertTrue(BiliFeed.pageReady(rows))
        assertFalse(BiliFeed.pageReady(rows.drop(1)))
        assertEquals(rows.takeLast(2),BiliFeed.verifiedTitles("""["一台打印机的组装过程","不存在的标题","首页","机械原理教学入门"]""",rows))
        assertTrue(BiliFeed.verifiedTitles("malformed",rows).isEmpty())
    }
}
