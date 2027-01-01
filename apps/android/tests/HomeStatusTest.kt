package com.pylotlight.actwire

fun main() {
    val off = ListenerStatus()
    check(homeStatus(off, false, false, Native.IDLE).action == "Review permissions")
    check(homeStatus(off, true, false, Native.IDLE).action == "Show floating ruby")
    check(!homeStatus(ListenerStatus(ListenerRun.STARTING), true, false, Native.IDLE).actionable)
    val failed = ListenerStatus(ListenerRun.FAILED, ListenerStage.ATTACH, "Denied")
    check(homeStatus(failed, false, false, Native.IDLE).detail.contains("Denied"))
    check(homeStatus(failed, true, false, Native.IDLE).action == "Try again")
    val enabled = ListenerStatus(ListenerRun.ENABLED)
    fun phase(value: Int) = homeStatus(enabled, true, false, value)
    check(phase(Native.IDLE).action == "Start listening")
    check(phase(Native.REQUESTING).action == "Cancel")
    check(phase(Native.LISTENING).action == "Stop listening")
    check(!phase(Native.PROCESSING).actionable)
    check(phase(Native.FAILED).action == "Retry listening")
    check(!homeStatus(enabled, true, true, Native.LISTENING).actionable)
    println("Home listener status and microphone controls passed")
}
