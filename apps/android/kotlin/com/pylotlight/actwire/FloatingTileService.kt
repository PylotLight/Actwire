package com.pylotlight.actwire

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.TextView
import android.widget.Toast

/** OS quick tile arms/disarms the service, never starts audio. */
class FloatingTileService : TileService() {
    private val observer: () -> Unit = { refresh() }

    override fun onStartListening() {
        super.onStartListening()
        ListenerStartup.observe(observer)
        refresh()
    }
    override fun onStopListening() {
        ListenerStartup.forget(observer)
        super.onStopListening()
    }
    override fun onDestroy() {
        ListenerStartup.forget(observer)
        super.onDestroy()
    }
    override fun onTileAdded() { super.onTileAdded(); refresh() }

    private fun refresh() {
        val tile = qsTile ?: return
        val service = CaptureService.current
        val enabled = service?.isEnabled() == true
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Actwire"
        val detail = when {
            enabled && service?.isSuspended() == true -> "Armed · locked"
            enabled -> "Floating control on"
            ListenerStartup.status.run == ListenerRun.STARTING -> "Starting…"
            else -> "Floating control off"
        }
        tile.contentDescription = "Actwire · $detail"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = detail
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    @Suppress("DEPRECATION")
    private fun toggle() {
        if (CaptureService.current?.isEnabled() == true || ListenerStartup.status.run == ListenerRun.STARTING) {
            if (!stopService(Intent(this, CaptureService::class.java))) ListenerStartup.reset()
            refresh()
            return
        }
        // A microphone-type FGS requires a visible Activity on modern Android.
        // Use a real foreground Activity, not a background start/permission bypass.
        val intent = Intent(this, TileEnableActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 91, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else startActivityAndCollapse(intent)
        } catch (_: RuntimeException) {
            Toast.makeText(this, "Open Actwire to enable floating control.", Toast.LENGTH_LONG).show()
        }
    }
}

/** Visible, non-exported bridge for an explicit tile tap. It exits once armed;
 * permission prompts are user-directed and never begin microphone capture. */
class TileEnableActivity : Activity() {
    private lateinit var status: TextView
    private var requested = false
    private val observer: () -> Unit = { renderStatus() }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requested = state?.getBoolean("requested") ?: false
        val (scroll, body) = RubyUi.page(this)
        RubyUi.add(body, RubyUi.text(this, "Actwire", 28, RubyUi.ink, true))
        status = RubyUi.text(this, "Enabling floating control…", 16, RubyUi.secondary)
        RubyUi.add(body, status, 16)
        val setup = RubyUi.button(this, "Open Actwire")
        RubyUi.add(body, setup, 16)
        setup.setOnClickListener { startActivity(Intent(this, MainActivity::class.java)); finish() }
        setContentView(scroll)
    }
    override fun onStart() { super.onStart(); ListenerStartup.observe(observer) }
    override fun onStop() { ListenerStartup.forget(observer); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) { outState.putBoolean("requested", requested); super.onSaveInstanceState(outState) }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || isFinishing) return
        if (CaptureService.current?.isEnabled() == true) { finish(); return }
        if (requested) { renderStatus(); return }
        requested = true
        if (!RequiredPermissions.ready(this)) {
            startActivity(Intent(this, PermissionsActivity::class.java))
            finish()
            return
        }
        if (!ListenerStartup.begin()) { renderStatus(); return }
        try { startForegroundService(Intent(this, CaptureService::class.java).setAction(CaptureService.ENABLE)) }
        catch (e: RuntimeException) { ListenerStartup.failed(ListenerStage.REQUEST, e) }
        renderStatus()
    }
    private fun renderStatus() {
        if (!::status.isInitialized || isFinishing) return
        if (CaptureService.current?.isEnabled() == true) { finish(); return }
        status.text = ListenerStartup.status.line().removePrefix("Floating listener: ")
    }
}
