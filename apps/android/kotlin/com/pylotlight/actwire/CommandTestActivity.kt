package com.pylotlight.actwire

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.text.InputType
import android.widget.LinearLayout
import android.widget.TextView

/** Small, deterministic local fixture; receipts are produced by the actual button handlers. */
internal data class FixtureState(val step: Int = 1, val receipts: Int = 0, val last: String = "Ready") {
    fun action(label: String): FixtureState = when (label) {
        "Next" -> copy(step = step + 1, receipts = receipts + 1, last = "Next received")
        "Previous" -> copy(step = (step - 1).coerceAtLeast(1), receipts = receipts + 1, last = "Previous received")
        "Show status" -> copy(receipts = receipts + 1, last = "Status received")
        else -> this
    }
    fun receipt(): String = "Step $step · $last (#$receipts)"
}

internal object FixtureControls {
    fun label(viewId: String): String? = when (viewId) {
        "com.pylotlight.actwire:id/command_test_previous" -> "Previous"
        "com.pylotlight.actwire:id/command_test_next" -> "Next"
        "com.pylotlight.actwire:id/command_test_status" -> "Show status"
        else -> null
    }
    const val TEXT_ID = "com.pylotlight.actwire:id/command_test_text"
    const val ROOT_ID = "com.pylotlight.actwire:id/command_test_controls"
}

/**
 * Only this live Activity's three identified local controls may be resolved by
 * the accessibility adapter. It does not implement or bypass command matching.
 */
class CommandTestActivity : Activity() {
    companion object {
        internal var current: CommandTestActivity? = null
            private set
    }
    internal var token: Long = 0L
        private set
    private var state = FixtureState()
    internal fun receiptState(): FixtureState = state
    private lateinit var receipt: TextView
    private lateinit var grant: TextView
    private lateinit var setup: Button
    private lateinit var listen: Button
    private lateinit var speech: TextView
    private lateinit var listenerStatus: TextView
    private var capturePhase = Native.IDLE
    private val listenerObserver: () -> Unit = { refreshListener() }
    private lateinit var panel: ProposalPanel
    private lateinit var demoPanel: ProposalPanel
    private lateinit var demoStatus: TextView
    private lateinit var sequenceDemoButton: Button
    private val demoHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var demoRunning = false
    private var demoToken = 0
    private var observer: AccessibilitySetup.Observer? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        CueAudio.prepare(this)
        title = "Actwire command test"
        if (saved != null) state = FixtureState(saved.getInt("step", 1), saved.getInt("receipts", 0), saved.getString("last", "Ready"))
        val (scroll, body) = RubyUi.page(this)
        val fromSetup = intent.getBooleanExtra(PracticeReceipt.FROM_SETUP, false)
        val header = RubyUi.row(this)
        header.addView(RubyUi.heading(this, "Command test", 24), RubyUi.weighted())
        header.addView(RubyUi.quiet(this, if (fromSetup) "Back to setup" else "Done", cue = CueEvent.CANCEL).apply {
            setOnClickListener { updatePracticeResult(); finish() }
        })
        RubyUi.add(body, header)
        if (fromSetup) updatePracticeResult()
        val session = RubyUi.card(this, accent = true)
        grant = RubyUi.text(this, "", 13, RubyUi.secondary)
        RubyUi.add(session, grant)
        setup = button("Set up accessibility") { AccessibilitySetup.openSettings(this) }
        RubyUi.add(session, setup, 8)
        RubyUi.add(session, RubyUi.text(this, "Tap Listen, say “Click Next” and pause. Watch the step number change below.", 14, RubyUi.secondary), 8)
        listen = button("Listen") { trigger() }.also { RubyUi.styleButton(it, true) }
        RubyUi.add(session, listen, 12)
        listenerStatus = RubyUi.text(this, "", 12, RubyUi.muted)
        RubyUi.add(session, listenerStatus, 8)
        speech = RubyUi.text(this, "Microphone off · no transcript yet", 14, RubyUi.ink).apply { maxLines = 4 }
        RubyUi.add(session, speech, 8)
        RubyUi.add(body, session, 16)
        RubyUi.section(body, "Test controls", 16)

        val controls = RubyUi.card(this).apply {
            id = R.id.command_test_controls
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun target(label: String, idValue: Int): Button = button(label) {
            stopSequenceDemo()
            state = state.action(label)
            receipt.text = state.receipt()
            updatePracticeResult()
        }.apply { id = idValue; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES }
        row.addView(target("Previous", R.id.command_test_previous), RubyUi.weighted())
        row.addView(target("Next", R.id.command_test_next), RubyUi.weighted().apply { marginStart = dp(8) })
        controls.addView(row)
        controls.addView(target("Show status", R.id.command_test_status), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        controls.addView(EditText(this).apply {
            id = R.id.command_test_text
            hint = "Dictation test"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setTextColor(RubyUi.ink)
            setHintTextColor(RubyUi.muted)
            background = RubyUi.shape(this@CommandTestActivity, RubyUi.bg, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            minHeight = dp(48)
            setSingleLine(false)
            // Focus without covering the microphone stop control with the keyboard.
            showSoftInputOnFocus = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        RubyUi.add(body, controls, 8)
        receipt = RubyUi.text(this, state.receipt(), 18, RubyUi.positive, true).apply {
            background = RubyUi.shape(this@CommandTestActivity, RubyUi.surface, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        receipt.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        RubyUi.add(body, receipt, 12)

        panel = ProposalPanel(this,
            { CaptureService.current?.confirmFixture(this) },
            { CaptureService.current?.cancelFixture(this) },
            { AccessibilitySetup.openSettings(this) })
        RubyUi.add(body, panel, 8)
        RubyUi.add(body, RubyUi.text(this, "Focus the dictation field and say “type hello world”. Practice buttons also accept 2–4 step sequences like “Click next, click previous, click show status” or “Click next four times”. Tap Stop or say “stop listening”.", 12, RubyUi.muted), 12)

        val demoSection = RubyUi.text(this, "MULTI-STEP DEMO", 12, RubyUi.ruby, true).apply { letterSpacing = .1f }
        RubyUi.add(body, demoSection, 20)
        val demoCard = RubyUi.card(this, accent = true)
        RubyUi.add(demoCard, RubyUi.text(this, "Try how Actwire runs chained actions without turning on the mic.", 13, RubyUi.secondary))
        sequenceDemoButton = button("Run sequence demo · 3 steps") { startSequenceDemo() }
        RubyUi.add(demoCard, sequenceDemoButton, 12)
        val previewPlanButton = button("Preview “Find a cafe nearby” plan") {
            val sample = WorkflowPlan(
                requiresReview = true,
                summary = "Search maps for cafe",
                steps = listOf(WorkflowStep(WorkflowKind.MAPS, "cafe", WorkflowRisk.REVIEW, WorkflowVerify.FOREGROUND))
            )
            demoStatus.text = "Demo preview · nothing will launch unless you tap Run plan."
            demoPanel.workflowProposal(sample)
        }
        RubyUi.add(demoCard, previewPlanButton, 8)
        demoStatus = RubyUi.text(this, "Demo idle · mic off", 13, RubyUi.muted)
        RubyUi.add(demoCard, demoStatus, 10)
        demoPanel = ProposalPanel(this,
            { demoPanel.result("Demo complete — by voice, tapping Run plan opens Maps so you pick the route.")
              demoStatus.text = "Review gate verified · no app launched." },
            { demoPanel.result("Demo cancelled — nothing launched.")
              demoStatus.text = "Cancelled · no app launched." },
            { AccessibilitySetup.openSettings(this) })
        RubyUi.add(demoCard, demoPanel, 8)
        RubyUi.add(demoCard, RubyUi.text(this, "Cross-app “open app and do X” voice flows:", 13, RubyUi.ink, true), 12)
        RubyUi.add(demoCard, RubyUi.text(this, "• “Navigate home”\n• “Open Maps and navigate home”\n• “Open Maps and navigate to Sydney Airport”\n• “Open Maps and search for coffee”\n• “Open Spotify and play media”\n• “Open Spotify and play jazz”\n• “Open Telegram then show controls”\n• “Go home and open Spotify”\n• “Pause music, go home, then open Maps”\n• “Keep reading then show what I can tap”", 13, RubyUi.secondary), 4)
        RubyUi.add(demoCard, RubyUi.text(this, "Each step waits for the previous screen to settle. Send, delete, pay, negation, URLs and >3 steps are always rejected before step 1.", 12, RubyUi.muted), 8)
        RubyUi.add(body, demoCard, 8)
        setContentView(scroll)
        if (intent.getBooleanExtra("actwire.focus_demo", false))
            scroll.post { scroll.smoothScrollTo(0, demoSection.top) }
    }

    private fun stopSequenceDemo() {
        demoToken++
        demoHandler.removeCallbacksAndMessages(null)
        if (demoRunning) {
            demoRunning = false
            if (::sequenceDemoButton.isInitialized) sequenceDemoButton.isEnabled = true
        }
    }

    private fun startSequenceDemo() {
        if (demoRunning) return
        val steps = listOf("Next", "Previous", "Show status")
        val runId = ++demoToken
        demoRunning = true
        sequenceDemoButton.isEnabled = false
        demoPanel.clear()
        demoStatus.text = "Starting 3-step receipt demo · mic off"
        fun stepAt(index: Int) {
            if (runId != demoToken || isFinishing) return
            if (index >= steps.size) {
                demoRunning = false
                sequenceDemoButton.isEnabled = true
                demoStatus.text = "Sequence demo complete: 3/3 real receipts verified."
                CueAudio.play(this, CueEvent.ACKNOWLEDGE)
                return
            }
            val label = steps[index]
            state = state.action(label)
            receipt.text = state.receipt()
            updatePracticeResult()
            demoStatus.text = "Step ${index + 1}/3: $label → ${state.last}"
            CueAudio.play(this, CueEvent.UI_TAP)
            demoHandler.postDelayed({ stepAt(index + 1) }, 500L)
        }
        demoHandler.postDelayed({ stepAt(0) }, 250L)
    }

    private fun updatePracticeResult() {
        if (!intent.getBooleanExtra(PracticeReceipt.FROM_SETUP, false)) return
        // Both manual and spoken actions go through the real fixture handler;
        // do not claim a receipt proves which input method was used.
        setResult(RESULT_OK, Intent().putExtra(PracticeReceipt.COUNT, state.receipts)
            .putExtra(PracticeReceipt.TEXT, state.receipt()))
    }

    override fun onStart() {
        super.onStart()
        observer = AccessibilitySetup.Observer(this, ::refreshGrant).also { it.start() }
        ListenerStartup.observe(listenerObserver)
        refreshListener()
    }
    override fun onResume() {
        super.onResume()
        token = SystemClock.elapsedRealtimeNanos()
        current = this
        refreshGrant()
        refreshListener()
        CaptureService.current?.showFixture(this)
    }
    override fun onPause() {
        stopSequenceDemo()
        if (current === this) {
            current = null
            token = 0L
            CaptureService.current?.hideFixture(this)
        }
        super.onPause()
    }
    override fun onStop() {
        observer?.stop()
        observer = null
        ListenerStartup.forget(listenerObserver)
        super.onStop()
    }
    override fun onSaveInstanceState(out: Bundle) {
        out.putInt("step", state.step); out.putInt("receipts", state.receipts); out.putString("last", state.last)
        super.onSaveInstanceState(out)
    }

    private fun refreshGrant() {
        val status = AccessibilitySetup.state(this)
        grant.text = "Accessibility: ${status.title}"
        setup.visibility = if (status == AccessibilitySetup.State.CONNECTED) View.GONE else View.VISIBLE
    }
    private fun refreshListener() {
        if (!::listenerStatus.isInitialized) return
        val status = ListenerStartup.status
        listenerStatus.visibility = if (status.run == ListenerRun.FAILED || status.run == ListenerRun.STARTING) View.VISIBLE else View.GONE
        listenerStatus.text = status.line()
        listen.isEnabled = ListenerStartup.status.run != ListenerRun.STARTING && capturePhase != Native.PROCESSING
        if (ListenerStartup.status.run == ListenerRun.STARTING) listen.text = "Starting listener…"
        else if (capturePhase == Native.IDLE && listen.text == "Starting listener…") listen.text = "Listen"
    }

    private fun trigger() {
        if (current !== this) return
        // A running listener receives the explicit test tap directly. Do not
        // request a second foreground-service start from Android.
        if (CaptureService.current?.toggleFixtureFromUi(this) == true) return
        if (!RequiredPermissions.ready(this)) {
            startActivity(Intent(this, PermissionsActivity::class.java))
            return
        }
        if (!ListenerStartup.begin()) return
        try {
            // A real user tap in this visible Activity is the only fixture start/stop entry.
            startForegroundService(Intent(this, CaptureService::class.java).setAction(CaptureService.FIXTURE_TOGGLE))
        } catch (e: RuntimeException) {
            ListenerStartup.failed(ListenerStage.REQUEST, e)
        }
    }

    internal fun captureUpdate(phase: Int, transcript: String) {
        capturePhase = phase
        val status = when (phase) {
            Native.REQUESTING -> "Preparing local speech model…"
            Native.LISTENING -> "Listening · speak now"
            Native.PROCESSING -> "Finalizing · microphone off"
            Native.FAILED -> "Speech or microphone unavailable"
            else -> "Microphone off"
        }
        listen.text = when (phase) {
            Native.REQUESTING, Native.LISTENING -> "Stop listening"
            Native.PROCESSING -> "Finalizing…"
            else -> "Listen"
        }
        listen.isEnabled = phase != Native.PROCESSING && ListenerStartup.status.run != ListenerRun.STARTING
        speech.text = if (transcript.isBlank()) status else "$status\n$transcript"
    }
    internal fun showProposal(p: ClickProposal) { panel.proposal(p); listen.text = "Cancel proposal" }
    internal fun showResult(message: String) { panel.result(message) }
    internal fun showSetup(status: AccessibilitySetup.State) { panel.setupRequired(status) }
    internal fun clearProposal() { panel.clear() }
    internal fun serviceStopped() { captureUpdate(Native.IDLE, ""); clearProposal() }

    private fun dp(value: Int) = RubyUi.dp(this, value)
    private fun button(label: String, handler: () -> Unit): Button = RubyUi.button(this, label).apply {
        setOnClickListener { handler() }
    }
}
