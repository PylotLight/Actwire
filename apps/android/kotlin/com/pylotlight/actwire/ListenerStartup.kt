package com.pylotlight.actwire

/** In-memory, non-sensitive startup diagnostics. No speech or raw exception messages. */
internal enum class ListenerStage(val title: String, val hint: String) {
    REQUEST("service request", "Keep Actwire visible and try Enable again."),
    PERMISSIONS("permission check", "Check microphone, notification and floating-control permissions."),
    NOTIFICATION("notification setup", "Allow Actwire notifications and try again."),
    FOREGROUND("foreground microphone service", "Keep Actwire visible; Android may block microphone services from the background."),
    NATIVE("Blood audio engine", "Reopen Actwire and retry; if it persists, report this stage."),
    RECEIVER("screen-off safety receiver", "Reopen Actwire and retry; if it persists, report this stage."),
    DISPLAY("display context", "Keep the phone screen on and unlock it before trying again."),
    WINDOW_CONTEXT("overlay window context", "Keep Actwire visible and retry; if it persists, report this stage."),
    HUD("floating indicator", "Check floating-control access and retry. Report this stage if it persists."),
    ATTACH("overlay window attachment", "Check floating-control access and close any obstructing system dialog."),
    FIXTURE("command test display", "Return to the test page and try Listen again.")
}
internal enum class ListenerRun { OFF, STARTING, ENABLED, FAILED }
internal data class ListenerStatus(
    val run: ListenerRun = ListenerRun.OFF,
    val stage: ListenerStage = ListenerStage.REQUEST,
    val reason: String = ""
) {
    fun line(): String = when (run) {
        ListenerRun.OFF -> "Floating listener: Off"
        ListenerRun.STARTING -> "Floating listener: Starting · ${stage.title}"
        ListenerRun.ENABLED -> "Floating listener: Enabled · tap the chip to listen"
        ListenerRun.FAILED -> "Floating listener: Failed at ${stage.title} ($reason). ${stage.hint}"
    }
}

/** Pure transition model; duplicate enable requests do not start another service. */
internal class ListenerStartupModel {
    var status = ListenerStatus()
        private set
    fun begin(): Boolean {
        if (status.run == ListenerRun.STARTING || status.run == ListenerRun.ENABLED) return false
        status = ListenerStatus(ListenerRun.STARTING)
        return true
    }
    fun stage(stage: ListenerStage) { status = ListenerStatus(ListenerRun.STARTING, stage) }
    fun enabled() { status = ListenerStatus(ListenerRun.ENABLED, ListenerStage.ATTACH) }
    fun failed(stage: ListenerStage, reason: String) {
        // Only fixed platform categories or exception class names supplied by the caller.
        status = ListenerStatus(ListenerRun.FAILED, stage, reason)
    }
    fun stopped() {
        if (status.run != ListenerRun.FAILED) status = ListenerStatus()
    }
    fun reset() { status = ListenerStatus() }
}

/** Main-thread service/activity status with lifecycle-scoped observers, no background polling. */
internal object ListenerStartup {
    private val model = ListenerStartupModel()
    private val observers = mutableSetOf<() -> Unit>()
    val status get() = model.status
    fun observe(observer: () -> Unit) { observers.add(observer) }
    fun forget(observer: () -> Unit) { observers.remove(observer) }
    private fun changed() { observers.toList().forEach { it() } }
    fun phaseChanged() = changed()
    fun begin(): Boolean = model.begin().also { if (it) changed() }
    fun stage(stage: ListenerStage) { model.stage(stage); changed() }
    fun enabled() { model.enabled(); changed() }
    fun failed(stage: ListenerStage, reason: String) { model.failed(stage, reason); changed() }
    fun failed(stage: ListenerStage, error: Throwable) {
        val name = error.javaClass.simpleName.take(80).filter { it.isLetterOrDigit() || it == '_' }
        failed(stage, name.ifBlank { "PlatformFailure" })
    }
    fun stopped() { model.stopped(); changed() }
    fun reset() { model.reset(); changed() }
}
