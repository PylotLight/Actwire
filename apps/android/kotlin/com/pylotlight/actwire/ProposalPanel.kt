package com.pylotlight.actwire

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Native buttons are a narrow platform adapter; all decisions come from Blood. */
internal class ProposalPanel(
    context: Context,
    confirm: () -> Unit,
    cancel: () -> Unit,
    setup: () -> Unit,
    private val onPresentationChanged: () -> Unit = {}
) : LinearLayout(context) {
    /** Concise prompt displayed in the aligned dock pill while this panel is open. */
    var hint: String = ""
        private set

    private val headerRow = LinearLayout(context)
    private val headerTitle = TextView(context)
    private val headerPage = TextView(context)
    private val message = TextView(context)
    private val choicesList = LinearLayout(context)
    private val footerHint = TextView(context)
    private val actions = LinearLayout(context)
    private val confirmButton = Button(context)
    private val cancelButton = Button(context)
    private val setupActions = LinearLayout(context)
    private val setupButton = Button(context)

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = RubyUi.glassPanel(context, 20)

        headerRow.orientation = HORIZONTAL
        headerRow.gravity = Gravity.CENTER_VERTICAL
        headerTitle.setTextColor(RubyUi.ink)
        headerTitle.textSize = 13f
        headerTitle.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        headerTitle.maxLines = 1
        headerTitle.ellipsize = TextUtils.TruncateAt.END
        headerPage.setTextColor(RubyUi.secondary)
        headerPage.textSize = 11f
        headerPage.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        headerPage.background = RubyUi.shape(context, Color.argb(120, 42, 34, 58), 999, Color.argb(68, 224, 212, 255))
        headerPage.setPadding(dp(8), dp(2), dp(8), dp(2))
        headerRow.addView(headerTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(headerPage, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        headerRow.visibility = View.GONE
        addView(headerRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

        message.setTextColor(RubyUi.ink)
        message.textSize = 13.5f
        message.setLineSpacing(dp(2).toFloat(), 1f)

        choicesList.orientation = VERTICAL
        choicesList.visibility = View.GONE

        val content = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(choicesList, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        // Keep long numbered discovery/results scrollable, never a full-screen
        // sheet. The actual confirmation controls remain outside this scroll.
        val messageScroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val cap = minOf(dp(228), (context.resources.displayMetrics.heightPixels - dp(196)).coerceAtLeast(dp(64)))
                val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) cap
                    else minOf(cap, MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
            }
        }.apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        addView(messageScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        footerHint.setTextColor(RubyUi.muted)
        footerHint.textSize = 11.5f
        footerHint.gravity = Gravity.CENTER_HORIZONTAL
        footerHint.visibility = View.GONE
        addView(footerHint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })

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
                    if (valid) { v.performClick(); CueAudio.play(context, CueEvent.UI_TAP); confirm() }
                }
            }
            true
        }
        cancelButton.setOnClickListener { CueAudio.play(context, CueEvent.CANCEL); cancel() }
        actions.addView(confirmButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(cancelButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        addView(actions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        setupActions.orientation = HORIZONTAL
        setupButton.text = "Set up voice clicks"
        RubyUi.styleButton(setupButton, true)
        setupButton.setOnClickListener { CueAudio.play(context, CueEvent.MENU_OPEN); setup() }
        val dismiss = RubyUi.button(context, "Dismiss").apply { setOnClickListener { cancel() } }
        setupActions.addView(setupButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        setupActions.addView(dismiss, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        addView(setupActions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        setupActions.visibility = View.GONE
        visibility = View.GONE
    }

    fun choices(title: String, items: List<String>, page: Int, pages: Int, onPick: ((Int) -> Unit)? = null) {
        headerTitle.text = title
        headerPage.text = "${page + 1}/$pages"
        headerRow.visibility = View.VISIBLE
        message.visibility = View.GONE
        choicesList.removeAllViews()
        items.forEachIndexed { index, label ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(4), dp(6), dp(4))
                background = RubyUi.shape(context, Color.argb(82, 34, 29, 48), 10, Color.argb(36, 224, 212, 255))
                if (onPick != null) {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        CueAudio.play(context, CueEvent.UI_TAP)
                        onPick(index)
                    }
                }
            }
            val badge = TextView(context).apply {
                text = (index + 1).toString()
                textSize = 11.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(RubyUi.ink)
                gravity = Gravity.CENTER
                minWidth = dp(22)
                height = dp(22)
                background = RubyUi.glassBadge(context)
                setPadding(dp(6), 0, dp(6), 0)
            }
            val copy = TextView(context).apply {
                text = label
                textSize = 13.5f
                setTextColor(RubyUi.ink)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, dp(22)))
            row.addView(copy, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
            choicesList.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(4)
            })
        }
        choicesList.visibility = View.VISIBLE
        if (pages > 1) {
            footerHint.text = "Say a number, a name, “next page” or “previous page”"
            footerHint.visibility = View.VISIBLE
            hint = "Say a number or name · page ${page + 1}/$pages"
        } else {
            footerHint.visibility = View.GONE
            hint = "Say “two” or a name"
        }
        actions.visibility = View.GONE
        setupActions.visibility = View.GONE
        visibility = View.VISIBLE
        onPresentationChanged()
    }

    fun proposal(p: ClickProposal) {
        headerRow.visibility = View.GONE
        choicesList.visibility = View.GONE
        footerHint.visibility = View.GONE
        message.visibility = View.VISIBLE
        confirmButton.text = "Confirm click"
        val prefix = if (p.choice.isSuggestion) "Suggested (score ${p.choice.score}/100; not probability) " else ""
        message.text = "${prefix}Click “${p.control.label}” in ${p.snapshot.appLabel}\n${p.snapshot.packageName}\nReview the app and action; confirm within 15 seconds."
        hint = "Review and confirm"
        setupActions.visibility = View.GONE
        actions.visibility = View.VISIBLE
        visibility = View.VISIBLE
        onPresentationChanged()
    }

    fun visualProposal(text: String) {
        headerRow.visibility = View.GONE
        choicesList.visibility = View.GONE
        footerHint.visibility = View.GONE
        message.visibility = View.VISIBLE
        message.text = "Visual target · OCR\n“$text”\nReview the highlighted text. The active window and label will be checked again."
        confirmButton.text = "Confirm visual tap"
        hint = "Review visual target"
        setupActions.visibility = View.GONE
        actions.visibility = View.VISIBLE
        visibility = View.VISIBLE
        onPresentationChanged()
    }

    fun workflowProposal(plan: WorkflowPlan) {
        headerRow.visibility = View.VISIBLE
        headerTitle.text = "Review plan"
        headerPage.text = if (plan.steps.size == 1) "1 step" else "${plan.steps.size} steps"
        choicesList.removeAllViews()
        plan.steps.forEachIndexed { index, step ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(4), dp(6), dp(4))
                background = RubyUi.shape(context, Color.argb(82, 34, 29, 48), 10, Color.argb(36, 224, 212, 255))
            }
            val badge = TextView(context).apply {
                text = (index + 1).toString()
                textSize = 11.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(RubyUi.ink)
                gravity = Gravity.CENTER
                minWidth = dp(22)
                height = dp(22)
                background = RubyUi.glassBadge(context)
                setPadding(dp(6), 0, dp(6), 0)
            }
            val copy = TextView(context).apply {
                text = step.label()
                textSize = 13.5f
                setTextColor(RubyUi.ink)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, dp(22)))
            row.addView(copy, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
            choicesList.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(4)
            })
        }
        choicesList.visibility = View.VISIBLE
        message.visibility = View.VISIBLE
        message.text = "Route choices and navigation start remain up to you. Confirm within 15 seconds."
        footerHint.visibility = View.GONE
        confirmButton.text = "Run plan"
        hint = "Review and confirm"
        setupActions.visibility = View.GONE
        actions.visibility = View.VISIBLE
        visibility = View.VISIBLE
        onPresentationChanged()
    }

    fun setupRequired(state: AccessibilitySetup.State) {
        headerRow.visibility = View.GONE
        choicesList.visibility = View.GONE
        footerHint.visibility = View.GONE
        message.visibility = View.VISIBLE
        val messageText = when (state) {
            AccessibilitySetup.State.OFF -> "Voice clicks are off. Enable “${AccessibilitySetup.SERVICE_NAME}” in Android Accessibility."
            AccessibilitySetup.State.PENDING -> "Voice clicks are enabled, but Android has not connected the service yet."
            AccessibilitySetup.State.UNKNOWN -> "Voice clicks are unavailable. Check Android Accessibility settings."
            AccessibilitySetup.State.CONNECTED -> "Voice clicks are not available for this command. Review Android Accessibility."
        }
        message.text = "$messageText\nNothing clicked. Say the command again after setup."
        setupButton.text = if (state == AccessibilitySetup.State.OFF) "Set up voice clicks" else "Accessibility settings"
        hint = "Accessibility needed"
        actions.visibility = View.GONE
        setupActions.visibility = View.VISIBLE
        visibility = View.VISIBLE
        onPresentationChanged()
    }

    fun result(text: String) {
        headerRow.visibility = View.GONE
        choicesList.visibility = View.GONE
        footerHint.visibility = View.GONE
        message.visibility = View.VISIBLE
        message.text = text
        hint = ""
        actions.visibility = View.GONE
        setupActions.visibility = View.GONE
        visibility = View.VISIBLE
        onPresentationChanged()
    }

    fun clear() {
        headerRow.visibility = View.GONE
        choicesList.removeAllViews()
        choicesList.visibility = View.GONE
        footerHint.visibility = View.GONE
        message.visibility = View.VISIBLE
        message.text = ""
        hint = ""
        actions.visibility = View.GONE
        setupActions.visibility = View.GONE
        visibility = View.GONE
        onPresentationChanged()
    }

    private fun dp(value: Int) = Math.round(context.resources.displayMetrics.density * value)
}
