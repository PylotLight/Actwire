package com.pylotlight.actwire

import kotlin.math.roundToInt

/** Thin adapter delegating dock clamping & inertia physics to Blood (`pkg/core/hud.blood`). */
internal data class DockPosition(val x: Float = .5f, val y: Float = 1f) {
    fun drag(dx: Float, dy: Float, area: ControlBounds, width: Int, chipHeight: Int): DockPosition =
        DockPosition(
            Native.dockShift(x.toDouble(), dx.toDouble(), area.width, width).toFloat(),
            Native.dockShift(y.toDouble(), dy.toDouble(), area.height, chipHeight).toFloat()
        )

    fun centerIn(area: ControlBounds, width: Int, chipHeight: Int): Pair<Float, Float> {
        fun axis(anchor: Float, origin: Int, extent: Int, size: Int): Float {
            val radius = size / 2f
            return origin + if (extent <= size) extent / 2f else (anchor * extent).coerceIn(radius, extent - radius)
        }
        return axis(x, area.left, area.width, width) to axis(y, area.top, area.height, chipHeight)
    }

    fun placed(area: ControlBounds, width: Int, height: Int, chipHeight: Int): Pair<Int, Int> {
        val maxLeft = (area.right - width).coerceAtLeast(area.left)
        val maxTop = (area.bottom - height).coerceAtLeast(area.top)
        val left = (area.left + area.width * x - width / 2f).roundToInt().coerceIn(area.left, maxLeft)
        val panelOffset = if (y > .5f) (height - chipHeight).coerceAtLeast(0) else 0
        val top = (area.top + area.height * y - chipHeight / 2f - panelOffset).roundToInt().coerceIn(area.top, maxTop)
        return left to top
    }

    companion object {
        fun fromCenter(cx: Float, cy: Float, area: ControlBounds, width: Int, chipHeight: Int): DockPosition =
            DockPosition(
                Native.dockAnchor(cx.toDouble(), area.left, area.width, width).toFloat(),
                Native.dockAnchor(cy.toDouble(), area.top, area.height, chipHeight).toFloat()
            )
    }
}

/** Pure inertial glide with soft edge rebound computed in Blood. */
internal class DockFling(
    cx: Float, cy: Float, vx: Float, vy: Float,
    private val minX: Float, private val maxX: Float,
    private val minY: Float, private val maxY: Float
) {
    private val state = doubleArrayOf(cx.toDouble(), cy.toDouble(), vx.toDouble(), vy.toDouble())
    val cx: Float get() = state[0].toFloat()
    val cy: Float get() = state[1].toFloat()
    val vx: Float get() = state[2].toFloat()
    val vy: Float get() = state[3].toFloat()

    fun step(dtSeconds: Float): Boolean =
        Native.dockFling(state, minX.toDouble(), maxX.toDouble(), minY.toDouble(), maxY.toDouble(), dtSeconds.toDouble())

    fun position(area: ControlBounds, width: Int, chipHeight: Int): DockPosition =
        DockPosition.fromCenter(cx, cy, area, width, chipHeight)
}
