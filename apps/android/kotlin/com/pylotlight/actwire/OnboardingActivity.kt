package com.pylotlight.actwire

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal enum class WalkthroughState { NEW, OPENED, SKIPPED, COMPLETE }
internal object WalkthroughGate {
    fun shouldAutoShow(freshInstall: Boolean, state: WalkthroughState) = freshInstall && state == WalkthroughState.NEW
    fun skip(state: WalkthroughState) = if (state == WalkthroughState.COMPLETE) state else WalkthroughState.SKIPPED
}
internal object WalkthroughPreferences {
    private fun store(c: Context) = c.getSharedPreferences("setup_walkthrough", Context.MODE_PRIVATE)
    fun state(c: Context): WalkthroughState = runCatching {
        WalkthroughState.valueOf(store(c).getString("state", WalkthroughState.NEW.name)!!)
    }.getOrDefault(WalkthroughState.NEW)
    fun mark(c: Context, value: WalkthroughState) { store(c).edit().putString("state", value.name).apply() }
    @Suppress("DEPRECATION")
    fun maybeOpen(activity: Activity, restored: Boolean) {
        if (restored) return
        val fresh = try {
            val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
            info.firstInstallTime > 0 && info.firstInstallTime == info.lastUpdateTime
        } catch (_: Exception) { false }
        if (WalkthroughGate.shouldAutoShow(fresh, state(activity))) {
            // Mark before launching, so Back/process recreation never creates
            // a permission loop. The walkthrough remains explicitly reachable.
            mark(activity, WalkthroughState.OPENED)
            activity.startActivity(Intent(activity, OnboardingActivity::class.java))
        }
    }
}
internal object PracticeReceipt {
    const val FROM_SETUP = "actwire.practice.setup"
    const val COUNT = "actwire.practice.count"
    const val TEXT = "actwire.practice.receipt"
    fun verifiedLabel(count: Int, text: String): String =
        if (count > 0 && text.isNotBlank()) "Practice receipt · $text"
        else "No completed test action yet"
}

/** Three concise, actual first-run steps. Only the existing Android permission
 * screen and native command fixture can grant access or produce a receipt. */
class OnboardingActivity : Activity() {
    private var step = 0
    private var practiceCount = 0
    private var practiceReceipt = ""
    private var observer: AccessibilitySetup.Observer? = null
    private var checklist: PermissionChecklist? = null
    private lateinit var next: Button
    private lateinit var practiceButton: Button
    private lateinit var practiceDetail: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CueAudio.prepare(this)
        step = savedInstanceState?.getInt("step")?.coerceIn(0, 2) ?: 0
        practiceCount = savedInstanceState?.getInt("practiceCount", 0) ?: 0
        practiceReceipt = savedInstanceState?.getString("practiceReceipt").orEmpty()
        if (WalkthroughPreferences.state(this) == WalkthroughState.NEW)
            WalkthroughPreferences.mark(this, WalkthroughState.OPENED)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::previous
        )
        render()
    }
    override fun onStart() {
        super.onStart()
        observer = AccessibilitySetup.Observer(this) { refresh() }.also { it.start() }
    }
    override fun onResume() { super.onResume(); refresh() }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grants)
        refresh()
    }
    override fun onStop() { observer?.stop(); observer = null; super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("step", step)
        outState.putInt("practiceCount", practiceCount)
        outState.putString("practiceReceipt", practiceReceipt)
        super.onSaveInstanceState(outState)
    }
    private fun skip() {
        WalkthroughPreferences.mark(this, WalkthroughGate.skip(WalkthroughPreferences.state(this)))
        finish()
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() = previous()
    private fun previous() {
        if (step > 0) { step--; render() } else skip()
    }
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == RESULT_OK && data != null) {
            practiceCount = data.getIntExtra(PracticeReceipt.COUNT, 0).coerceAtLeast(0)
            practiceReceipt = data.getStringExtra(PracticeReceipt.TEXT).orEmpty().take(120)
            render()
        }
    }
    private fun render() {
        checklist = null
        val (scroll, body) = RubyUi.page(this)
        val header = RubyUi.row(this)
        header.addView(RubyUi.text(this, "Step ${step + 1} of 3", 14, RubyUi.secondary, true), RubyUi.weighted())
        header.minimumHeight = RubyUi.dp(this, 48)
        if (step < 2) header.addView(RubyUi.quiet(this, "Skip for now", cue = CueEvent.CANCEL).apply { setOnClickListener { skip() } })
        RubyUi.add(body, header)
        val progress = RubyUi.row(this)
        repeat(3) { index ->
            val color = if (index <= step) RubyUi.ruby else RubyUi.border
            val line = View(this).apply { background = RubyUi.shape(context, color, 4, color) }
            progress.addView(line, RubyUi.weighted().apply {
                height = RubyUi.dp(this@OnboardingActivity, 4)
                if (index > 0) marginStart = RubyUi.dp(this@OnboardingActivity, 6)
            })
        }
        RubyUi.add(body, progress, 8)
        val heading = when (step) {
            0 -> "Meet the floating ruby"
            1 -> "Choose your access"
            else -> "Try a command"
        }
        scroll.accessibilityPaneTitle = heading
        RubyUi.add(body, RubyUi.heading(this, heading), 24)
        when (step) {
            0 -> welcome(body)
            1 -> checklist = PermissionChecklist(this, body)
            else -> practice(body)
        }

        next = RubyUi.button(this, when (step) {
            0 -> "Set up Actwire"
            1 -> "Continue"
            else -> "Finish setup"
        }, true)
        RubyUi.add(body, next, 24)
        next.setOnClickListener {
            if (step == 1 && !RequiredPermissions.ready(this)) { refresh(); return@setOnClickListener }
            if (step < 2) { step++; render() } else {
                WalkthroughPreferences.mark(this, WalkthroughState.COMPLETE)
                finish()
            }
        }
        if (step > 0) {
            val back = RubyUi.quiet(this, "Back", cue = CueEvent.CANCEL)
            RubyUi.add(body, back, 4)
            back.setOnClickListener { previous() }
        }
        refresh()
        setContentView(scroll)
    }

    private fun welcome(body: LinearLayout) {
        RubyUi.add(body, RubyUi.text(this, "Open apps, tap controls and type with your voice.", 16, RubyUi.secondary), 8)
        val card = RubyUi.card(this, accent = true)
        val demo = android.widget.FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x51FF6595, 0x00FF6595)
            ).apply {
                gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT
                gradientRadius = RubyUi.dp(this@OnboardingActivity, 96).toFloat()
            }
        }
        var previewing = false
        val hint = RubyUi.text(this, "Tap to preview · mic off", 14, RubyUi.ruby, true).apply { gravity = Gravity.CENTER }
        lateinit var chip: StatusChip
        chip = StatusChip(this, {
            previewing = !previewing
            chip.update(if (previewing) Native.PREVIEW else Native.IDLE, 0)
            hint.text = if (previewing) "Tap to end preview" else "Tap to preview · mic off"
        }, previewOnly = true)
        demo.addView(chip, android.widget.FrameLayout.LayoutParams(RubyUi.dp(this, 184), RubyUi.dp(this, 56), Gravity.CENTER))
        card.addView(demo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, RubyUi.dp(this, 104)))
        RubyUi.add(card, hint)
        RubyUi.add(body, card, 20)
        RubyUi.add(body, RubyUi.heading(this, "Tap to talk", 18), 24)
        RubyUi.add(body, RubyUi.text(this, "Once enabled, tap the ruby to listen. Pause after a command. Tap again to stop.", 15, RubyUi.secondary), 4)
        RubyUi.add(body, RubyUi.heading(this, "Keep it within reach", 18), 16)
        RubyUi.add(body, RubyUi.text(this, "Drag to move it. Press and hold to open settings.", 15, RubyUi.secondary), 4)
        RubyUi.add(body, RubyUi.text(this, "Speech recognition runs on your device. The preview never uses the microphone.", 14, RubyUi.positive), 20)
    }

    private fun practice(body: LinearLayout) {
        val card = RubyUi.card(this, accent = true)
        RubyUi.add(card, RubyUi.text(this, "“Click Next”", 24, RubyUi.ink, true))
        practiceDetail = RubyUi.text(this, "", 15, RubyUi.secondary)
        RubyUi.add(card, practiceDetail, 8)
        if (practiceCount > 0 && practiceReceipt.isNotBlank())
            RubyUi.add(card, RubyUi.text(this, PracticeReceipt.verifiedLabel(practiceCount, practiceReceipt), 15, RubyUi.positive, true), 12)
        practiceButton = RubyUi.button(this, "")
        RubyUi.add(card, practiceButton, 16)
        practiceButton.setOnClickListener {
            if (!RequiredPermissions.canPractice(this)) { step = 1; render(); return@setOnClickListener }
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(this, CommandTestActivity::class.java).putExtra(PracticeReceipt.FROM_SETUP, true), 42)
        }
        RubyUi.add(body, card, 16)
        val multiCard = RubyUi.card(this)
        RubyUi.add(multiCard, RubyUi.heading(this, "Multi-step flows", 18))
        RubyUi.add(multiCard, RubyUi.text(this, "Try a 3-step verified sequence and preview the reviewable “Find a cafe nearby” plan — no microphone needed.", 14, RubyUi.secondary), 6)
        val demoBtn = RubyUi.button(this, "Open multi-step demo", cue = CueEvent.MENU_OPEN)
        demoBtn.setOnClickListener {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(this, CommandTestActivity::class.java)
                .putExtra(PracticeReceipt.FROM_SETUP, true)
                .putExtra("actwire.focus_demo", true), 42)
        }
        RubyUi.add(multiCard, demoBtn, 12)
        RubyUi.add(body, multiCard, 12)
        RubyUi.add(body, RubyUi.heading(this, "What you can say", 18), 20)
        val guide = RubyUi.card(this)
        for ((group, examples) in listOf(
            "Open & navigate" to "“Open Telegram”, “Go home”, “Go back”, “Scroll down”, “Undo”",
            "Find & pick controls" to "“Show controls”, then say “Two”, a name, or “Next page”",
            "Type & media" to "“Type hello there”, “Pause music”, “Next track”",
            "Multi-step & goals" to "“Open Maps and navigate home”, “Open Maps and navigate to Sydney Airport”, “Open Spotify and play jazz”, “Open Telegram then show controls”, “Find a cafe nearby”",
            "Abstract hints" to "“I want to keep reading” suggests “Scroll down” without acting"
        )) {
            RubyUi.add(guide, RubyUi.text(this, group, 14, RubyUi.ink, true), if (guide.childCount == 0) 0 else 10)
            RubyUi.add(guide, RubyUi.text(this, examples, 13, RubyUi.secondary), 2)
        }
        RubyUi.add(body, guide, 8)
        RubyUi.add(body, RubyUi.text(this, "Limits: no open-ended autonomous plans. Send, delete, payment, OCR taps and nearby map searches always ask for review first. Say “stop listening” to finish.", 13, RubyUi.muted), 12)
    }

    private fun refresh() {
        if (step == 1) {
            checklist?.refresh()
            next.isEnabled = RequiredPermissions.ready(this)
        } else if (step == 2) {
            val available = RequiredPermissions.canPractice(this)
            practiceDetail.text = when {
                !RequiredPermissions.ready(this) -> "Check your permissions before practicing. You can also finish and set up later."
                !available -> "The voice test needs optional Accessibility access. You can finish now and listen without voice clicks."
                else -> "Open the test, tap Listen and say “Click Next”. You’ll see the step number change."
            }
            practiceButton.text = when {
                !available -> "Review access"
                practiceCount > 0 -> "Practice again"
                else -> "Open command test"
            }
            RubyUi.styleButton(practiceButton, available && practiceCount == 0)
            RubyUi.styleButton(next, !available || practiceCount > 0)
        }
    }
}
