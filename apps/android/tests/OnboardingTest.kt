package com.pylotlight.actwire
fun main() {
    check(WalkthroughGate.shouldAutoShow(true, WalkthroughState.NEW))
    check(!WalkthroughGate.shouldAutoShow(false, WalkthroughState.NEW))
    for (state in listOf(WalkthroughState.OPENED, WalkthroughState.SKIPPED, WalkthroughState.COMPLETE))
        check(!WalkthroughGate.shouldAutoShow(true, state))
    check(WalkthroughGate.skip(WalkthroughState.NEW) == WalkthroughState.SKIPPED)
    check(WalkthroughGate.skip(WalkthroughState.COMPLETE) == WalkthroughState.COMPLETE)
    check(PracticeReceipt.verifiedLabel(0, "Next received") == "No completed test action yet")
    check(PracticeReceipt.verifiedLabel(1, "") == "No completed test action yet")
    check(PracticeReceipt.verifiedLabel(1, "Next received (#1)") == "Practice receipt · Next received (#1)")
    println("Onboarding first-run/skip/receipt tests passed")
}
