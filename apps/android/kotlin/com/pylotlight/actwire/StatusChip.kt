package com.pylotlight.actwire

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import org.bloodlang.ui.BloodView

/** Android wrapper for the Blood-drawn, Vulkan-rendered status chip. */
internal class StatusChip(
    context: Context, private val tap: () -> Unit, private val hold: (() -> Unit)? = null,
    private val previewOnly: Boolean = false
) : FrameLayout(context) {
    private val blood: BloodView
    private var phase = Native.IDLE
    private var level = 0
    private val gesture = RubyGesture()
    private var pointer = -1
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var velocity: VelocityTracker? = null
    private val config = ViewConfiguration.get(context)
    private val slop = config.scaledTouchSlop
    private val minFling = config.scaledMinimumFlingVelocity.toFloat()
    private val maxFling = config.scaledMaximumFlingVelocity.toFloat()
    var onDrag: ((Float, Float, Boolean) -> Unit)? = null
    var onGrab: (() -> Unit)? = null
    var onFling: ((Float, Float) -> Unit)? = null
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
        isClickable = true
        isFocusable = true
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
        val label = when (phase) {
            Native.PREVIEW -> "Ruby preview. Tap to end preview"
            Native.REQUESTING -> "Preparing local speech model; tap to cancel"
            Native.LISTENING -> "Listening; tap to stop"
            Native.PROCESSING -> "Finishing local transcription; microphone off"
            Native.FAILED -> "Local speech or microphone unavailable; tap to retry"
            else -> if (previewOnly) "Preview the floating ruby. Microphone off." else "Actwire idle. Tap to listen"
        }
        val description = buildString {
            append(label.trimEnd('.'))
            if (hold != null) append(". Hold to open Actwire settings")
            if (onDrag != null) append(". Drag to reposition")
            if (transcript.isNotBlank()) append(" $transcript")
        }
        if (contentDescription != description) contentDescription = description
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
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onGrab?.invoke()
                gesture.down()
                pointer = event.getPointerId(0)
                isPressed = true
                alpha = .8f
                downRawX = event.rawX; downRawY = event.rawY
                lastRawX = downRawX; lastRawY = downRawY
                dragging = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addRawMovement(event) }
                removeCallbacks(longPress)
                if (hold != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointer)
                if (index < 0) {
                    cancelGesture()
                } else {
                    velocity?.addRawMovement(event)
                    val movedX = kotlin.math.abs(event.rawX - downRawX)
                    val movedY = kotlin.math.abs(event.rawY - downRawY)
                    if (movedX > slop || movedY > slop || dragging) {
                        releasePress()
                        gesture.cancel()
                        if (onDrag != null) {
                            dragging = true
                            onDrag?.invoke(event.rawX-lastRawX,event.rawY-lastRawY,false)
                            lastRawX = event.rawX; lastRawY = event.rawY
                        }
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> cancelGesture()
            MotionEvent.ACTION_UP -> {
                releasePress()
                val valid = event.x >= 0 && event.y >= 0 && event.x < width && event.y < height
                val tracker = velocity
                velocity = null
                if (dragging) {
                    var vx = 0f
                    var vy = 0f
                    if (pointer != -1 && tracker != null && onFling != null) {
                        tracker.addRawMovement(event)
                        tracker.computeCurrentVelocity(1000, maxFling)
                        vx = tracker.getXVelocity(pointer)
                        vy = tracker.getYVelocity(pointer)
                    }
                    tracker?.recycle()
                    val speed = kotlin.math.hypot(vx, vy)
                    if (onFling != null && speed >= minFling) {
                        onFling?.invoke(vx, vy)
                    } else {
                        onDrag?.invoke(0f,0f,true)
                    }
                    dragging = false
                    gesture.cancel()
                } else {
                    tracker?.recycle()
                    if (gesture.up(valid)) performClick()
                }
                pointer = -1
            }
        }
        return true
    }
    private fun releasePress() {
        removeCallbacks(longPress)
        isPressed = false
        alpha = 1f
    }
    private fun VelocityTracker.addRawMovement(event: MotionEvent) {
        val shifted = MotionEvent.obtain(event)
        shifted.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        addMovement(shifted)
        shifted.recycle()
    }
    private fun cancelGesture() {
        releasePress()
        gesture.cancel()
        velocity?.recycle()
        velocity = null
        if (dragging) onDrag?.invoke(0f,0f,true)
        dragging = false; pointer = -1
    }
    override fun onDetachedFromWindow() { cancelGesture(); super.onDetachedFromWindow() }
    override fun performClick(): Boolean {
        cancelGesture()
        super.performClick()
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        tap()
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
        info.className = "android.widget.Button"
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
