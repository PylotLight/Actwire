package com.pylotlight.actwire

/** Once armed, screen events affect visibility/capture only, never service
 * ownership. A wake event with a locked keyguard is still suspended. */
internal object ArmedScreenPolicy {
    enum class Transition { NONE, SUSPEND, RESTORE_IDLE }
    fun transition(armed: Boolean, suspended: Boolean, screenAccessible: Boolean): Transition = when {
        !armed -> Transition.NONE
        !screenAccessible && !suspended -> Transition.SUSPEND
        screenAccessible && suspended -> Transition.RESTORE_IDLE
        else -> Transition.NONE
    }
}
