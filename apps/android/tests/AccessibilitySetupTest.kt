package com.pylotlight.actwire

/** JVM smoke test for exact-service grant versus live-process connection. */
fun main() {
    check(AccessibilitySetup.stateFor(false, false) == AccessibilitySetup.State.OFF)
    check(AccessibilitySetup.stateFor(false, true) == AccessibilitySetup.State.OFF)
    check(AccessibilitySetup.stateFor(true, false) == AccessibilitySetup.State.PENDING)
    check(AccessibilitySetup.stateFor(true, true) == AccessibilitySetup.State.CONNECTED)
    println("Accessibility grant/connection state tests passed")
}
