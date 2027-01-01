package com.pylotlight.actwire

import kotlin.math.roundToInt

internal data class DockPosition(val x: Float = .5f, val y: Float = 1f) {
    fun moved(dx: Float, dy: Float, width: Int, height: Int) = DockPosition(
        (x + dx / width.coerceAtLeast(1)).coerceIn(0f,1f),
        (y + dy / height.coerceAtLeast(1)).coerceIn(0f,1f))
    fun placed(area: ControlBounds, width: Int, height: Int, chipHeight: Int): Pair<Int,Int> {
        val maxLeft = (area.right-width).coerceAtLeast(area.left)
        val maxTop = (area.bottom-height).coerceAtLeast(area.top)
        val left = (area.left+area.width*x-width/2f).roundToInt().coerceIn(area.left,maxLeft)
        val panelOffset = if (y > .5f) (height-chipHeight).coerceAtLeast(0) else 0
        val top = (area.top+area.height*y-chipHeight/2f-panelOffset).roundToInt().coerceIn(area.top,maxTop)
        return left to top
    }
}
