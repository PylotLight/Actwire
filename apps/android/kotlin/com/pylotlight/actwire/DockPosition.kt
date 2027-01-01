package com.pylotlight.actwire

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

    fun placed(area: ControlBounds, width: Int, height: Int, chipHeight: Int): Pair<Int,Int> {
        val maxLeft = (area.right-width).coerceAtLeast(area.left)
        val maxTop = (area.bottom-height).coerceAtLeast(area.top)
        val left = (area.left+area.width*x-width/2f).roundToInt().coerceIn(area.left,maxLeft)
        val panelOffset = if (y > .5f) (height-chipHeight).coerceAtLeast(0) else 0
        val top = (area.top+area.height*y-chipHeight/2f-panelOffset).roundToInt().coerceIn(area.top,maxTop)
        return left to top
    }
}
