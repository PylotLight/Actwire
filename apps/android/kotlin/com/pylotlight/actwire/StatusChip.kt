package com.pylotlight.actwire

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.bloodlang.ui.BloodView

/** Android wrapper for the Blood-drawn, Vulkan-rendered status chip. */
internal class StatusChip(context: Context, private val tap: (() -> Unit)?) : FrameLayout(context) {
    private val blood: BloodView
    private var phase = Native.IDLE
    private var level = 0
    private var tracking = false

    init {
        Native.ensureLoaded()
        blood = BloodView(context, BloodView.Blending.SRGB, BloodView.SurfaceMode.TRANSLUCENT)
        blood.setBoostAnimations(false)
        blood.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(blood, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        isClickable = tap != null
        isFocusable = tap != null
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        update(Native.IDLE, 0)
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { publish() }
    }
    fun update(phase: Int, level: Int) {
        this.phase = phase
        this.level = level.coerceIn(0, 100)
        contentDescription = when (phase) {
            Native.PREVIEW -> "Listening preview; microphone off"
            Native.REQUESTING -> "Starting microphone; tap to cancel"
            Native.LISTENING -> "Listening; tap to stop"
            Native.PROCESSING -> "Finishing capture"
            Native.FAILED -> "Microphone unavailable; tap to retry"
            else -> "Actwire idle; tap to listen"
        }
        publish()
    }
    private fun publish() { blood.postEvent(Native.STATUS_EVENT, byteArrayOf(phase.toByte(), level.toByte())) }
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = tap != null
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (tap == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> tracking = true
            MotionEvent.ACTION_CANCEL -> tracking = false
            MotionEvent.ACTION_UP -> {
                val valid = tracking && event.x >= 0 && event.y >= 0 && event.x < width && event.y < height
                tracking = false
                if (valid) performClick()
            }
        }
        return true
    }
    override fun performClick(): Boolean {
        super.performClick()
        tap?.invoke()
        return true
    }
}
