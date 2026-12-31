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
    private var transcript = ""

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
