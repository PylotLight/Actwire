package com.pylotlight.actwire

import android.os.Handler
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout

/** Display-only layout state. No command, recording or permission can originate
 * here. The complete transcript remains with the existing capture service. */
internal data class HudLayout(val width: Int, val phase: Int, val brief: String) {
    companion object { const val HEIGHT = 56 }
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
            brief.isNotBlank() -> 224
            phase == Native.IDLE -> 56
            phase == Native.LISTENING || phase == Native.PREVIEW -> 160
            else -> 184
        }
        return HudLayout(width, phase, brief)
    }
    fun expiry(now: Long) = (until - now).coerceAtLeast(0L)
    private fun summarize(s: String): String {
        // A bounded two-line tail, not the former full transcript panel.
        val text = s.trim().replace(Regex("\\s+"), " ")
        val count = text.codePointCount(0, text.length)
        val start = text.offsetByCodePoints(0, (count - 32).coerceAtLeast(0))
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
        chip.update(next.phase, level, next.brief)
        relayout()
    }
    fun relayout() {
        val c = root.context
        val available = (c.resources.displayMetrics.widthPixels - RubyUi.dp(c, 16)).coerceAtLeast(RubyUi.dp(c, 56))
        val chipWidth = minOf(RubyUi.dp(c, layout.width), available)
        val panelWidth = if (panel.visibility == View.VISIBLE) minOf(RubyUi.dp(c, 328), available) else 0
        val width = maxOf(chipWidth, panelWidth)
        val child = chip.layoutParams as? LinearLayout.LayoutParams ?: return
        if (child.width != chipWidth || child.height != RubyUi.dp(c, HudLayout.HEIGHT)) {
            child.width = chipWidth
            child.height = RubyUi.dp(c, HudLayout.HEIGHT)
            child.gravity = Gravity.END
            chip.layoutParams = child
        }
        val params = root.layoutParams as? WindowManager.LayoutParams ?: return
        if (root.isAttachedToWindow && params.width != width) {
            params.width = width
            try { windows.updateViewLayout(root, params) } catch (e: RuntimeException) { onWindowError(e) }
        }
    }
    fun dispose() { main.removeCallbacks(expire) }
}
