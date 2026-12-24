package dev.pegoku.androiduse.agent

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

/** Track completed gestures between observations, independent of exact coordinates or duration. */
internal class NavigationLoop {
    private val directions = ArrayDeque<String>()
    private var unchanged = 0
    private var pending = false

    fun reset() {
        directions.clear()
        unchanged = 0
        pending = false
    }

    fun action(tool: String, args: JsonObject) {
        val direction = when (tool) {
            "scroll", "swipe" -> scrollDirection(tool, args)
            "tap" -> null
            else -> return reset()
        }
        pending = true
        if (direction == null) directions.clear() else {
            directions.addLast(direction)
            if (directions.size > 8) directions.removeFirst()
        }
    }

    enum class Decision { CONTINUE, WARN, STOP }

    fun observe(sameScreen: Boolean): Decision {
        if (!pending) return Decision.CONTINUE
        pending = false
        unchanged = if (sameScreen) unchanged + 1 else 0
        val reversals = directions.zipWithNext().count { (a, b) ->
            (a == "up" && b == "down") || (a == "down" && b == "up") ||
                (a == "left" && b == "right") || (a == "right" && b == "left")
        }
        return when {
            unchanged >= 5 || reversals >= 5 -> Decision.STOP
            unchanged >= 3 || reversals >= 3 -> Decision.WARN
            else -> Decision.CONTINUE
        }
    }
}

internal fun scrollDirection(tool: String, args: JsonObject): String {
    if (tool == "scroll") return args["direction"]?.jsonPrimitive?.content ?: "down"
    fun coord(key: String) = args[key]?.jsonPrimitive?.doubleOrNull ?: 0.0
    val dx = coord("x2") - coord("x1")
    val dy = coord("y2") - coord("y1")
    // Express direction as content navigation, like scroll.
    return if (abs(dx) > abs(dy)) {
        if (dx < 0) "right" else "left"
    } else if (dy < 0) "down" else "up"
}
