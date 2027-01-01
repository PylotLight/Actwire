package com.pylotlight.actwire

fun main() {
    val policy = ArmedScreenPolicy
    check(policy.transition(false, false, false) == ArmedScreenPolicy.Transition.NONE)
    check(policy.transition(true, false, false) == ArmedScreenPolicy.Transition.SUSPEND)
    check(policy.transition(true, true, false) == ArmedScreenPolicy.Transition.NONE)
    check(policy.transition(true, true, true) == ArmedScreenPolicy.Transition.RESTORE_IDLE)
    check(policy.transition(true, false, true) == ArmedScreenPolicy.Transition.NONE)
    check(policy.transition(false, true, true) == ArmedScreenPolicy.Transition.NONE)
    println("Armed screen-off, locked wake, unlocked idle restoration and disabled-state tests passed")
}
