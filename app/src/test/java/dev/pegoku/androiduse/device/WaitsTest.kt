package dev.pegoku.androiduse.device

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WaitsTest {
    @Test fun duration() {
        assertEquals(5000L, Waits.millis(5.0))
        assertEquals(125L, Waits.millis(0.125))
        for (invalid in listOf(0.0, -1.0, 121.0, Double.NaN)) {
            assertTrue(runCatching { Waits.millis(invalid) }.isFailure)
        }
    }

    @Test fun pollsImmediatelyAndStopsOnMatch() = runBlocking {
        var time = 0L
        val samples = mutableListOf<Long>()
        assertTrue(Waits.until(2000, now = { time }, sleep = { time += it }) {
            samples += time
            time >= 500
        })
        assertEquals(listOf(0L, 250L, 500L), samples)
    }

    @Test fun timeoutIncludesProbeTime() = runBlocking {
        var time = 0L
        assertFalse(Waits.until(400, now = { time }, sleep = { time += it }) {
            time += 50
            false
        })
        assertEquals(400L, time)
        assertFalse(Waits.until(10, now = { time }) { time += 11; true })
    }

    @Test fun regionBoundsAndNoise() {
        assertEquals(Region(10, 4, 20, 6), Region.parse("10,4, 20,6", 30, 10))
        for (invalid in listOf("-1,0,1,1", "1,1,0,4", "1,1,2147483647,3", "0,1,2")) {
            assertTrue(runCatching { Region.parse(invalid, 30, 10) }.isFailure)
        }
        val before = IntArray(200)
        val after = IntArray(200) { 0x101010 }
        after[0] = 0xff0000
        assertFalse(Waits.changed(before, after))
        after[1] = 0xff
        assertTrue(Waits.changed(before, after))
    }
}
