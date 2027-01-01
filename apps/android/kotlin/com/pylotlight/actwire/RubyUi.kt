package com.pylotlight.actwire

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Shared semantic Android host tokens. Distances use the 4/8 dp grid;
 * border strokes, native insets and measured font metrics are exceptions. */
internal object RubyUi {
    val bg = Color.rgb(14, 13, 19)
    val surface = Color.rgb(30, 24, 34)
    val border = Color.rgb(63, 52, 68)
    val ink = Color.rgb(249, 242, 248)
    val secondary = Color.rgb(199, 183, 202)
    val muted = Color.rgb(184, 168, 188)
    val ruby = Color.rgb(255, 128, 157)
    val positive = Color.rgb(155, 232, 193)
    val warning = Color.rgb(255, 203, 130)
    val primary = ruby

    fun dp(c: Context, n: Int) = Math.round(c.resources.displayMetrics.density * n)
    fun shape(c: Context, color: Int, radius: Int = 12, stroke: Int = border): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radius).toFloat()
            setStroke(dp(c, 1).coerceAtLeast(1), stroke)
        }
    fun glassPanel(c: Context, radius: Int = 20): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(214, 24, 21, 38), Color.argb(228, 13, 12, 22))
        ).apply {
            cornerRadius = dp(c, radius).toFloat()
            setStroke(dp(c, 1).coerceAtLeast(1), Color.argb(74, 232, 222, 255))
        }
    fun glassBadge(c: Context): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.argb(148, 72, 34, 62))
            cornerRadius = dp(c, 999).toFloat()
            setStroke(dp(c, 1).coerceAtLeast(1), Color.argb(110, 255, 148, 188))
        }
    fun card(c: Context, accent: Boolean = false): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            if (accent) intArrayOf(Color.rgb(66, 28, 50), surface) else intArrayOf(surface, Color.rgb(24, 21, 30))).apply {
            cornerRadius = dp(c, 20).toFloat()
            setStroke(dp(c, 1), if (accent) Color.rgb(112, 56, 84) else border)
        }
    }
    fun text(c: Context, value: String, size: Int = 14, color: Int = ink, bold: Boolean = false): TextView =
        TextView(c).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
            includeFontPadding = true
            setLineSpacing(dp(c, 2).toFloat(), 1f)
        }
    fun styleButton(button: Button, prominent: Boolean = false) {
        val c = button.context
        val base = if (prominent) primary else Color.rgb(42, 33, 47)
        val states = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), shape(c, Color.rgb(34, 29, 39), 12, Color.rgb(49, 42, 53)))
            addState(intArrayOf(android.R.attr.state_focused), shape(c, base, 12, ink))
            addState(intArrayOf(android.R.attr.state_pressed), shape(c, if (prominent) Color.rgb(235, 109, 144) else Color.rgb(60, 45, 62), 12))
            addState(intArrayOf(), shape(c, base, 12, if (prominent) ruby else border))
        }
        button.backgroundTintList = null
        button.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), states, null)
        button.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(muted, if (prominent) bg else ink)))
        button.textSize = 15f
        button.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        button.isAllCaps = false
        button.minHeight = dp(c, 48)
        button.minimumHeight = dp(c, 48)
        button.isSoundEffectsEnabled = false
        button.minWidth = 0
        button.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8))
        button.gravity = Gravity.CENTER
        button.stateListAnimator = null
    }
    fun button(c: Context, title: String, prominent: Boolean = false): Button = object : Button(c) {
        override fun performClick(): Boolean {
            if(isEnabled && hasOnClickListeners()) CueAudio.play(context,CueEvent.UI_TAP)
            return super.performClick()
        }
    }.apply {
        text = title
        styleButton(this, prominent)
    }
    fun add(parent: LinearLayout, child: View, gap: Int = 0) {
        parent.addView(child, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(parent.context, gap)
        })
    }
    fun heading(c: Context, value: String, size: Int = 28) =
        text(c, value, size, ink, true).apply { isAccessibilityHeading = true }

    fun row(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun weighted() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

    fun quiet(c: Context, value: String) = button(c, value).apply {
        background = RippleDrawable(ColorStateList.valueOf(0x24FFFFFF), null, shape(c, Color.WHITE))
        setTextColor(ruby)
    }

    fun section(parent: LinearLayout, label: String, gap: Int = 24) {
        add(parent, heading(parent.context, label, 18), gap)
    }
    fun page(activity: Activity): Pair<ScrollView, LinearLayout> {
        val window = activity.window
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        else window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        val scroll = ScrollView(activity).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            clipToPadding = true
            isVerticalScrollBarEnabled = false
        }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val area = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(area.left, area.top, area.right, area.bottom)
            } else view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        val body = object : LinearLayout(activity) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                val width = MeasureSpec.getSize(widthSpec).coerceAtMost(dp(activity, 600))
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 24))
        }
        scroll.addView(body, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        return scroll to body
    }
}
