package com.pylotlight.actwire

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView

internal object RequiredPermissions {
    fun audio(c: Context) = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    fun notification(c: Context) = Build.VERSION.SDK_INT < 33 ||
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun overlay(c: Context) = Settings.canDrawOverlays(c)
    fun count(c: Context) = listOf(audio(c), notification(c), overlay(c)).count { it }
    fun ready(c: Context) = count(c) == 3
}

/** Dedicated setup screen. The user still makes every actual permission
 * decision in Android's own UI; no grant is automated. */
class PermissionsActivity : Activity() {
    private lateinit var required: TextView
    private lateinit var micStatus: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var voiceStatus: TextView
    private lateinit var mic: Button
    private lateinit var overlay: Button
    private lateinit var voice: Button
    private lateinit var restricted: TextView
    private lateinit var appInfo: Button
    private var observer: AccessibilitySetup.Observer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (scroll, body) = RubyUi.page(this)
        val back = RubyUi.button(this, "‹  Back to settings")
        RubyUi.add(body, back, 8)
        back.setOnClickListener { finish() }
        RubyUi.add(body, RubyUi.text(this, "Permissions", 28, RubyUi.ink, true), 24)
        required = RubyUi.text(this, "", 14, RubyUi.secondary)
        RubyUi.add(body, required, 4)

        RubyUi.section(body, "Required for floating listening", 24)
        val card = RubyUi.card(this)
        RubyUi.add(card, RubyUi.text(this, "Microphone & notifications", 16, RubyUi.ink, true))
        micStatus = RubyUi.text(this, "", 13, RubyUi.secondary)
        RubyUi.add(card, micStatus, 4)
        mic = RubyUi.button(this, "Grant microphone / notifications", true)
        RubyUi.add(card, mic, 8)
        mic.setOnClickListener {
            val need = mutableListOf<String>()
            if (!RequiredPermissions.audio(this)) need.add(Manifest.permission.RECORD_AUDIO)
            if (!RequiredPermissions.notification(this)) need.add(Manifest.permission.POST_NOTIFICATIONS)
            if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 24) else refresh()
        }
        RubyUi.add(card, RubyUi.text(this, "Floating control", 16, RubyUi.ink, true), 16)
        overlayStatus = RubyUi.text(this, "", 13, RubyUi.secondary)
        RubyUi.add(card, overlayStatus, 4)
        overlay = RubyUi.button(this, "Grant floating-control permission", true)
        RubyUi.add(card, overlay, 8)
        overlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
        }
        RubyUi.add(body, card, 8)

        RubyUi.section(body, "Optional voice actions", 24)
        val accessibility = RubyUi.card(this)
        RubyUi.add(accessibility, RubyUi.text(this, "Accessibility", 16, RubyUi.ink, true))
        voiceStatus = RubyUi.text(this, "", 13, RubyUi.secondary)
        RubyUi.add(accessibility, voiceStatus, 4)
        voice = RubyUi.button(this, "Set up voice clicks", true)
        RubyUi.add(accessibility, voice, 8)
        voice.setOnClickListener { AccessibilitySetup.openSettings(this) }
        RubyUi.add(accessibility, RubyUi.text(this,
            "Enable “${AccessibilitySetup.SERVICE_NAME}” in Android Accessibility. Direct ordinary clicks; consequential actions still require confirmation.", 12, RubyUi.muted), 8)
        restricted = RubyUi.text(this, "If Android shows a restricted-settings notice, review Actwire’s App info. Only if Android offers it and you choose to allow it, return to Accessibility and enable the service manually.", 12, RubyUi.muted)
        RubyUi.add(accessibility, restricted, 8)
        appInfo = RubyUi.button(this, "App info (if Android blocks setup)")
        RubyUi.add(accessibility, appInfo, 8)
        appInfo.setOnClickListener { AccessibilitySetup.openAppInfo(this) }
        RubyUi.add(body, accessibility, 8)
        RubyUi.add(body, RubyUi.text(this, "Media attenuation uses Android's normal audio settings permission. No playback capture, music data or additional user-granted access.", 12, RubyUi.muted), 16)
        setContentView(scroll)
        refresh()
    }
    override fun onStart() {
        super.onStart()
        observer = AccessibilitySetup.Observer(this, ::refresh).also { it.start() }
    }
    override fun onResume() { super.onResume(); refresh() }
    override fun onStop() {
        observer?.stop(); observer = null
        super.onStop()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grants)
        refresh()
    }
    private fun refresh() {
        if (!::required.isInitialized) return
        val count = RequiredPermissions.count(this)
        required.text = "$count / 3 required permissions ready"
        required.setTextColor(if (count == 3) RubyUi.positive else RubyUi.warning)
        fun word(on: Boolean) = if (on) "On" else "Needed"
        val audio = RequiredPermissions.audio(this)
        val notifications = RequiredPermissions.notification(this)
        val over = RequiredPermissions.overlay(this)
        micStatus.text = "Microphone · ${word(audio)}     Notifications · ${word(notifications)}"
        micStatus.setTextColor(if (audio && notifications) RubyUi.positive else RubyUi.warning)
        overlayStatus.text = if (over) "On · ruby can appear over apps" else "Needed · allow display over apps"
        overlayStatus.setTextColor(if (over) RubyUi.positive else RubyUi.warning)
        mic.visibility = if (audio && notifications) View.GONE else View.VISIBLE
        overlay.visibility = if (over) View.GONE else View.VISIBLE
        val setup = AccessibilitySetup.state(this)
        voiceStatus.text = setup.title
        voiceStatus.setTextColor(if (setup == AccessibilitySetup.State.CONNECTED) RubyUi.positive else RubyUi.warning)
        voice.text = when (setup) {
            AccessibilitySetup.State.OFF -> "Set up voice clicks"
            AccessibilitySetup.State.PENDING -> "Review accessibility settings"
            AccessibilitySetup.State.CONNECTED -> "Manage voice clicks"
            AccessibilitySetup.State.UNKNOWN -> "Open accessibility settings"
        }
        val show = setup == AccessibilitySetup.State.OFF || setup == AccessibilitySetup.State.UNKNOWN
        restricted.visibility = if (show) View.VISIBLE else View.GONE
        appInfo.visibility = restricted.visibility
    }
}
