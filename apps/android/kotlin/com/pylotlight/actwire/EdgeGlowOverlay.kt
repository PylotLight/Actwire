package com.pylotlight.actwire

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Pure screen-space rectangle in pixels so display badges stay decoupled from
 * Android Rect and never alter Snapshot/Control equality checks. */
internal data class ControlBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isValid: Boolean get() = width >= 8 && height >= 8
}

/** Display-only numbered badge rendered on the non-touchable overlay. */
internal data class ControlBadge(val number: Int, val bounds: ControlBounds)

/** Pure math helpers for the subtle screen edge lighting and control badges. */
internal object EdgeGlowMath {
    fun targetAlpha(phase: Int): Float = when (phase) {
        Native.LISTENING -> 1.0f
        Native.PREVIEW -> 0.85f
        Native.REQUESTING, Native.PROCESSING -> 0.72f
        Native.FAILED -> 0.62f
        else -> 0.0f
    }

    /** Edge glow depth in dp scales gently with actual microphone level. */
    fun glowDepthDp(phase: Int, level: Int, breathe: Float): Float {
        val norm = level.coerceIn(0, 100) / 100f
        return when (phase) {
            Native.LISTENING -> 34f + norm * 22f + breathe * 6f
            Native.PREVIEW -> 34f + breathe * 12f
            Native.REQUESTING, Native.PROCESSING -> 28f + breathe * 8f
            Native.FAILED -> 24f
            else -> 0f
        }
    }

    /** Subtle rim opacity multiplier for the inner hairline border. */
    fun rimAlpha(phase: Int, level: Int, breathe: Float): Float {
        val norm = level.coerceIn(0, 100) / 100f
        return when (phase) {
            Native.LISTENING -> 0.55f + norm * 0.35f + breathe * 0.08f
            Native.PREVIEW -> 0.48f + breathe * 0.16f
            Native.REQUESTING, Native.PROCESSING -> 0.38f + breathe * 0.14f
            Native.FAILED -> 0.52f
            else -> 0f
        }.coerceIn(0f, 1f)
    }

    /** Clamps a badge pill center inside the viewport so top-edge buttons stay readable. */
    fun clampBadgeOrigin(
        rawX: Float, rawY: Float, badgeW: Float, badgeH: Float, viewW: Float, viewH: Float, margin: Float
    ): Pair<Float, Float> {
        val maxX = (viewW - badgeW - margin).coerceAtLeast(margin)
        val maxY = (viewH - badgeH - margin).coerceAtLeast(margin)
        return rawX.coerceIn(margin, maxX) to rawY.coerceIn(margin, maxY)
    }

    fun blend(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
        return Color.rgb(r, g, bl)
    }

    fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), Color.red(color), Color.green(color), Color.blue(color))
}

/**
 * Full-screen, non-touchable edge-lighting and numbered-badge overlay.
 *
 * Inspired by modern system voice indicators: soft diffused edge gradients fade
 * cleanly to transparent well before the screen center so underlying apps stay
 * bright, legible, and fully interactive. Stops animating immediately when idle
 * or when reduced motion is enabled.
 */
internal class EdgeGlowOverlay(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private fun dpF(value: Float): Float = value * density

    // Palette blends Actwire's ruby identity with cool indigo/cyan and warm amber accents.
    private val cIndigo = Color.rgb(92, 134, 255)
    private val cViolet = Color.rgb(154, 102, 255)
    private val cRuby = Color.rgb(255, 88, 145)
    private val cAmber = Color.rgb(255, 186, 92)
    private val cCyan = Color.rgb(92, 206, 255)
    private val cWarn = Color.rgb(255, 184, 96)

    private var phase = Native.IDLE
    private var level = 0
    private var currentAlpha = 0f
    private var targetAlpha = 0f
    private var lastFrameMs = 0L
    private var driftRad = 0f
    private var disposed = false
    private var badges: List<ControlBadge> = emptyList()
    private val screenOrigin = IntArray(2)

    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpF(2.0f)
    }
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val highlightFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val highlightStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpF(1.25f)
        color = Color.argb(148, 255, 142, 182)
    }
    private val badgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(226, 20, 17, 30)
    }
    private val badgeRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpF(1.0f)
        color = Color.argb(190, 255, 148, 186)
    }
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(250, 245, 252)
        textSize = 11f * context.resources.displayMetrics.scaledDensity
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val tmpRect = RectF()
    private var lastShaderW = 0
    private var lastShaderH = 0
    private var lastDepth = -1f
    private var lastDriftBucket = -1
    private var lastPhaseForShader = -1

    private var leftGrad: LinearGradient? = null
    private var rightGrad: LinearGradient? = null
    private var topGrad: LinearGradient? = null
    private var bottomGrad: LinearGradient? = null
    private var rimGrad: LinearGradient? = null
    private var vignetteTop: LinearGradient? = null
    private var vignetteBottom: LinearGradient? = null

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        visibility = GONE
    }

    private fun animationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return false
        return try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        } catch (_: RuntimeException) {
            true
        }
    }

    fun update(nextPhase: Int, nextLevel: Int) {
        if (disposed) return
        val changedPhase = phase != nextPhase
        phase = nextPhase
        level = nextLevel.coerceIn(0, 100)
        targetAlpha = EdgeGlowMath.targetAlpha(phase)
        val needVisible = targetAlpha > 0f || currentAlpha > 0.01f || badges.isNotEmpty()
        if (needVisible && visibility != VISIBLE) visibility = VISIBLE
        if (!animationsAllowed()) {
            currentAlpha = targetAlpha
            if (!needVisible) visibility = GONE
            invalidate()
            return
        }
        if (changedPhase || needVisible) {
            lastFrameMs = SystemClock.elapsedRealtime()
            postInvalidateOnAnimation()
        }
    }

    fun setBadges(next: List<ControlBadge>) {
        if (disposed) return
        badges = next
        if (badges.isNotEmpty() && visibility != VISIBLE) visibility = VISIBLE
        else if (badges.isEmpty() && targetAlpha == 0f && currentAlpha <= 0.01f) visibility = GONE
        invalidate()
    }

    fun clearBadges() {
        if (badges.isEmpty()) return
        badges = emptyList()
        if (targetAlpha == 0f && currentAlpha <= 0.01f) visibility = GONE
        invalidate()
    }

    fun refreshLayout() {
        lastShaderW = 0
        lastShaderH = 0
        invalidate()
    }

    fun dispose() {
        disposed = true
        badges = emptyList()
        visibility = GONE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lastShaderW = 0
        lastShaderH = 0
    }

    private fun ensureShaders(w: Float, h: Float, depthPx: Float, bucket: Int) {
        val rebuild = lastShaderW != w.toInt() || lastShaderH != h.toInt() ||
            kotlin.math.abs(lastDepth - depthPx) > 1.5f ||
            lastDriftBucket != bucket || lastPhaseForShader != phase
        if (!rebuild) return
        lastShaderW = w.toInt()
        lastShaderH = h.toInt()
        lastDepth = depthPx
        lastDriftBucket = bucket
        lastPhaseForShader = phase

        val wave = 0.5f + 0.5f * sin(driftRad)
        val wave2 = 0.5f + 0.5f * cos(driftRad * 0.85f)
        val (leftColor, topColor, rightColor, bottomColor) = if (phase == Native.FAILED) {
            listOf(
                EdgeGlowMath.blend(cWarn, cRuby, 0.25f),
                cWarn,
                EdgeGlowMath.blend(cWarn, cAmber, 0.4f),
                EdgeGlowMath.blend(cWarn, cRuby, 0.35f)
            )
        } else {
            listOf(
                EdgeGlowMath.blend(cIndigo, cCyan, wave * 0.55f),
                EdgeGlowMath.blend(cViolet, cRuby, wave2 * 0.7f),
                EdgeGlowMath.blend(cAmber, cRuby, wave * 0.65f),
                EdgeGlowMath.blend(cRuby, cIndigo, wave2 * 0.6f)
            )
        }

        // Each edge gradient fades from luminous color → soft tint → fully transparent.
        leftGrad = LinearGradient(
            0f, 0f, depthPx, 0f,
            intArrayOf(
                EdgeGlowMath.withAlpha(leftColor, 0.44f),
                EdgeGlowMath.withAlpha(leftColor, 0.16f),
                EdgeGlowMath.withAlpha(leftColor, 0f)
            ),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        rightGrad = LinearGradient(
            w, 0f, (w - depthPx).coerceAtLeast(0f), 0f,
            intArrayOf(
                EdgeGlowMath.withAlpha(rightColor, 0.42f),
                EdgeGlowMath.withAlpha(rightColor, 0.15f),
                EdgeGlowMath.withAlpha(rightColor, 0f)
            ),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        topGrad = LinearGradient(
            0f, 0f, 0f, depthPx * 1.05f,
            intArrayOf(
                EdgeGlowMath.withAlpha(topColor, 0.38f),
                EdgeGlowMath.withAlpha(topColor, 0.13f),
                EdgeGlowMath.withAlpha(topColor, 0f)
            ),
            floatArrayOf(0f, 0.4f, 1f),
            Shader.TileMode.CLAMP
        )
        bottomGrad = LinearGradient(
            0f, h, 0f, (h - depthPx * 1.15f).coerceAtLeast(0f),
            intArrayOf(
                EdgeGlowMath.withAlpha(bottomColor, 0.46f),
                EdgeGlowMath.withAlpha(bottomColor, 0.17f),
                EdgeGlowMath.withAlpha(bottomColor, 0f)
            ),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        rimGrad = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(leftColor, topColor, rightColor, bottomColor),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        // Very light top & bottom edge wash (like the Gemini reference) while leaving the middle crystal clear.
        val washH = (h * 0.14f).coerceAtLeast(dpF(72f))
        vignetteTop = LinearGradient(
            0f, 0f, 0f, washH,
            intArrayOf(Color.argb(46, 10, 10, 20), Color.argb(0, 10, 10, 20)),
            null, Shader.TileMode.CLAMP
        )
        vignetteBottom = LinearGradient(
            0f, h, 0f, h - washH,
            intArrayOf(Color.argb(64, 10, 10, 20), Color.argb(0, 10, 10, 20)),
            null, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (disposed || width <= 0 || height <= 0) return

        val now = SystemClock.elapsedRealtime()
        val animated = animationsAllowed()
        val dtSec = if (lastFrameMs == 0L) 0.016f else ((now - lastFrameMs).coerceIn(0L, 100L) / 1000f)
        lastFrameMs = now

        if (animated) {
            val speed = if (targetAlpha > currentAlpha) 7.5f else 5.0f
            currentAlpha += (targetAlpha - currentAlpha) * (dtSec * speed).coerceIn(0f, 1f)
            if (kotlin.math.abs(targetAlpha - currentAlpha) < 0.01f) currentAlpha = targetAlpha
            if (phase == Native.LISTENING || phase == Native.PREVIEW || phase == Native.REQUESTING || phase == Native.PROCESSING) {
                val rate = if (phase == Native.LISTENING) 1.35f else 0.9f
                driftRad = (driftRad + dtSec * rate) % (2.0 * PI).toFloat()
            }
        } else {
            currentAlpha = targetAlpha
        }

        val w = width.toFloat()
        val h = height.toFloat()
        val activeGlow = currentAlpha > 0.01f

        if (activeGlow) {
            val breathe = if (animated && phase != Native.FAILED) 0.5f + 0.5f * sin(driftRad * 1.4f) else 0f
            val depthPx = dpF(EdgeGlowMath.glowDepthDp(phase, level, breathe))
            val bucket = (driftRad * 10f).toInt()
            ensureShaders(w, h, depthPx, bucket)

            // Soft edge wash so bright apps still frame the glow gracefully without dimming center content.
            val washAlpha = (currentAlpha * 255f).toInt().coerceIn(0, 255)
            vignettePaint.alpha = washAlpha
            vignetteTop?.let {
                vignettePaint.shader = it
                canvas.drawRect(0f, 0f, w, (h * 0.14f).coerceAtLeast(dpF(72f)), vignettePaint)
            }
            vignetteBottom?.let {
                vignettePaint.shader = it
                val washH = (h * 0.14f).coerceAtLeast(dpF(72f))
                canvas.drawRect(0f, h - washH, w, h, vignettePaint)
            }

            // Four diffused edge glow gradients.
            edgePaint.alpha = (currentAlpha * 255f).toInt().coerceIn(0, 255)
            leftGrad?.let { edgePaint.shader = it; canvas.drawRect(0f, 0f, depthPx, h, edgePaint) }
            rightGrad?.let { edgePaint.shader = it; canvas.drawRect(w - depthPx, 0f, w, h, edgePaint) }
            topGrad?.let { edgePaint.shader = it; canvas.drawRect(0f, 0f, w, depthPx * 1.05f, edgePaint) }
            bottomGrad?.let { edgePaint.shader = it; canvas.drawRect(0f, h - depthPx * 1.15f, w, h, edgePaint) }

            // Crisp hairline luminous rim hugging rounded display corners.
            val inset = dpF(1.0f)
            val corner = dpF(34f)
            tmpRect.set(inset, inset, w - inset, h - inset)
            rimPaint.shader = rimGrad
            rimPaint.alpha = (EdgeGlowMath.rimAlpha(phase, level, breathe) * currentAlpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(tmpRect, corner, corner, rimPaint)
        }

        if (badges.isNotEmpty()) drawBadges(canvas, w, h)

        val keepAnimating = animated && (
            kotlin.math.abs(targetAlpha - currentAlpha) > 0.01f ||
                (targetAlpha > 0f && phase != Native.FAILED)
            )
        if (keepAnimating) postInvalidateOnAnimation()
        else if (!activeGlow && badges.isEmpty()) visibility = GONE
    }

    private fun drawBadges(canvas: Canvas, viewW: Float, viewH: Float) {
        getLocationOnScreen(screenOrigin)
        val ox = screenOrigin[0].toFloat()
        val oy = screenOrigin[1].toFloat()
        val highlightPad = dpF(2f)
        val highlightRadius = dpF(10f)
        val pillH = dpF(20f)
        val margin = dpF(4f)
        val fm = badgeText.fontMetrics
        val baselineOffset = -(fm.ascent + fm.descent) / 2f

        for (badge in badges) {
            val b = badge.bounds
            if (!b.isValid) continue
            val l = (b.left - ox).coerceIn(0f, viewW)
            val t = (b.top - oy).coerceIn(0f, viewH)
            val r = (b.right - ox).coerceIn(0f, viewW)
            val bt = (b.bottom - oy).coerceIn(0f, viewH)
            if (r - l < dpF(8f) || bt - t < dpF(8f)) continue

            // Subtle frosted highlight outline around the target control.
            tmpRect.set(
                (l - highlightPad).coerceAtLeast(1f),
                (t - highlightPad).coerceAtLeast(1f),
                (r + highlightPad).coerceAtMost(viewW - 1f),
                (bt + highlightPad).coerceAtMost(viewH - 1f)
            )
            highlightFill.color = Color.argb(26, 255, 132, 178)
            canvas.drawRoundRect(tmpRect, highlightRadius, highlightRadius, highlightFill)
            canvas.drawRoundRect(tmpRect, highlightRadius, highlightRadius, highlightStroke)

            // Discreet numbered dark-glass pill at the control's top-start corner.
            val label = badge.number.toString()
            val textW = badgeText.measureText(label)
            val pillW = maxOf(pillH, textW + dpF(10f))
            val (px, py) = EdgeGlowMath.clampBadgeOrigin(
                l - dpF(6f), t - dpF(6f), pillW, pillH, viewW, viewH, margin
            )
            tmpRect.set(px, py, px + pillW, py + pillH)
            val radius = pillH / 2f
            canvas.drawRoundRect(tmpRect, radius, radius, badgeFill)
            canvas.drawRoundRect(tmpRect, radius, radius, badgeRim)
            canvas.drawText(label, px + pillW / 2f, py + pillH / 2f + baselineOffset, badgeText)
        }
    }
}
