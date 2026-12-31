package com.pylotlight.actwire

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import org.bloodlang.ui.BloodView

/** Android wrapper for the Blood-drawn, Vulkan-rendered status chip. */
internal class StatusChip(context: Context, private val tap: (() -> Unit)?, private val hold: (() -> Unit)? = null) : FrameLayout(context) {
    private val blood: BloodView
    private var phase = Native.IDLE
    private var level = 0
    private val gesture = RubyGesture()
    private var pointer = -1
    private var downX = 0f
    private var downY = 0f
    private var downRawY = 0f
    private var swiping = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    var onSwipe: ((Boolean) -> Unit)? = null
    private val longPress = Runnable {
        if (gesture.hold()) performLongClick()
    }
    private var transcript = ""

    init {
        Native.ensureLoaded()
        blood = BloodView(context, BloodView.Blending.SRGB, BloodView.SurfaceMode.TRANSLUCENT)
        blood.setBoostAnimations(false)
        blood.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(blood, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        isClickable = tap != null
        isFocusable = tap != null
        isLongClickable = hold != null
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        update(Native.IDLE, 0)
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { publish() }
    }
    fun update(phase: Int, level: Int, transcript: String = "") {
        this.phase = phase
        this.level = level.coerceIn(0, 100)
        this.transcript = transcript
        contentDescription = when (phase) {
            Native.PREVIEW -> "Listening preview; microphone off"
            Native.REQUESTING -> "Preparing local speech model; tap to cancel"
            Native.LISTENING -> "Listening; tap to stop"
            Native.PROCESSING -> "Finishing local transcription; microphone off"
            Native.FAILED -> "Local speech or microphone unavailable; tap to retry"
            else -> "Actwire idle; tap to listen"
        }
        if (hold != null) contentDescription = "$contentDescription. Hold to open Actwire settings."
        if (transcript.isNotBlank()) contentDescription = "$contentDescription. $transcript"
        publish()
    }
    private fun publish() {
        // Limit the visual preview to the latest 120 Unicode codepoints. Blood renders the text;
        // keep the whole transcript in memory only for this overlay session.
        val n = transcript.codePointCount(0, transcript.length)
        val start = transcript.offsetByCodePoints(0, (n - 120).coerceAtLeast(0))
        val display = (if (start > 0) "…" else "") + transcript.substring(start)
        blood.postEvent(Native.STATUS_EVENT, byteArrayOf(phase.toByte(), level.toByte()) + display.toByteArray(Charsets.UTF_8))
    }
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = tap != null
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (tap == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gesture.down()
                pointer = event.getPointerId(0)
                downX = event.x; downY = event.y; downRawY = event.rawY
                swiping = onSwipe != null
                removeCallbacks(longPress)
                if (hold != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointer)
                if (index < 0) {
                    cancelGesture()
                } else {
                    val movedX = kotlin.math.abs(event.getX(index) - downX)
                    val movedY = kotlin.math.abs(event.getY(index) - downY)
                    if (movedX > slop || movedY > slop) {
                        removeCallbacks(longPress)
                        gesture.cancel()
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> cancelGesture()
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val valid = event.x >= 0 && event.y >= 0 && event.x < width && event.y < height
                val distance = event.rawY - downRawY
                val threshold = maxOf(slop * 3, RubyUi.dp(context, 32))
                val wasSwiping = swiping
                swiping = false
                if (wasSwiping && onSwipe != null && kotlin.math.abs(distance) >= threshold) {
                    cancelGesture()
                    onSwipe?.invoke(distance < 0)
                } else if (gesture.up(valid)) {
                    performClick()
                }
                pointer = -1
            }
        }
        return true
    }
    private fun cancelGesture() { removeCallbacks(longPress); gesture.cancel(); swiping = false; pointer = -1 }
    override fun onDetachedFromWindow() { cancelGesture(); super.onDetachedFromWindow() }
    override fun performClick(): Boolean {
        if (tap == null) return false
        cancelGesture()
        super.performClick()
        tap.invoke()
        return true
    }
    override fun performLongClick(): Boolean {
        if (hold == null) return false
        // Also handles the native accessibility long-click action.
        cancelGesture()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)
        hold.invoke()
        return true
    }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (tap != null) info.className = "android.widget.Button"
    }
}

/** Pure touch transition model; a consumed hold can never also tap. */
internal class RubyGesture {
    private var tracking = false
    fun down() { tracking = true }
    fun hold(): Boolean = tracking.also { tracking = false }
    fun up(inside: Boolean): Boolean = (tracking && inside).also { tracking = false }
    fun cancel() { tracking = false }
}
