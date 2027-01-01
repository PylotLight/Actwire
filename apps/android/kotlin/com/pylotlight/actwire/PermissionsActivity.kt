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
    val total get() = if (Build.VERSION.SDK_INT >= 33) 3 else 2
    fun count(c: Context) = listOf(audio(c), Build.VERSION.SDK_INT >= 33 && notification(c), overlay(c)).count { it }
    fun ready(c: Context) = count(c) == total
    fun canPractice(c: Context) = ready(c) && AccessibilitySetup.state(c) == AccessibilitySetup.State.CONNECTED
}

/** Shared by first run and Settings. Only explicit taps launch Android permission UI. */
internal class PermissionChecklist(private val activity: Activity, body: android.widget.LinearLayout) {
    private val summary = RubyUi.text(activity, "", 14, RubyUi.secondary, true)
    private val required = RubyUi.card(activity)
    private class Row(
        val name: String, val title: TextView, val detail: TextView, val button: Button,
        val permission: String?, val granted: (Context) -> Boolean
    )
    private val rows = mutableListOf<Row>()
    private val voiceStatus = RubyUi.text(activity, "", 14, RubyUi.secondary)
    private val voice = RubyUi.button(activity, "")
    private val help = RubyUi.quiet(activity, "Android blocked setup?")
    private val requests = activity.getSharedPreferences("permission_requests", Context.MODE_PRIVATE)

    init {
        RubyUi.add(body, summary, 12)
        RubyUi.add(body, required, 12)
        row("Microphone", "Listen only when you start a session.", Manifest.permission.RECORD_AUDIO, RequiredPermissions::audio)
        if (Build.VERSION.SDK_INT >= 33)
            row("Notifications", "Keep a stop control in your notifications.", Manifest.permission.POST_NOTIFICATIONS, RequiredPermissions::notification)
        val overlay = row("Display over other apps", "Choose Actwire in Android settings and allow the floating ruby.", null, RequiredPermissions::overlay)
        overlay.text = "Open display settings"
        overlay.setOnClickListener {
            try {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + activity.packageName)))
            } catch (_: RuntimeException) {
                android.widget.Toast.makeText(activity, "In Settings, open Special app access and choose Display over other apps.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        RubyUi.section(body, "Voice actions · optional", 20)
        val optional = RubyUi.card(activity)
        RubyUi.add(optional, voiceStatus)
        RubyUi.add(optional, voice, 12)
        voice.setOnClickListener { AccessibilitySetup.openSettings(activity) }
        RubyUi.add(optional, help, 4)
        help.setOnClickListener {
            android.app.AlertDialog.Builder(activity)
                .setTitle("Restricted settings")
                .setMessage("Review Actwire’s App info. If Android offers the option and you choose to allow it, return to Accessibility and enable Actwire voice clicks.")
                .setPositiveButton("Open App info") { _, _ -> AccessibilitySetup.openAppInfo(activity) }
                .setNegativeButton("Cancel", null).show()
        }
        RubyUi.add(body, optional, 8)
    }

    private fun row(name: String, reason: String, permission: String?, granted: (Context) -> Boolean): Button {
        val title = RubyUi.text(activity, name, 16, RubyUi.ink, true)
        RubyUi.add(required, title, if (rows.isEmpty()) 0 else 16)
        val detail = RubyUi.text(activity, reason, 14, RubyUi.secondary)
        RubyUi.add(required, detail, 4)
        val button = RubyUi.button(activity, "")
        RubyUi.add(required, button, 8)
        rows.add(Row(name, title, detail, button, permission, granted))
        return button
    }

    fun refresh() {
        val grants = rows.map { it.granted(activity) }
        val count = grants.count { it }
        val ready = count == rows.size
        summary.text = if (ready) "All required permissions granted" else "$count of ${rows.size} required permissions granted"
        summary.setTextColor(if (ready) RubyUi.positive else RubyUi.secondary)
        rows.forEachIndexed { index, row ->
            val granted = grants[index]
            row.title.text = if (granted) "${row.name} · Granted" else row.name
            row.title.setTextColor(if (granted) RubyUi.positive else RubyUi.ink)
            row.button.visibility = if (granted) View.GONE else View.VISIBLE
            row.detail.visibility = row.button.visibility
            if (granted) return@forEachIndexed
            RubyUi.styleButton(row.button, index == grants.indexOf(false))
            val permission = row.permission ?: return@forEachIndexed
            val blocked = requests.getBoolean(permission, false) && !activity.shouldShowRequestPermissionRationale(permission)
            row.button.text = if (blocked) "Manage ${row.name.lowercase()} in App info" else "Allow ${row.name.lowercase()}"
            row.button.setOnClickListener {
                if (blocked) AccessibilitySetup.openAppInfo(activity)
                else {
                    requests.edit().putBoolean(permission, true).apply()
                    activity.requestPermissions(arrayOf(permission), 24)
                }
            }
        }
        val state = AccessibilitySetup.state(activity)
        val connected = state == AccessibilitySetup.State.CONNECTED
        voiceStatus.text = if (connected) "Connected · Actwire can read and use on-screen controls."
            else "${state.title} · To let Actwire read and use on-screen controls, turn on “${AccessibilitySetup.SERVICE_NAME}” in Accessibility. You can listen without this."
        voiceStatus.setTextColor(if (connected) RubyUi.positive else RubyUi.secondary)
        voice.text = if (connected) "Manage voice actions" else "Open Accessibility"
        help.visibility = if (connected) View.GONE else View.VISIBLE
    }
}

class PermissionsActivity : Activity() {
    private lateinit var checklist: PermissionChecklist
    private val observer by lazy { AccessibilitySetup.Observer(this) { checklist.refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (scroll, body) = RubyUi.page(this)
        val header = RubyUi.row(this)
        header.addView(RubyUi.heading(this, "Permissions", 24), RubyUi.weighted())
        header.addView(RubyUi.quiet(this, "Done").apply { setOnClickListener { finish() } })
        RubyUi.add(body, header)
        checklist = PermissionChecklist(this, body)
        setContentView(scroll)
    }
    override fun onStart() { super.onStart(); observer.start() }
    override fun onResume() { super.onResume(); checklist.refresh() }
    override fun onStop() { observer.stop(); super.onStop() }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grants)
        checklist.refresh()
    }
}
