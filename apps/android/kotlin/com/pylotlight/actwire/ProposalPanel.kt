package com.pylotlight.actwire

import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView

/** Native buttons are a narrow platform adapter; all decisions come from Blood. */
internal class ProposalPanel(context: Context, confirm: () -> Unit, cancel: () -> Unit, setup: () -> Unit, private val onPresentationChanged: () -> Unit = {}) : LinearLayout(context) {
    private val message = TextView(context)
    private val actions = LinearLayout(context)
    private val confirmButton = Button(context)
    private val cancelButton = Button(context)
    private val setupActions = LinearLayout(context)
    private val setupButton = Button(context)

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = RubyUi.shape(context, RubyUi.surface, 16, RubyUi.border)
        message.setTextColor(RubyUi.ink)
        message.textSize = 14f
        // Keep long numbered discovery/results scrollable, never a full-screen
        // sheet. The actual confirmation controls remain outside this scroll.
        val messageScroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val cap = minOf(dp(248), (context.resources.displayMetrics.heightPixels - dp(176)).coerceAtLeast(dp(64)))
                val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) cap
                    else minOf(cap, MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
            }
        }.apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            addView(message, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        addView(messageScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        actions.orientation = HORIZONTAL
        confirmButton.text = "Confirm click"
        cancelButton.text = "Cancel"
        RubyUi.styleButton(confirmButton, true)
        RubyUi.styleButton(cancelButton)
        // A direct touchscreen gesture is required; programmatic performClick() does not execute.
        // No other service/node action, voice partial, or keyboard event confirms a click.
        confirmButton.filterTouchesWhenObscured = true
        var down = false
        confirmButton.setOnTouchListener { v, event ->
            val direct = event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
                event.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) == 0
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { down = direct; v.isPressed = down }
                MotionEvent.ACTION_CANCEL -> { down = false; v.isPressed = false }
                MotionEvent.ACTION_UP -> {
                    val valid = down && direct && event.x >= 0 && event.y >= 0 && event.x < v.width && event.y < v.height
                    down = false
                    v.isPressed = false
                    if (valid) { v.performClick(); confirm() }
                }
            }
            true
        }
        cancelButton.setOnClickListener { cancel() }
        actions.addView(confirmButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(cancelButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        addView(actions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        setupActions.orientation = HORIZONTAL
        setupButton.text = "Set up voice clicks"
        RubyUi.styleButton(setupButton, true)
        setupButton.setOnClickListener { setup() }
        val dismiss = RubyUi.button(context, "Dismiss").apply { setOnClickListener { cancel() } }
        setupActions.addView(setupButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        setupActions.addView(dismiss, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        addView(setupActions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        setupActions.visibility = View.GONE
        visibility = View.GONE
    }

    fun proposal(p: ClickProposal) {
        confirmButton.text = "Confirm click"
        val prefix = if (p.choice.isSuggestion) "Suggested (score ${p.choice.score}/100; not probability) " else ""
        message.text = "${prefix}Click “${p.control.label}” in ${p.snapshot.appLabel}\n${p.snapshot.packageName}\nReview the app and action; confirm within 15 seconds."
        setupActions.visibility = View.GONE
        actions.visibility = View.VISIBLE
        visibility = View.VISIBLE
        onPresentationChanged()
    }
    fun visualProposal(text: String) {
        message.text = "Visual target · OCR\n“$text”\nReview the highlighted text. The active window and label will be checked again."
        confirmButton.text = "Confirm visual tap"
        setupActions.visibility = View.GONE
        actions.visibility = View.VISIBLE
        visibility = View.VISIBLE
        onPresentationChanged()
    }
    fun setupRequired(state: AccessibilitySetup.State) {
        val messageText = when (state) {
            AccessibilitySetup.State.OFF -> "Voice clicks are off. Enable “${AccessibilitySetup.SERVICE_NAME}” in Android Accessibility."
            AccessibilitySetup.State.PENDING -> "Voice clicks are enabled, but Android has not connected the service yet."
            AccessibilitySetup.State.UNKNOWN -> "Voice clicks are unavailable. Check Android Accessibility settings."
            AccessibilitySetup.State.CONNECTED -> "Voice clicks are not available for this command. Review Android Accessibility."
        }
        message.text = "$messageText\nNothing clicked. Say the command again after setup."
        setupButton.text = if (state == AccessibilitySetup.State.OFF) "Set up voice clicks" else "Accessibility settings"
        actions.visibility = View.GONE
        setupActions.visibility = View.VISIBLE
        visibility = View.VISIBLE
        onPresentationChanged()
    }
    fun result(text: String) {
        message.text = text
        actions.visibility = View.GONE
        setupActions.visibility = View.GONE
        visibility = View.VISIBLE
        onPresentationChanged()
    }
    fun clear() {
        message.text = ""
        actions.visibility = View.GONE
        setupActions.visibility = View.GONE
        visibility = View.GONE
        onPresentationChanged()
    }
    private fun dp(value: Int) = Math.round(context.resources.displayMetrics.density * value)
}
