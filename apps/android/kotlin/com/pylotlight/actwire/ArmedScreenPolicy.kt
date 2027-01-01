package com.pylotlight.actwire

/** Thin adapter delegating screen-event policy to Blood (`actwire.core.armed_transition`). */
internal object ArmedScreenPolicy {
    enum class Transition { NONE, SUSPEND, RESTORE_IDLE }
    fun transition(armed: Boolean, suspended: Boolean, screenAccessible: Boolean): Transition =
        when (Native.armedTransition(armed, suspended, screenAccessible)) {
            1 -> Transition.SUSPEND
            2 -> Transition.RESTORE_IDLE
            else -> Transition.NONE
        }
}
