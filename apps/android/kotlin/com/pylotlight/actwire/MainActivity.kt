package com.pylotlight.actwire

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Minimal permission shell. Indicator rendering is Blood-native. */
class MainActivity : Activity() {
    private var preview = false
    private lateinit var indicator: StatusChip
    private lateinit var status: TextView
    private lateinit var start: Button
    private lateinit var disable: Button
    private lateinit var heroTitle: TextView
    private lateinit var permissionStatus: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var previewButton: Button
    private lateinit var permission: Button
    private lateinit var overlay: Button
    private lateinit var voiceSetup: Button
    private lateinit var voiceStatus: TextView
    private lateinit var restrictedHint: TextView
    private lateinit var appInfo: Button
    private var setupObserver: AccessibilitySetup.Observer? = null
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
                Diagnostics.record(this, "Enable blocked • mic=${audioGranted()} notifications=${notificationGranted()} overlay=${Settings.canDrawOverlays(this)}")
                Toast.makeText(this, "Grant microphone, notification and floating-control permissions first", Toast.LENGTH_SHORT).show()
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
        RubyUi.add(hero, RubyUi.text(this, "Preview never records. Tap the floating ruby to listen or stop. Hold it to open settings.", 12, RubyUi.muted), 8)
        RubyUi.add(body, hero, 24)
        val test = RubyUi.button(this, "Open command test page")
        RubyUi.add(body, test, 8)
        test.setOnClickListener { startActivity(Intent(this, CommandTestActivity::class.java)) }

        RubyUi.section(body, "Permissions")
        val permissions = RubyUi.card(this)
        RubyUi.add(permissions, RubyUi.text(this, "Microphone & notifications", 16, RubyUi.ink, true))
        permissionStatus = RubyUi.text(this, "", 13, RubyUi.secondary)
        RubyUi.add(permissions, permissionStatus, 4)
        permission = RubyUi.button(this, "Grant microphone / notifications")
        RubyUi.add(permissions, permission, 8)
        permission.setOnClickListener { requestNeededPermissions() }
        RubyUi.add(permissions, RubyUi.text(this, "Floating control", 16, RubyUi.ink, true), 16)
        overlayStatus = RubyUi.text(this, "", 13, RubyUi.secondary)
        RubyUi.add(permissions, overlayStatus, 4)
        overlay = RubyUi.button(this, "Grant floating-control permission")
        RubyUi.add(permissions, overlay, 8)
        overlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
        }
        RubyUi.add(permissions, RubyUi.text(this, "Voice actions (optional)", 16, RubyUi.ink, true), 16)
        voiceStatus = RubyUi.text(this, "", 13, RubyUi.secondary)
        RubyUi.add(permissions, voiceStatus, 4)
        voiceSetup = RubyUi.button(this, "Set up voice clicks")
        RubyUi.add(permissions, voiceSetup, 8)
        voiceSetup.setOnClickListener { AccessibilitySetup.openSettings(this) }
        RubyUi.add(permissions, RubyUi.text(this, "Enable “${AccessibilitySetup.SERVICE_NAME}” in Android Accessibility. Exact ordinary clicks are direct; consequential actions still require confirmation.", 12, RubyUi.muted), 8)
        restrictedHint = RubyUi.text(this, "If Android shows a restricted-settings notice, review Actwire’s App info. Only if Android offers it and you choose to allow it, return to Accessibility and enable the service manually.", 12, RubyUi.muted)
        RubyUi.add(permissions, restrictedHint, 8)
        appInfo = RubyUi.button(this, "App info (if Android blocks setup)")
        RubyUi.add(permissions, appInfo, 8)
        appInfo.setOnClickListener { AccessibilitySetup.openAppInfo(this) }
        RubyUi.add(body, permissions, 8)

        RubyUi.section(body, "Try it")
        val practice = RubyUi.card(this)
        RubyUi.add(practice, RubyUi.text(this, "“Open Telegram”   ·   “Go home”\n“Show controls”   ·   “Type hello”   ·   “Undo”", 14, RubyUi.secondary))
        RubyUi.add(body, practice, 8)
        val diagnostic = RubyUi.button(this, "View diagnostic log")
        RubyUi.add(body, diagnostic, 12)
        diagnostic.setOnClickListener { showDiagnostics() }
        RubyUi.add(body, RubyUi.text(this, "Offline English recognition · 10-minute listening limit. No audio or transcript is saved or sent off-device. Notification Stop and screen lock stop capture. No automatic start on boot.", 12, RubyUi.muted), 16)
        setContentView(scroll)
    }
    private fun showDiagnostics() {
        val entries = TextView(this).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            textSize = 13f
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(entries) }
        fun reload() {
            entries.text = "Last 150 events on this device, newest first. No audio or spoken text.\n\n" +
                Diagnostics.read(this)
            scroll.scrollTo(0, 0)
        }
        reload()
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Diagnostic log")
            .setView(scroll)
            .setPositiveButton("Done", null)
            .setNeutralButton("Refresh", null)
            .setNegativeButton("Clear", null)
            .show()
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { reload() }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
            Diagnostics.clear(this)
            reload()
        }
    }
    override fun onStart() {
        super.onStart()
        setupObserver = AccessibilitySetup.Observer(this, ::refresh).also { it.start() }
        ListenerStartup.observe(listenerObserver)
    }
    override fun onResume() { super.onResume(); refresh() }
    override fun onStop() {
        setupObserver?.stop()
        setupObserver = null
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
    private fun requestNeededPermissions() {
        val need = mutableListOf<String>()
        if (!audioGranted()) need.add(Manifest.permission.RECORD_AUDIO)
        if (!notificationGranted()) need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 24) else refresh()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grants)
        refresh()
    }
    private fun audioGranted() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun notificationGranted() = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    private fun ready() = audioGranted() && notificationGranted() && Settings.canDrawOverlays(this)
    private fun refresh() {
        if (!::status.isInitialized) return
        fun word(granted: Boolean) = if (granted) "On" else "Needed"
        permissionStatus.text = "Microphone · ${word(audioGranted())}     Notifications · ${word(notificationGranted())}"
        permissionStatus.setTextColor(if (audioGranted() && notificationGranted()) RubyUi.positive else RubyUi.warning)
        overlayStatus.text = if (Settings.canDrawOverlays(this)) "On · ruby can appear over apps" else "Needed · allow display over apps"
        overlayStatus.setTextColor(if (Settings.canDrawOverlays(this)) RubyUi.positive else RubyUi.warning)
        status.text = when (ListenerStartup.status.run) {
            ListenerRun.OFF -> "Microphone off. Enable the floating ruby."
            ListenerRun.STARTING -> ListenerStartup.status.line().removePrefix("Floating listener: ")
            ListenerRun.ENABLED -> "Tap the floating ruby to listen or stop. Hold it to open settings."
            ListenerRun.FAILED -> ListenerStartup.status.line().removePrefix("Floating listener: ")
        }
        val setup = AccessibilitySetup.state(this)
        voiceStatus.text = setup.title
        voiceStatus.setTextColor(if (setup == AccessibilitySetup.State.CONNECTED) RubyUi.positive else RubyUi.warning)
        voiceSetup.text = when (setup) {
            AccessibilitySetup.State.OFF -> "Set up voice clicks"
            AccessibilitySetup.State.PENDING -> "Review accessibility settings"
            AccessibilitySetup.State.CONNECTED -> "Manage voice clicks"
            AccessibilitySetup.State.UNKNOWN -> "Open accessibility settings"
        }
        val showRestricted = setup == AccessibilitySetup.State.OFF || setup == AccessibilitySetup.State.UNKNOWN
        restrictedHint.visibility = if (showRestricted) android.view.View.VISIBLE else android.view.View.GONE
        appInfo.visibility = restrictedHint.visibility
        permission.isEnabled = !audioGranted() || !notificationGranted()
        overlay.isEnabled = !Settings.canDrawOverlays(this)
        permission.visibility = if (permission.isEnabled) View.VISIBLE else View.GONE
        overlay.visibility = if (overlay.isEnabled) View.VISIBLE else View.GONE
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
        start.isEnabled = ready() && listener != ListenerRun.STARTING && listener != ListenerRun.ENABLED
    }
    private fun dp(value: Int) = RubyUi.dp(this, value)
}
