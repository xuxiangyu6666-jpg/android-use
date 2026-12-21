package dev.pegoku.androiduse.device

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.math.abs
import kotlin.math.ceil

internal object Waits {
    fun millis(seconds: Double): Long {
        require(seconds > 0 && seconds <= 120) { "seconds must be positive and at most 120" }
        return ceil(seconds * 1000).toLong()
    }

    /** Check immediately, then sleep only until the next sample or deadline. */
    suspend fun until(
        timeoutMs: Long,
        intervalMs: Long = 250,
        now: () -> Long = { System.nanoTime() / 1_000_000 },
        sleep: suspend (Long) -> Unit = { delay(it) },
        check: suspend (remainingMs: Long) -> Boolean,
    ): Boolean {
        val deadline = now() + timeoutMs
        while (true) {
            currentCoroutineContext().ensureActive()
            val remaining = deadline - now()
            if (remaining <= 0) return false
            if (check(remaining)) return now() <= deadline
            sleep(minOf(intervalMs, (deadline - now()).coerceAtLeast(0)))
        }
    }

    // Ignore tiny color fluctuations. A change must affect at least 1% of the region.
    fun changed(before: IntArray, after: IntArray): Boolean {
        require(before.isNotEmpty() && before.size == after.size)
        var count = 0
        for (i in before.indices) {
            val a = before[i]
            val b = after[i]
            if (abs((a and 255) - (b and 255)) >= 24 ||
                abs((a shr 8 and 255) - (b shr 8 and 255)) >= 24 ||
                abs((a shr 16 and 255) - (b shr 16 and 255)) >= 24
            ) {
                if (++count * 100 >= before.size) return true
            }
        }
        return false
    }
}

internal data class Region(val x: Int, val y: Int, val width: Int, val height: Int) {
    companion object {
        fun parse(text: String, screenWidth: Int, screenHeight: Int): Region {
            val parts = text.split(',').map { it.trim().toInt() }
            require(parts.size == 4) { "Expected x,y,width,height" }
            val (x, y, w, h) = parts
            require(x >= 0 && y >= 0 && w > 0 && h > 0 && w <= screenWidth - x && h <= screenHeight - y) {
                "Region outside screenshot"
            }
            return Region(x, y, w, h)
        }
    }

    fun pixels(bitmap: android.graphics.Bitmap) = IntArray(width * height).also {
        bitmap.getPixels(it, 0, width, x, y, width, height)
    }
}
