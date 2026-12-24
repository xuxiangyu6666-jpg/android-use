package dev.pegoku.androiduse.agent

import dev.pegoku.androiduse.agent.NavigationLoop.Decision.*
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationLoopTest {
    private val loop = NavigationLoop()

    @Test fun changingCoordinatesCannotHideBackAndForthSwipes() {
        val results = listOf(1127 to 395, 330 to 895, 1140 to 330, 330 to 850, 1160 to 320, 330 to 850).map { (start, end) ->
            loop.action("swipe", buildJsonObject { put("y1", start); put("y2", end) })
            loop.observe(false)
        }
        assertEquals(listOf(CONTINUE, CONTINUE, CONTINUE, WARN, WARN, STOP), results)
    }

    @Test fun scrollingThroughChangingContentIsAllowed() {
        repeat(20) {
            loop.action("scroll", buildJsonObject { put("direction", "down") })
            assertEquals(CONTINUE, loop.observe(false))
        }
    }

    @Test fun unchangedTapsAreBoundedAndSteeringResetsTheLimit() {
        repeat(5) {
            loop.action("tap", buildJsonObject {})
            assertEquals(listOf(CONTINUE, CONTINUE, WARN, WARN, STOP)[it], loop.observe(true))
        }
        loop.reset()
        loop.action("tap", buildJsonObject {})
        assertEquals(CONTINUE, loop.observe(true))
    }
}
