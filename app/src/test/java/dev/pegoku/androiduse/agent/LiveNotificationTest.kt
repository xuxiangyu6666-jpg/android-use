package dev.pegoku.androiduse.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveNotificationTest {
    @Test
    fun describesActionsInPlainWords() {
        assertEquals("正在打开 Clock", LiveNotification.describe("launch_app app=\"Clock\""))
        assertEquals("正在点击", LiveNotification.describe("tap element=7 long_press=false"))
        assertEquals("正在编辑短信，收件人：555-0142", LiveNotification.describe("compose_sms number=\"555-0142\" text=\"hi\""))
        assertEquals("正在打开 about phone 设置", LiveNotification.describe("open_settings page=\"about_phone\""))
    }

    @Test
    fun summarizesBatches() {
        val batch = """batch actions=[{"action":"tap","element":6,"x":null,"y":null,"text":null},""" +
            """{"action":"type_text","element":8,"x":null,"y":null,"text":"Eiffel Tower"},""" +
            """{"action":"tap","element":3,"x":null,"y":null,"text":null},{"action":"press_key","key":"back"}]"""
        assertEquals("点击 → 输入“Eiffel Tower” → 点击 …", LiveNotification.describe(batch))
    }
}
