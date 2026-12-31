package com.pylotlight.actwire

/** Verify actual fixture button-handler state and exact own-package label allowlist. */
fun main() {
    val ready = FixtureState()
    check(ready.receipt() == "Step 1 · Ready (#0)")
    val next = ready.action("Next")
    check(next.receipt() == "Step 2 · Next received (#1)")
    val previous = next.action("Previous")
    check(previous.receipt() == "Step 1 · Previous received (#2)")
    check(previous.action("Previous").receipt() == "Step 1 · Previous received (#3)")
    check(previous.action("Show status").receipt() == "Step 1 · Status received (#3)")
    check(previous.action("Grant permission") == previous)
    check(FixtureControls.label("com.pylotlight.actwire:id/command_test_next") == "Next")
    check(FixtureControls.label("com.pylotlight.actwire:id/command_test_previous") == "Previous")
    check(FixtureControls.label("com.pylotlight.actwire:id/command_test_status") == "Show status")
    check(FixtureControls.label("com.pylotlight.actwire:id/command_test_controls") == null)
    check(FixtureControls.label("com.pylotlight.actwire:id/confirm") == null)
    check(FixtureControls.label("com.other.app:id/command_test_next") == null)
    println("Fixture receipt and control-scope tests passed")
}
