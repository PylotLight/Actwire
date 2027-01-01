package com.pylotlight.actwire

/** A rejected platform action is distinct from an accepted/unknown outcome.
 * Only a revalidated semantic navigation target may receive a single tap. */
internal object SemanticTapPolicy {
    fun permitted(explicitRejected: Boolean, sameSnapshot: Boolean, knownNavigation: Boolean,
                  freshRole: Boolean, oldBounds: ControlBounds?, newBounds: ControlBounds?,
                  clearPoint: Boolean, conflictingControl: Boolean): Boolean =
        explicitRejected && sameSnapshot && knownNavigation && freshRole &&
            oldBounds != null && oldBounds.isValid && oldBounds == newBounds &&
            clearPoint && !conflictingControl
    fun contains(bounds: ControlBounds, x: Int, y: Int) =
        x in bounds.left until bounds.right && y in bounds.top until bounds.bottom
}
