package com.pylotlight.actwire

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

internal data class HomeStatus(val title: String, val detail: String, val action: String, val actionable: Boolean = true)

internal fun homeStatus(status: ListenerStatus, ready: Boolean, suspended: Boolean, phase: Int): HomeStatus =
    when (status.run) {
        ListenerRun.OFF -> if (ready)
            HomeStatus("Ruby hidden", "Show the ruby over your apps. The microphone stays off until you tap to listen.", "Show floating ruby")
        else HomeStatus("Set up voice control", "Allow microphone access and let Actwire show the ruby over other apps.", "Review permissions")
        ListenerRun.STARTING -> HomeStatus("Starting up", "Preparing ${status.stage.title}…", "Starting…", false)
        ListenerRun.FAILED -> HomeStatus("Couldn’t start", status.line().removePrefix("Floating listener: "),
            if (ready) "Try again" else "Review permissions")
        ListenerRun.ENABLED -> when {
            suspended -> HomeStatus("Ruby paused", "Microphone off. Unlock to bring back the ruby.", "Paused", false)
            phase == Native.REQUESTING -> HomeStatus("Getting ready", "Preparing speech recognition on this device.", "Cancel")
            phase == Native.LISTENING -> HomeStatus("Listening", "Speak, then pause. Say “stop listening” or tap below to end the session.", "Stop listening")
            phase == Native.PROCESSING -> HomeStatus("Finishing up", "Microphone off. Processing speech on this device.", "Finishing…", false)
            phase == Native.FAILED -> HomeStatus("Can’t listen", "Microphone off. Check microphone access or try again.", "Retry listening")
            else -> HomeStatus("Ready to listen", "Microphone off. Tap the ruby in any app or start here.", "Start listening")
        }
    }

class MainActivity : Activity() {
    private lateinit var heroTitle: TextView
    private lateinit var detail: TextView
    private lateinit var action: Button
    private lateinit var hide: Button
    private lateinit var gestureHint: TextView
    private lateinit var practice: Button
    private val listenerObserver: () -> Unit = { refresh() }
    private val setupObserver by lazy { AccessibilitySetup.Observer(this, ::refresh) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        CueAudio.prepare(this)
        Native.ensureLoaded()
        val (scroll, body) = RubyUi.page(this)
        val header = RubyUi.row(this)
        header.addView(RubyUi.heading(this, "Actwire").apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_ruby, 0, 0, 0)
            compoundDrawablePadding = RubyUi.dp(context, 8)
        }, RubyUi.weighted())
        header.addView(RubyUi.quiet(this, "Settings", cue = CueEvent.MENU_OPEN).apply {
            setOnClickListener { startActivity(Intent(context, SettingsActivity::class.java)) }
        })
        RubyUi.add(body, header)
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        RubyUi.add(body, RubyUi.quiet(this, "v$version · Updates & changelog ›", cue = CueEvent.MENU_OPEN).apply {
            setOnClickListener { startActivity(Intent(context, UpdatesActivity::class.java)) }
        }, 4)

        val hero = RubyUi.card(this, accent = true)
        val signal = RubyUi.row(this)
        signal.addView(RubyUi.text(this, "ON DEVICE", 12, RubyUi.ruby, true).apply { letterSpacing = .1f }, RubyUi.weighted())
        signal.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_signal)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        RubyUi.add(hero, signal)
        heroTitle = RubyUi.heading(this, "", 26).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        RubyUi.add(hero, heroTitle, 4)
        detail = RubyUi.text(this, "", 15, RubyUi.secondary)
        RubyUi.add(hero, detail, 4)
        action = RubyUi.button(this, "", true)
        RubyUi.add(hero, action, 20)
        action.setOnClickListener {
            if (ListenerStartup.status.run == ListenerRun.ENABLED) CaptureService.current?.toggleFromHome()
            else enable()
        }
        hide = RubyUi.quiet(this, "Hide ruby and stop listening", cue = CueEvent.CANCEL)
        hide.setOnClickListener {
            if (!stopService(Intent(this, CaptureService::class.java))) ListenerStartup.reset()
        }
        RubyUi.add(hero, hide, 4)
        RubyUi.add(body, hero, 16)
        gestureHint = RubyUi.text(this, "Drag to move the ruby. Hold it for settings.", 13, RubyUi.secondary)
        RubyUi.add(body, gestureHint, 12)

        addMedia(body)
        RubyUi.section(body, "Voice commands")
        val commands = RubyUi.card(this)
        for ((phrase, hint) in listOf(
            "Open Maps and navigate home" to "Open Maps and request directions home",
            "Open Maps and navigate to Sydney Airport" to "Request a route to a named place",
            "Open Spotify and play jazz" to "Request a search in the selected music app",
            "Show controls" to "Numbered list — say a number or the item name",
            "Go back" to "Navigate back; undo restores Actwire text edits",
            "Type hello" to "Insert text in a focused field (never submits)"
        )) {
            RubyUi.add(commands, RubyUi.text(this, "“$phrase”", 16, RubyUi.ink, true), if (commands.childCount == 0) 0 else 12)
            RubyUi.add(commands, RubyUi.text(this, hint, 13, RubyUi.secondary), 2)
        }
        RubyUi.add(commands, RubyUi.text(this, "Unique everyday controls can run directly. Suggestions, ambiguous targets and sensitive actions need review. Try “what can I tap?” for guidance.", 12, RubyUi.muted), 12)
        practice = RubyUi.button(this, "", cue = CueEvent.MENU_OPEN)
        RubyUi.add(commands, practice, 16)
        practice.setOnClickListener {
            val destination = if (RequiredPermissions.canPractice(this)) CommandTestActivity::class.java else PermissionsActivity::class.java
            startActivity(Intent(this, destination))
        }
        RubyUi.add(body, commands, 8)

        RubyUi.add(body, RubyUi.text(this, "English speech recognition runs on this device. Listening stops after 10 minutes or when you lock the screen.", 13, RubyUi.muted), 24)
        setContentView(scroll)
        WalkthroughPreferences.maybeOpen(this, state != null)
    }

    private fun addMedia(body: android.widget.LinearLayout) {
        RubyUi.section(body, "Media playback")
        val media = RubyUi.row(this)
        val controls = listOf(MediaCommand.PREVIOUS to android.R.drawable.ic_media_previous,
            MediaCommand.TOGGLE to R.drawable.ic_play_pause, MediaCommand.NEXT to android.R.drawable.ic_media_next)
        for ((command, icon) in controls) {
            val button = android.widget.ImageButton(this).apply {
                contentDescription = command.label
                setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(if (command == MediaCommand.TOGGLE) RubyUi.ruby else RubyUi.ink)
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF),
                    RubyUi.shape(context, RubyUi.surface, 16), null)
                minimumHeight = RubyUi.dp(context, 52)
                setOnClickListener {
                    CueAudio.play(context, CueEvent.UI_TAP)
                    Toast.makeText(context, MediaCommands.dispatch(context, command), Toast.LENGTH_SHORT).show()
                }
            }
            media.addView(button, RubyUi.weighted().apply { if (media.childCount > 0) marginStart = RubyUi.dp(this@MainActivity, 8) })
        }
        RubyUi.add(body, media, 8)
        RubyUi.add(body, RubyUi.text(this, "Try “pause music” or “next track” while listening.", 13, RubyUi.secondary), 8)
    }

    private fun enable() {
        if (CaptureService.current?.isEnabled() == true) {
            ListenerStartup.enabled()
            return
        }
        if (!RequiredPermissions.ready(this)) {
            startActivity(Intent(this, PermissionsActivity::class.java))
            return
        }
        if (!ListenerStartup.begin()) return
        try {
            startForegroundService(Intent(this, CaptureService::class.java).setAction(CaptureService.ENABLE))
        } catch (e: RuntimeException) {
            Diagnostics.record(this, "Service start failed • ${Diagnostics.failure(e)}")
            ListenerStartup.failed(ListenerStage.REQUEST, e)
        }
    }

    override fun onStart() {
        super.onStart()
        ListenerStartup.observe(listenerObserver)
        setupObserver.start()
    }
    override fun onResume() { super.onResume(); refresh() }
    override fun onStop() {
        setupObserver.stop()
        ListenerStartup.forget(listenerObserver)
        super.onStop()
    }

    private fun refresh() {
        val listener = ListenerStartup.status
        val service = CaptureService.current
        val phase = service?.displayPhase ?: Native.IDLE
        val state = homeStatus(listener, RequiredPermissions.ready(this), service?.isSuspended() == true, phase)
        heroTitle.text = state.title
        detail.text = state.detail
        detail.setTextColor(when {
            listener.run == ListenerRun.FAILED || phase == Native.FAILED -> RubyUi.warning
            phase == Native.LISTENING -> RubyUi.positive
            else -> RubyUi.secondary
        })
        action.text = state.action
        action.isEnabled = state.actionable
        hide.text = if (phase == Native.LISTENING || phase == Native.REQUESTING) "Stop and hide ruby" else "Hide ruby"
        hide.visibility = if (listener.run == ListenerRun.ENABLED || listener.run == ListenerRun.STARTING) View.VISIBLE else View.GONE
        gestureHint.visibility = if (listener.run == ListenerRun.ENABLED) View.VISIBLE else View.GONE
        practice.text = if (RequiredPermissions.canPractice(this)) "Try commands & multi-step demo" else "Set up voice actions"
    }
}
