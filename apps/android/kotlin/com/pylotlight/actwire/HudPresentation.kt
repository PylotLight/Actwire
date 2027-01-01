package com.pylotlight.actwire

import android.animation.ValueAnimator
import android.os.Handler
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout

/** Display-only layout state. No command, recording or permission can originate
 * here. The complete transcript remains with the existing capture service. */
internal data class HudLayout(val width: Int, val phase: Int, val brief: String) {
    companion object {
        const val HEIGHT = 52
        const val IDLE_WIDTH = 52
        const val PANEL_WIDTH = 344
    }

    fun dockWidth(available: Int, hasPanel: Boolean): Int =
        minOf(available, if (hasPanel) PANEL_WIDTH else width)
}

internal class HudPresentation {
    companion object { const val BRIEF_MS = 3000L }
    private var latest = ""
    private var phase = Native.IDLE
    private var until = 0L
    fun update(phase: Int, transcript: String, now: Long): HudLayout {
        this.phase = phase
        val ephemeral = transcript in setOf("Working · pause", "Working done · wait for quiet", "Ready · speak now", "Speech busy · wait for quiet")
        val visible = if (phase != Native.LISTENING && ephemeral) "" else transcript
        if (visible != latest) {
            latest = visible
            until = if (visible.isBlank()) 0L else now + BRIEF_MS
        }
        return layout(now)
    }
    fun layout(now: Long): HudLayout {
        val brief = if (now < until) summarize(latest) else ""
        val width = when {
            brief.isNotBlank() -> 264
            phase == Native.IDLE -> HudLayout.IDLE_WIDTH
            phase == Native.LISTENING || phase == Native.PREVIEW -> 160
            else -> 184
        }
        return HudLayout(width, phase, brief)
    }
    fun expiry(now: Long) = (until - now).coerceAtLeast(0L)
    private fun summarize(s: String): String {
        // A single line below the status. Reserve room for wide glyphs.
        val text = when (s) {
            "Working done · wait for quiet" -> "Wait for quiet"
            "Speech busy · wait for quiet" -> "Wait for quiet"
            "Ready · speak now" -> "Speak now"
            else -> s
        }.trim().replace(Regex("\\s+"), " ")
        val count = text.codePointCount(0, text.length)
        val start = text.offsetByCodePoints(0, (count - 16).coerceAtLeast(0))
        return (if (start > 0) "…" else "") + text.substring(start)
    }
}

/** Owns overlay geometry only; the capture service keeps all action callbacks,
 * mic state, proposal lifetime and safety flags. */
internal class FloatingHudPresentation(
    private val root: LinearLayout, private val chip: StatusChip,
    private val panel: ProposalPanel, private val windows: WindowManager,
    private val main: Handler, private val onWindowError: (RuntimeException) -> Unit
) {
    private val model = HudPresentation()
    private val prefs = root.context.getSharedPreferences("ruby_dock", android.content.Context.MODE_PRIVATE)
    private var position = DockPosition(prefs.getFloat("x",.5f).coerceIn(0f,1f),prefs.getFloat("y",1f).coerceIn(0f,1f))
    private var fling: DockFling? = null
    private var lastFrameNanos = 0L
    private val choreographer = Choreographer.getInstance()
    private val flingFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val active = fling ?: return
            val dt = if (lastFrameNanos == 0L) 1f / 60f else (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
            lastFrameNanos = frameTimeNanos
            val area = safeArea()
            val moving = active.step(dt)
            position = active.position(area, chip.width.coerceAtLeast(1), chip.height.coerceAtLeast(1))
            moveWindow(area)
            if (moving && root.isAttachedToWindow) {
                choreographer.postFrameCallback(this)
            } else {
                fling = null
                lastFrameNanos = 0L
                persist()
            }
        }
    }
    private fun persist() { prefs.edit().putFloat("x",position.x).putFloat("y",position.y).apply() }
    fun stopMotion(save: Boolean = true) {
        if (fling != null) {
            choreographer.removeFrameCallback(flingFrame)
            fling = null
            lastFrameNanos = 0L
            if (save) persist()
        }
    }
    private val layoutListener = View.OnLayoutChangeListener { _,l,t,r,b,ol,ot,orr,ob ->
        if (r-l != orr-ol || b-t != ob-ot) relayout()
    }
    init { root.addOnLayoutChangeListener(layoutListener) }
    private var level = 0
    private var layout = model.layout(SystemClock.elapsedRealtime())
    private val expire = Runnable { applyLayout(model.layout(SystemClock.elapsedRealtime())) }
    fun update(phase: Int, value: Int, transcript: String) {
        level = value
        val now = SystemClock.elapsedRealtime()
        applyLayout(model.update(phase, transcript, now))
        main.removeCallbacks(expire)
        val remaining = model.expiry(now)
        if (remaining > 0) main.postDelayed(expire, remaining)
    }
    private fun applyLayout(next: HudLayout) {
        layout = next
        relayout()
    }
    fun drag(dx: Float, dy: Float, finished: Boolean) {
        stopMotion(save = false)
        val area = safeArea()
        position = position.drag(dx, dy, area, chip.width, chip.height)
        moveWindow(area)
        if (finished) persist()
    }
    fun launchFling(vx: Float, vy: Float) {
        stopMotion(save = false)
        if (!ValueAnimator.areAnimatorsEnabled() || !root.isAttachedToWindow) {
            persist()
            return
        }
        val area = safeArea()
        val w = chip.width.coerceAtLeast(1)
        val h = chip.height.coerceAtLeast(1)
        val rx = w / 2f
        val ry = h / 2f
        val minX = area.left + rx
        val maxX = (area.right - rx).coerceAtLeast(minX)
        val minY = area.top + ry
        val maxY = (area.bottom - ry).coerceAtLeast(minY)
        val (cx, cy) = position.centerIn(area, w, h)
        fling = DockFling(cx, cy, vx, vy, minX, maxX, minY, maxY)
        lastFrameNanos = 0L
        choreographer.postFrameCallback(flingFrame)
    }
    private fun moveWindow(area: ControlBounds) {
        val c = root.context
        val hasPanel = panel.visibility == View.VISIBLE
        val available = (area.width / c.resources.displayMetrics.density).toInt().coerceAtLeast(HudLayout.IDLE_WIDTH)
        val width = RubyUi.dp(c, layout.dockWidth(available, hasPanel)).coerceAtMost(area.width)
        val childHeight = chip.height.takeIf { it > 0 } ?: RubyUi.dp(c, if ((if (hasPanel) panel.hint else layout.brief).isBlank()) HudLayout.HEIGHT else 56)
        if (hasPanel) {
            if (position.y > .5f) { if (root.getChildAt(root.childCount-1) !== chip) root.bringChildToFront(chip) }
            else if (root.getChildAt(root.childCount-1) !== panel) root.bringChildToFront(panel)
            val panelParams = panel.layoutParams as LinearLayout.LayoutParams
            val gap = RubyUi.dp(c, 8)
            val topGap = if (position.y > .5f) 0 else gap
            if (panelParams.topMargin != topGap) {
                panelParams.topMargin = topGap
                panelParams.bottomMargin = gap - topGap
                panel.layoutParams = panelParams
            }
        }
        val params = root.layoutParams as? WindowManager.LayoutParams ?: return
        val edge = Gravity.TOP or Gravity.LEFT
        val rootHeight = if (hasPanel) root.height.coerceAtLeast(childHeight) else childHeight
        val (x, y) = position.placed(area, width, rootHeight, childHeight)
        if (root.isAttachedToWindow && (params.width != width || params.gravity != edge || params.y != y || params.x != x)) {
            params.width = width
            params.gravity = edge
            params.y = y
            params.x = x
            try { windows.updateViewLayout(root, params) } catch (e: RuntimeException) { onWindowError(e) }
        }
    }
    private fun safeArea(): ControlBounds {
        val margin = RubyUi.dp(root.context,8)
        val metrics = windows.currentWindowMetrics
        val b = metrics.bounds
        val i = metrics.windowInsets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or
            android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.systemGestures())
        return ControlBounds(i.left+margin,i.top+margin,b.width()-i.right-margin,b.height()-i.bottom-margin)
    }
    fun relayout() {
        val c = root.context
        val area = safeArea()
        val available = (area.width / c.resources.displayMetrics.density).toInt().coerceAtLeast(HudLayout.IDLE_WIDTH)
        val hasPanel = panel.visibility == View.VISIBLE
        val width = RubyUi.dp(c, layout.dockWidth(available, hasPanel)).coerceAtMost(area.width)
        // Keep the real chip near its anchor and put the options on the side
        // with room. Reordering uses bringChildToFront, not detach/reattach.
        if (position.y > .5f) { if (root.getChildAt(root.childCount-1) !== chip) root.bringChildToFront(chip) }
        else if (root.getChildAt(root.childCount-1) !== panel) root.bringChildToFront(panel)
        // A choice prompt takes the place of the echoed command.
        val panelParams = panel.layoutParams as LinearLayout.LayoutParams
        val gap = RubyUi.dp(c, 8)
        val topGap = if (position.y > .5f) 0 else gap
        if (panelParams.topMargin != topGap) {
            panelParams.topMargin = topGap
            panelParams.bottomMargin = gap - topGap
            panel.layoutParams = panelParams
        }
        val brief = if (hasPanel) panel.hint else layout.brief
        chip.update(layout.phase, level, brief)
        val child = chip.layoutParams as? LinearLayout.LayoutParams ?: return
        val height = RubyUi.dp(c, if (brief.isBlank()) HudLayout.HEIGHT else 56)
        if (child.height != height) {
            child.height = height
            chip.layoutParams = child
        }
        val params = root.layoutParams as? WindowManager.LayoutParams ?: return
        val edge = Gravity.TOP or Gravity.LEFT
        val rootHeight = if (hasPanel) root.height.coerceAtLeast(height) else height
        val (x,y) = position.placed(area,width,rootHeight,height)
        if (root.isAttachedToWindow && (params.width != width || params.gravity != edge || params.y != y || params.x != x)) {
            params.width = width
            params.gravity = edge
            params.y = y
            params.x = x
            try { windows.updateViewLayout(root, params) } catch (e: RuntimeException) { onWindowError(e) }
        }
    }
    fun dispose() { stopMotion(save = true); main.removeCallbacks(expire); root.removeOnLayoutChangeListener(layoutListener) }
}
