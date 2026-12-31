package com.pylotlight.actwire

/** Pure lifecycle regression: duplicate enables, actionable failure retained, retry and stop. */
fun main() {
    val listener = ListenerStartupModel()
    check(listener.status.run == ListenerRun.OFF)
    check(listener.begin())
    check(!listener.begin())
    listener.stage(ListenerStage.WINDOW_CONTEXT)
    listener.failed(ListenerStage.WINDOW_CONTEXT, "UnsupportedOperationException")
    check(listener.status.line().contains("overlay window context"))
    check(listener.status.line().contains("UnsupportedOperationException"))
    listener.stopped()
    check(listener.status.run == ListenerRun.FAILED)
    check(listener.begin())
    listener.stage(ListenerStage.ATTACH)
    listener.enabled()
    check(!listener.begin())
    check(listener.status.line().contains("Enabled"))
    listener.stopped()
    check(listener.status.run == ListenerRun.OFF)
    listener.failed(ListenerStage.PERMISSIONS, "MicrophonePermissionOff")
    check(listener.status.line().contains("permission check"))
    listener.reset()
    check(listener.status.run == ListenerRun.OFF)
    println("Listener lifecycle and diagnostic tests passed")
}
