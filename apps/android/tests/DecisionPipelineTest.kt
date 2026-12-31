package com.pylotlight.actwire
fun main() {
    check(LocalPlan.fromPacket("sequence\nclick next\nclick previous\nclick show status") ==
        LocalPlan.Sequence(listOf("click next", "click previous", "click show status")))
    check(LocalPlan.fromPacket("sequence\nclick next\nclick send") == LocalPlan.None)
    check(LocalPlan.fromPacket("number\t3") == LocalPlan.Number(3))
    check(LocalPlan.fromPacket("number\t31") == LocalPlan.None)
    check(LocalPlan.fromPacket("sequence\nclick next") == LocalPlan.None)
    check(looksCompound("Click next, click previous, click show status."))
    check(looksCompound("click next five times"))
    check(!looksCompound("click next"))
    check(VoiceCommand.parse("type click next, click previous") == VoiceCommand.Type("click next, click previous"))
    val queue = SequenceReceipts(listOf("Next", "Previous", "Show status"))
    var state = FixtureState()
    for (label in listOf("Next", "Previous", "Show status")) {
        check(queue.expect(state, label))
        check(!queue.expect(state, label)) // no duplicate dispatch while waiting
        check(queue.observe(state) == SequenceReceipts.Observation.WAIT)
        state = state.action(label)
        check(queue.observe(state) == SequenceReceipts.Observation.ADVANCED)
        check(queue.observe(state) == SequenceReceipts.Observation.REJECT) // receipt already consumed
    }
    check(queue.completed == 3 && state.step == 1 && state.receipts == 3 && state.last == "Status received")
    check(!queue.expect(state, "Next"))
    val repeat = SequenceReceipts(listOf("Next", "Next"))
    check(repeat.expect(state, "Next"))
    check(repeat.observe(state.action("Previous")) == SequenceReceipts.Observation.REJECT)
    repeat.cancel()
    check(repeat.observe(state.action("Next")) == SequenceReceipts.Observation.REJECT)
    check(!repeat.expect(state, "Next"))
    println("Compound plan, ordered receipt, duplicate and cancellation tests passed")
}
