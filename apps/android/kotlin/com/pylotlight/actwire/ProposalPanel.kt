package com.pylotlight.actwire

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Native buttons are a narrow platform adapter; all decisions come from Blood. */
internal class ProposalPanel(context: Context, confirm: () -> Unit, cancel: () -> Unit) : LinearLayout(context) {
    private val message = TextView(context)
    private val actions = LinearLayout(context)
    private val confirmButton = Button(context)
    private val cancelButton = Button(context)

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply {
            setColor(Color.rgb(26, 21, 30)); cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.rgb(170, 82, 96))
        }
        message.setTextColor(Color.rgb(247, 241, 247))
        message.textSize = 14f
        addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        actions.orientation = HORIZONTAL
        confirmButton.text = "Confirm click"
        cancelButton.text = "Cancel"
        confirmButton.isAllCaps = false
        cancelButton.isAllCaps = false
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
        actions.addView(cancelButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(actions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        visibility = View.GONE
    }

    fun proposal(p: ClickProposal) {
        message.text = "Click “${p.control.label}” in ${p.snapshot.appLabel}\n${p.snapshot.packageName}\nConfirm within 15 seconds."
        actions.visibility = View.VISIBLE
        visibility = View.VISIBLE
    }
    fun result(text: String) {
        message.text = text
        actions.visibility = View.GONE
        visibility = View.VISIBLE
    }
    fun clear() {
        message.text = ""
        actions.visibility = View.GONE
        visibility = View.GONE
    }
    private fun dp(value: Int) = Math.round(context.resources.displayMetrics.density * value)
}
