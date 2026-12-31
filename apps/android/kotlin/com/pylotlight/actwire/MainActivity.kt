package com.pylotlight.actwire

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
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
        window.statusBarColor = Color.rgb(22, 18, 26)
        window.navigationBarColor = Color.rgb(22, 18, 26)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.rgb(22, 18, 26))
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.gravity = Gravity.CENTER_HORIZONTAL
        body.setPadding(dp(24), dp(24), dp(24), dp(24))
        scroll.addView(body)
        body.addView(label("Actwire", 30))
        button(body, "Open command test page").setOnClickListener {
            startActivity(Intent(this, CommandTestActivity::class.java))
        }
        button(body, "View diagnostic log").setOnClickListener { showDiagnostics() }
        body.addView(label("Local English speech recognition. The preview never records. Tap the floating chip to see live words while speaking; no audio or transcript is saved or sent off-device. Optional accessibility clicks require a separate physical confirmation.", 15))
        body.addView(label("Local visual preview (not the floating listener)", 13))
        indicator = StatusChip(this, null)
        body.addView(indicator, LinearLayout.LayoutParams(dp(228), dp(64)).apply {
            topMargin = dp(20); bottomMargin = dp(8)
        })
        button(body, "Toggle indicator preview").setOnClickListener {
            preview = !preview
            indicator.update(if (preview) Native.PREVIEW else Native.IDLE, 0)
        }
        permission = button(body, "Grant microphone / notification permission")
        permission.setOnClickListener { requestNeededPermissions() }
        overlay = button(body, "Grant floating-control permission")
        overlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
        }
        body.addView(label("Voice clicks (optional)", 20))
        voiceStatus = label("", 15)
        body.addView(voiceStatus)
        voiceSetup = button(body, "Set up voice clicks")
        voiceSetup.setOnClickListener { AccessibilitySetup.openSettings(this) }
        body.addView(label("In Android Accessibility, choose “${AccessibilitySetup.SERVICE_NAME}” and turn it on. Say “open Telegram”, “go home”, “scroll down”, “show controls”, or focus an eligible text field and dictate. App clicks still require confirmation.", 14))
        restrictedHint = label("If Android blocks accessibility for this sideloaded app, review Actwire’s App info and Android’s restricted-settings notice. Only if Android offers it and you choose to allow it, return to Accessibility and enable the service manually.", 13)
        body.addView(restrictedHint)
        appInfo = button(body, "App info (if Android blocks setup)")
        appInfo.setOnClickListener { AccessibilitySetup.openAppInfo(this) }
        start = button(body, "Enable floating control")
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
        button(body, "Disable floating control / stop mic").setOnClickListener {
            if (!stopService(Intent(this, CaptureService::class.java))) ListenerStartup.reset()
        }
        status = label("", 14)
        body.addView(status)
        body.addView(label("Tap the floating chip to start listening (maximum 10 minutes), tap again to stop. First use prepares the bundled offline model. The final transcript remains in the chip until the next session or disable. Pause after a command. Say open <app>, go home, scroll down, show controls, click an exact visible label, type or say into a focused plain-text field, or stop listening. The persistent notification can disable it. Locking your phone stops it. No service auto-starts on boot.", 14))
        setContentView(scroll)
    }
    private fun showDiagnostics() {
        val entries = TextView(this).apply {
            setPadding(dp(20), dp(12), dp(20), dp(12))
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
        if (::indicator.isInitialized) indicator.update(Native.IDLE, 0)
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
        fun word(granted: Boolean) = if (granted) "granted" else "not granted"
        status.text = "Microphone: ${word(audioGranted())}\nNotifications: ${word(notificationGranted())}\nFloating-control permission: ${word(Settings.canDrawOverlays(this))}\n${ListenerStartup.status.line()}"
        val setup = AccessibilitySetup.state(this)
        voiceStatus.text = "${AccessibilitySetup.SERVICE_NAME}: ${setup.title}"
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
        val listener = ListenerStartup.status.run
        start.text = when (listener) {
            ListenerRun.STARTING -> "Starting floating control…"
            ListenerRun.ENABLED -> "Floating control enabled"
            ListenerRun.FAILED -> "Retry floating control"
            ListenerRun.OFF -> "Enable floating control"
        }
        start.isEnabled = ready() && listener != ListenerRun.STARTING && listener != ListenerRun.ENABLED
    }
    private fun dp(value: Int) = Math.round(resources.displayMetrics.density * value)
    private fun label(text: String, size: Int) = TextView(this).apply {
        this.text = text; setTextColor(Color.rgb(237, 231, 241)); textSize = size.toFloat()
        setPadding(0, dp(8), 0, dp(8))
    }
    private fun button(parent: LinearLayout, label: String) = Button(this).apply {
        text = label; isAllCaps = false
        parent.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
}
