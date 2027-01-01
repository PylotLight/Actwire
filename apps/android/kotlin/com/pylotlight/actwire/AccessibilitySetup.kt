package com.pylotlight.actwire

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast

/** Android owns the grant. This helper only reads its status and opens public Settings screens. */
internal object AccessibilitySetup {
    const val SERVICE_NAME = "Actwire voice clicks"
    enum class State(val title: String) {
        OFF("Off"),
        PENDING("Enabled · waiting for Android connection"),
        CONNECTED("Connected"),
        UNKNOWN("Status unavailable")
    }

    fun state(context: Context): State {
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return State.UNKNOWN
        val component = ComponentName(context, ActwireAccessibilityService::class.java)
        val enabled = try {
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
                val info = it.resolveInfo?.serviceInfo ?: return@any false
                ComponentName.createRelative(info.packageName, info.name) == component
            }
        } catch (_: RuntimeException) { return State.UNKNOWN }
        return stateFor(enabled, ActwireAccessibilityService.current != null)
    }

    internal fun stateFor(enabled: Boolean, connected: Boolean): State = when {
        !enabled -> State.OFF
        connected -> State.CONNECTED
        else -> State.PENDING
    }

    fun openSettings(context: Context) = open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    fun openAppInfo(context: Context) = open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))

    private fun open(context: Context, intent: Intent): Boolean {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: RuntimeException) {
            Toast.makeText(context, "Open Android Settings manually and find $SERVICE_NAME.", Toast.LENGTH_LONG).show()
            false
        }
    }

    /** Activity-scoped listeners only: no background polling or tree access. */
    class Observer(private val context: Context, private val changed: () -> Unit) {
        private val manager = context.getSystemService(AccessibilityManager::class.java)
        private var attached = false
        private var services: Any? = null
        private val overall = AccessibilityManager.AccessibilityStateChangeListener { notifyChange() }
        private val connection: () -> Unit = { notifyChange() }

        private fun notifyChange() {
            context.mainExecutor.execute { if (attached) changed() }
        }
        fun start() {
            if (attached) return
            attached = true
            ActwireAccessibilityService.observeConnection(connection)
            manager?.addAccessibilityStateChangeListener(overall)
            if (Build.VERSION.SDK_INT >= 33 && manager != null)
                services = Api33.observe(manager, context, ::notifyChange)
            notifyChange()
        }
        fun stop() {
            if (!attached) return
            attached = false
            ActwireAccessibilityService.forgetConnection(connection)
            manager?.removeAccessibilityStateChangeListener(overall)
            val listener = services
            if (Build.VERSION.SDK_INT >= 33 && manager != null && listener != null)
                Api33.stop(manager, listener)
            services = null
        }
    }

    @android.annotation.TargetApi(33)
    private object Api33 {
        fun observe(manager: AccessibilityManager, context: Context, changed: () -> Unit): Any {
            val listener = AccessibilityManager.AccessibilityServicesStateChangeListener { changed() }
            manager.addAccessibilityServicesStateChangeListener(context.mainExecutor, listener)
            return listener
        }
        fun stop(manager: AccessibilityManager, listener: Any) {
            manager.removeAccessibilityServicesStateChangeListener(listener as AccessibilityManager.AccessibilityServicesStateChangeListener)
        }
    }
}
