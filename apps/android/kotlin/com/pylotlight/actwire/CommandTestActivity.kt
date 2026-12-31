package com.pylotlight.actwire

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.text.InputType
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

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
    private var observer: AccessibilitySetup.Observer? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        title = "Actwire command test"
        if (saved != null) state = FixtureState(saved.getInt("step", 1), saved.getInt("receipts", 0), saved.getString("last", "Ready"))
        val (scroll, body) = RubyUi.page(this)
        RubyUi.add(body, RubyUi.text(this, "Command test", 28, RubyUi.ink, true), 8)
        RubyUi.add(body, RubyUi.text(this, "Local practice · no external action", 14, RubyUi.secondary), 4)
        val session = RubyUi.card(this, accent = true)
        grant = RubyUi.text(this, "", 13, RubyUi.secondary)
        RubyUi.add(session, grant)
        setup = button("Set up accessibility") { AccessibilitySetup.openSettings(this) }
        RubyUi.add(session, setup, 8)
        RubyUi.add(session, RubyUi.text(this, "Say “click Next”, pause, then try a sequence or “show controls”.", 14, RubyUi.secondary), 8)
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
            state = state.action(label)
            receipt.text = state.receipt()
            updatePracticeResult()
        }.apply { id = idValue; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES }
        row.addView(target("Previous", R.id.command_test_previous), LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(target("Next", R.id.command_test_next), LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
        controls.addView(row)
        controls.addView(target("Show status", R.id.command_test_status), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })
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
        RubyUi.add(body, RubyUi.text(this, "Focus the dictation field and say “type hello world”. Local test buttons run directly; other app clicks require confirmation. Tap Stop or say “stop listening”.", 12, RubyUi.muted), 12)
        if (intent.getBooleanExtra(PracticeReceipt.FROM_SETUP, false)) {
            val back = RubyUi.button(this, "Return to setup")
            RubyUi.add(body, back, 16)
            back.setOnClickListener { updatePracticeResult(); finish() }
            updatePracticeResult()
        }
        setContentView(scroll)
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
        listenerStatus.text = ListenerStartup.status.line()
        listen.isEnabled = ListenerStartup.status.run != ListenerRun.STARTING && capturePhase != Native.PROCESSING
        if (ListenerStartup.status.run == ListenerRun.STARTING) listen.text = "Starting listener…"
        else if (capturePhase == Native.IDLE && listen.text == "Starting listener…") listen.text = "Listen"
    }

    private fun trigger() {
        if (current !== this) return
        // A running listener receives the explicit test tap directly. Do not
        // request a second foreground-service start from Android.
        if (CaptureService.current?.toggleFixtureFromUi(this) == true) return
        val audio = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val notification = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!audio || !notification || !Settings.canDrawOverlays(this)) {
            speech.text = "Return to Actwire setup and grant microphone, notification and floating-control permissions."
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
