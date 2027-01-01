package com.pylotlight.actwire

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.Switch
import android.widget.SeekBar
import android.content.res.ColorStateList

/** Minimal permission shell. Indicator rendering is Blood-native. */
class MainActivity : Activity() {
    private var preview = false
    private lateinit var indicator: StatusChip
    private lateinit var status: TextView
    private lateinit var start: Button
    private lateinit var disable: Button
    private lateinit var heroTitle: TextView
    private lateinit var previewButton: Button
    private val listenerObserver: () -> Unit = { refresh() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Native.ensureLoaded()
        val (scroll, body) = RubyUi.page(this)
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title.addView(RubyUi.text(this, "Actwire", 32, RubyUi.ink, true))
        RubyUi.add(title, RubyUi.text(this, "Voice control · on device", 14, RubyUi.secondary), 4)
        heading.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val offline = RubyUi.text(this, "LOCAL", 12, RubyUi.positive, true).apply {
            background = RubyUi.shape(this@MainActivity, RubyUi.surface, 8)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        heading.addView(offline)
        RubyUi.add(body, heading, 8)

        val hero = RubyUi.card(this, accent = true)
        val heroRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        indicator = StatusChip(this, null)
        heroRow.addView(indicator, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) })
        val heroCopy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heroTitle = RubyUi.text(this, "Floating listener", 20, RubyUi.ink, true)
        heroCopy.addView(heroTitle)
        status = RubyUi.text(this, "", 14, RubyUi.secondary)
        RubyUi.add(heroCopy, status, 4)
        heroRow.addView(heroCopy, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        RubyUi.add(hero, heroRow)
        start = RubyUi.button(this, "Enable floating control", true)
        RubyUi.add(hero, start, 16)
        start.setOnClickListener {
            if (CaptureService.current?.isEnabled() == true) {
                ListenerStartup.enabled()
                return@setOnClickListener
            }
            if (!ready()) {
                Diagnostics.record(this, "Enable blocked • mic=${RequiredPermissions.audio(this)} notifications=${RequiredPermissions.notification(this)} overlay=${RequiredPermissions.overlay(this)}")
                openPermissions()
                return@setOnClickListener
            }
            if (!ListenerStartup.begin()) return@setOnClickListener
            try {
                startForegroundService(Intent(this, CaptureService::class.java).setAction(CaptureService.ENABLE))
            } catch (e: RuntimeException) {
                Diagnostics.record(this, "Service start failed • ${Diagnostics.failure(e)}")
                ListenerStartup.failed(ListenerStage.REQUEST, e)
                Toast.makeText(this, ListenerStartup.status.line(), Toast.LENGTH_LONG).show()
            }
        }
        disable = RubyUi.button(this, "Disable floating control / stop mic")
        RubyUi.add(hero, disable, 8)
        disable.setOnClickListener {
            if (!stopService(Intent(this, CaptureService::class.java))) ListenerStartup.reset()
        }
        previewButton = RubyUi.button(this, "Preview ruby animation")
        RubyUi.add(hero, previewButton, 8)
        previewButton.setOnClickListener {
            preview = !preview
            val width = if (preview) 160 else 56
            indicator.layoutParams = (indicator.layoutParams as LinearLayout.LayoutParams).apply { this.width = dp(width) }
            indicator.update(if (preview) Native.PREVIEW else Native.IDLE, 0)
            previewButton.text = if (preview) "Stop visual preview" else "Preview ruby animation"
        }
        RubyUi.add(hero, RubyUi.text(this, "Preview never records. Tap the floating ruby to listen or stop. Drag to move; hold for settings.", 12, RubyUi.muted), 8)
        RubyUi.add(body, hero, 24)
        val settings = RubyUi.button(this, "Settings ›")
        RubyUi.add(body, settings, 12)
        settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }

        RubyUi.section(body, "Media")
        val mediaCard = RubyUi.card(this)
        val mediaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((index, cmd) in listOf(MediaCommand.PREVIOUS, MediaCommand.TOGGLE, MediaCommand.NEXT).withIndex()) {
            val button = RubyUi.button(this, when (cmd) {
                MediaCommand.PREVIOUS -> "Previous"
                MediaCommand.NEXT -> "Skip"
                else -> "Play / pause"
            })
            mediaRow.addView(button,LinearLayout.LayoutParams(0,dp(48),1f).apply { if (index > 0) marginStart = dp(4) })
            button.setOnClickListener { Toast.makeText(this,MediaCommands.dispatch(this,cmd),Toast.LENGTH_SHORT).show() }
        }
        RubyUi.add(mediaCard,mediaRow)
        RubyUi.add(mediaCard,RubyUi.text(this,"Say “pause music”, “play music”, or “next track” while listening.",12,RubyUi.muted),8)
        RubyUi.add(body,mediaCard,8)

        RubyUi.section(body, "Try it")
        val practice = RubyUi.card(this)
        RubyUi.add(practice, RubyUi.text(this, "“Open Telegram”   ·   “Go home”\n“Show controls”   ·   “Type hello”   ·   “Undo”", 14, RubyUi.secondary))
        val test = RubyUi.button(this, "Open command test page")
        RubyUi.add(practice, test, 12)
        test.setOnClickListener { startActivity(Intent(this, CommandTestActivity::class.java)) }
        RubyUi.add(body, practice, 8)
        RubyUi.add(body, RubyUi.text(this, "Offline English recognition · 10-minute listening limit. No audio or transcript is saved or sent off-device. Screen lock stops the microphone but keeps the listener armed. Disable stops the service. No automatic start on boot.", 12, RubyUi.muted), 16)
        setContentView(scroll)
        WalkthroughPreferences.maybeOpen(this, state != null)
    }
    override fun onStart() {
        super.onStart()
        ListenerStartup.observe(listenerObserver)
    }
    override fun onResume() { super.onResume(); refresh() }
    override fun onStop() {
        ListenerStartup.forget(listenerObserver)
        super.onStop()
    }
    override fun onPause() {
        preview = false
        if (::indicator.isInitialized) {
            indicator.layoutParams = (indicator.layoutParams as LinearLayout.LayoutParams).apply { width = dp(56) }
            indicator.update(Native.IDLE, 0)
        }
        if (::previewButton.isInitialized) previewButton.text = "Preview ruby animation"
        super.onPause()
    }
    private fun openPermissions() { startActivity(Intent(this, PermissionsActivity::class.java)) }
    private fun ready() = RequiredPermissions.ready(this)
    private fun refresh() {
        if (!::status.isInitialized) return
        status.text = when (ListenerStartup.status.run) {
            ListenerRun.OFF -> "Microphone off. Enable the floating ruby."
            ListenerRun.STARTING -> ListenerStartup.status.line().removePrefix("Floating listener: ")
            ListenerRun.ENABLED -> if (CaptureService.current?.isSuspended() == true)
                "Armed · microphone off. Ruby returns after unlock."
                else "Tap the floating ruby to listen or stop. Drag to move; hold for settings."
            ListenerRun.FAILED -> ListenerStartup.status.line().removePrefix("Floating listener: ")
        }
        val listener = ListenerStartup.status.run
        heroTitle.text = when (listener) {
            ListenerRun.OFF -> "Listener off"
            ListenerRun.STARTING -> "Starting listener"
            ListenerRun.ENABLED -> "Listener enabled"
            ListenerRun.FAILED -> "Listener needs attention"
        }
        status.setTextColor(when (listener) {
            ListenerRun.ENABLED -> RubyUi.positive
            ListenerRun.FAILED -> RubyUi.warning
            else -> RubyUi.secondary
        })
        disable.visibility = if (listener == ListenerRun.ENABLED || listener == ListenerRun.STARTING) View.VISIBLE else View.GONE
        start.visibility = if (listener == ListenerRun.ENABLED) View.GONE else View.VISIBLE
        start.text = when (listener) {
            ListenerRun.STARTING -> "Starting floating control…"
            ListenerRun.ENABLED -> "Floating control enabled"
            ListenerRun.FAILED -> "Retry floating control"
            ListenerRun.OFF -> if (ready()) "Enable floating control" else "Complete required permissions"
        }
        start.isEnabled = listener != ListenerRun.STARTING && listener != ListenerRun.ENABLED
    }
    private fun dp(value: Int) = RubyUi.dp(this, value)
}
