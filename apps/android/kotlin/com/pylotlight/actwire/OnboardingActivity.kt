package com.pylotlight.actwire

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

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
    private var rendering = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        step = savedInstanceState?.getInt("step")?.coerceIn(0, 2) ?: 0
        practiceCount = savedInstanceState?.getInt("practiceCount", 0) ?: 0
        practiceReceipt = savedInstanceState?.getString("practiceReceipt").orEmpty()
        if (WalkthroughPreferences.state(this) == WalkthroughState.NEW)
            WalkthroughPreferences.mark(this, WalkthroughState.OPENED)
        render()
    }
    override fun onStart() {
        super.onStart()
        observer = AccessibilitySetup.Observer(this) { if (step == 1 && !rendering) render() }.also { it.start() }
    }
    override fun onResume() { super.onResume(); if (step == 1 || step == 2) render() }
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
    override fun onBackPressed() {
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
        rendering = true
        val (scroll, body) = RubyUi.page(this)
        RubyUi.add(body, RubyUi.text(this, "ACTWIRE · FIRST SETUP", 12, RubyUi.ruby, true), 8)
        RubyUi.add(body, RubyUi.text(this, "Step ${step + 1} of 3", 14, RubyUi.secondary), 4)
        val progress = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        repeat(3) { index ->
            val line = android.view.View(this).apply { background = RubyUi.shape(this@OnboardingActivity,
                if (index <= step) RubyUi.ruby else RubyUi.border, 4, if (index <= step) RubyUi.ruby else RubyUi.border) }
            progress.addView(line, LinearLayout.LayoutParams(0, RubyUi.dp(this, 4), 1f).apply {
                if (index > 0) marginStart = RubyUi.dp(this@OnboardingActivity, 4)
            })
        }
        RubyUi.add(body, progress, 12)
        val heading = when (step) { 0 -> "Speak. Act. Stay in control."; 1 -> "Give Actwire access"; else -> "Try a real command" }
        RubyUi.add(body, RubyUi.text(this, heading, 28, RubyUi.ink, true), 24)
        when (step) {
            0 -> {
                val card = RubyUi.card(this, accent = true)
                val ruby = StatusChip(this, null)
                card.addView(ruby, LinearLayout.LayoutParams(RubyUi.dp(this, 56), RubyUi.dp(this, 56)))
                RubyUi.add(card, RubyUi.text(this, "The floating ruby is your control", 20, RubyUi.ink, true), 12)
                RubyUi.add(card, RubyUi.text(this, "Tap to listen, tap again to stop. Hold to open settings. The microphone stays off until you choose to listen.", 14, RubyUi.secondary), 8)
                RubyUi.add(card, RubyUi.text(this, "Speech recognition runs locally. No audio or transcript is saved or sent off-device.", 14, RubyUi.positive), 12)
                RubyUi.add(body, card, 16)
                RubyUi.add(body, RubyUi.text(this, "Voice actions use visible accessibility controls. Ordinary exact clicks are direct; sensitive actions require review.", 14, RubyUi.muted), 16)
            }
            1 -> {
                val card = RubyUi.card(this)
                fun status(label: String, granted: Boolean) {
                    RubyUi.add(card, RubyUi.text(this, "$label · ${if (granted) "Ready" else "Needed"}", 16,
                        if (granted) RubyUi.positive else RubyUi.warning, true), if (card.childCount == 0) 0 else 12)
                }
                status("Microphone", RequiredPermissions.audio(this))
                status("Notifications", RequiredPermissions.notification(this))
                status("Floating ruby", RequiredPermissions.overlay(this))
                val voice = AccessibilitySetup.state(this)
                RubyUi.add(card, RubyUi.text(this, "Voice actions · ${voice.title}", 16,
                    if (voice == AccessibilitySetup.State.CONNECTED) RubyUi.positive else RubyUi.warning, true), 16)
                RubyUi.add(card, RubyUi.text(this, "Accessibility is optional for voice actions. Android will ask you to approve each permission yourself.", 13, RubyUi.secondary), 8)
                val permissions = RubyUi.button(this, "Open permission setup", true)
                RubyUi.add(card, permissions, 16)
                permissions.setOnClickListener { startActivity(Intent(this, PermissionsActivity::class.java)) }
                RubyUi.add(body, card, 16)
                RubyUi.add(body, RubyUi.text(this, "Return here when ready. ${RequiredPermissions.count(this)} / 3 required permissions granted.", 14, RubyUi.muted), 12)
            }
            else -> {
                val card = RubyUi.card(this, accent = true)
                RubyUi.add(card, RubyUi.text(this, "1. Tap Listen  ·  2. Say “Click Next”", 16, RubyUi.ink, true))
                RubyUi.add(card, RubyUi.text(this, "3. Watch the local test receipt. No chat or external app is changed.", 14, RubyUi.secondary), 8)
                RubyUi.add(card, RubyUi.text(this, PracticeReceipt.verifiedLabel(practiceCount, practiceReceipt), 14,
                    if (practiceCount > 0) RubyUi.positive else RubyUi.muted, practiceCount > 0), 12)
                if (!RequiredPermissions.ready(this) || AccessibilitySetup.state(this) != AccessibilitySetup.State.CONNECTED)
                    RubyUi.add(card, RubyUi.text(this, "Required permissions and Accessibility must be enabled for the voice-click test.", 12, RubyUi.warning), 8)
                val test = RubyUi.button(this, "Open live command test", true)
                RubyUi.add(card, test, 12)
                test.setOnClickListener {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent(this, CommandTestActivity::class.java).putExtra(PracticeReceipt.FROM_SETUP, true), 42)
                }
                RubyUi.add(body, card, 16)
                RubyUi.section(body, "Try these after setup", 24)
                val examples = RubyUi.card(this)
                for ((command, detail) in listOf(
                    "Open Telegram" to "Launch an installed app",
                    "Show controls" to "See accessible targets and say a number",
                    "Type hello" to "Insert words into an eligible focused field",
                    "Go back" to "Ask Android to go back",
                    "Undo" to "Reverse a verified Actwire insertion or supported navigation",
                    "Scan screen" to "Optional offline Screen OCR on Android 14 or newer, with visual click review"
                )) {
                    RubyUi.add(examples, RubyUi.text(this, "“$command”", 14, RubyUi.ink, true), if (examples.childCount == 0) 0 else 12)
                    RubyUi.add(examples, RubyUi.text(this, detail, 12, RubyUi.muted), 4)
                }
                RubyUi.add(body, examples, 8)
                RubyUi.add(body, RubyUi.text(this, "Hold the ruby for settings, including your listening media target and optional visual assistance.", 13, RubyUi.secondary), 12)
            }
        }
        val next = RubyUi.button(this, when (step) { 0 -> "Continue"; 1 -> "Continue to practice"; else -> "Finish setup" }, true)
        RubyUi.add(body, next, 24)
        next.setOnClickListener {
            if (step < 2) { step++; render() } else {
                WalkthroughPreferences.mark(this, WalkthroughState.COMPLETE)
                finish()
            }
        }
        if (step > 0) {
            val back = RubyUi.button(this, "Previous step")
            RubyUi.add(body, back, 8)
            back.setOnClickListener { step--; render() }
        }
        val skip = RubyUi.button(this, "Skip for now")
        RubyUi.add(body, skip, 8)
        skip.setOnClickListener { skip() }
        setContentView(scroll)
        rendering = false
    }
}
