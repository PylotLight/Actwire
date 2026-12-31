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
        body.addView(label("Local English speech recognition. The preview never records. Tap the floating chip to see live words while speaking; no audio or transcript is saved or sent off-device. Optional accessibility clicks require a separate physical confirmation.", 15))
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
        button(body, "Open Android accessibility settings (optional)").setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        body.addView(label("To enable voice clicks, manually turn on Actwire voice clicks in Android Accessibility settings. Speech alone never clicks; use the Confirm button after checking the app and exact control. This POC excludes system and sensitive screens.", 14))
        start = button(body, "Enable floating control")
        start.setOnClickListener {
            if (!ready()) {
                Toast.makeText(this, "Grant both permissions first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                startForegroundService(Intent(this, CaptureService::class.java).setAction(CaptureService.ENABLE))
                Toast.makeText(this, "Tap the floating chip to start or stop listening", Toast.LENGTH_SHORT).show()
            } catch (e: RuntimeException) {
                Toast.makeText(this, "Android blocked service start", Toast.LENGTH_LONG).show()
            }
        }
        button(body, "Disable floating control / stop mic").setOnClickListener {
            stopService(Intent(this, CaptureService::class.java))
        }
        status = label("", 14)
        body.addView(status)
        body.addView(label("Tap the floating chip to start listening (maximum 30 seconds), tap again to stop. First use prepares the bundled offline model. The final transcript remains in the chip until the next session or disable. Say click, tap or press followed by an exact visible label to propose a click. The persistent notification can disable it. Locking your phone stops it. No service auto-starts on boot.", 14))
        setContentView(scroll)
    }
    override fun onResume() { super.onResume(); refresh() }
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
        status.text = "Microphone: ${word(audioGranted())}\nNotifications: ${word(notificationGranted())}\nFloating control: ${word(Settings.canDrawOverlays(this))}\nVoice clicks: ${if (ActwireAccessibilityService.current != null) "connected" else "off"}"
        permission.isEnabled = !audioGranted() || !notificationGranted()
        overlay.isEnabled = !Settings.canDrawOverlays(this)
        start.isEnabled = ready()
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
