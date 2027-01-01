package com.pylotlight.actwire

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

internal data class DockPosition(val x: Float = .5f, val y: Float = 1f) {
    // A dock pinned to an edge has a logical anchor beyond its visible center.
    // Start each drag from the actual chip so it follows the very first movement.
    fun drag(dx: Float, dy: Float, area: ControlBounds, width: Int, chipHeight: Int): DockPosition {
        fun shift(anchor: Float, delta: Float, extent: Int, size: Int): Float {
            if (delta == 0f || extent <= size) return anchor
            val radius = size / 2f
            val center = (anchor * extent).coerceIn(radius, extent - radius) + delta
            return when {
                center <= radius -> 0f
                center >= extent - radius -> 1f
                else -> center / extent
            }
        }
        return DockPosition(shift(x, dx, area.width, width), shift(y, dy, area.height, chipHeight))
    }

    fun centerIn(area: ControlBounds, width: Int, chipHeight: Int): Pair<Float, Float> {
        fun axis(anchor: Float, origin: Int, extent: Int, size: Int): Float {
            val radius = size / 2f
            return origin + if (extent <= size) extent / 2f else (anchor * extent).coerceIn(radius, extent - radius)
        }
        return axis(x, area.left, area.width, width) to axis(y, area.top, area.height, chipHeight)
    }

    fun placed(area: ControlBounds, width: Int, height: Int, chipHeight: Int): Pair<Int,Int> {
        val maxLeft = (area.right-width).coerceAtLeast(area.left)
        val maxTop = (area.bottom-height).coerceAtLeast(area.top)
        val left = (area.left+area.width*x-width/2f).roundToInt().coerceIn(area.left,maxLeft)
        val panelOffset = if (y > .5f) (height-chipHeight).coerceAtLeast(0) else 0
        val top = (area.top+area.height*y-chipHeight/2f-panelOffset).roundToInt().coerceIn(area.top,maxTop)
        return left to top
    }

    companion object {
        fun fromCenter(cx: Float, cy: Float, area: ControlBounds, width: Int, chipHeight: Int): DockPosition {
            fun anchor(center: Float, origin: Int, extent: Int, size: Int): Float {
                if (extent <= size) return .5f
                val radius = size / 2f
                val local = center - origin
                return when {
                    local <= radius -> 0f
                    local >= extent - radius -> 1f
                    else -> local / extent
                }
            }
            return DockPosition(
                anchor(cx, area.left, area.width, width),
                anchor(cy, area.top, area.height, chipHeight)
            )
        }
    }
}

/** Pure inertial glide with soft edge rebound. Zero allocations per frame. */
internal class DockFling(
    var cx: Float, var cy: Float, var vx: Float, var vy: Float,
    private val minX: Float, private val maxX: Float,
    private val minY: Float, private val maxY: Float
) {
    companion object {
        const val FRICTION = 5.2f
        const val BOUNCE = 0.28f
        const val STOP_SPEED = 45f
        const val MAX_DT = 0.05f
    }

    /** Advance by `dtSeconds`. Returns true while still moving. */
    fun step(dtSeconds: Float): Boolean {
        val dt = dtSeconds.coerceIn(0f, MAX_DT)
        if (dt <= 0f) return hypot(vx, vy) >= STOP_SPEED
        val decay = exp(-FRICTION * dt)
        cx += vx * dt
        cy += vy * dt
        vx *= decay
        vy *= decay
        if (cx < minX) {
            cx = minX
            if (vx < 0f) vx = -vx * BOUNCE
        } else if (cx > maxX) {
            cx = maxX
            if (vx > 0f) vx = -vx * BOUNCE
        }
        if (cy < minY) {
            cy = minY
            if (vy < 0f) vy = -vy * BOUNCE
        } else if (cy > maxY) {
            cy = maxY
            if (vy > 0f) vy = -vy * BOUNCE
        }
        if (minX >= maxX) vx = 0f
        if (minY >= maxY) vy = 0f
        val moving = hypot(vx, vy) >= STOP_SPEED
        if (!moving) { vx = 0f; vy = 0f }
        return moving
    }

    fun position(area: ControlBounds, width: Int, chipHeight: Int): DockPosition =
        DockPosition.fromCenter(cx, cy, area, width, chipHeight)
}
