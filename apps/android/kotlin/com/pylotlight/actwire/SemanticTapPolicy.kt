package com.pylotlight.actwire

/** Thin adapter delegating fallback tap gating to Blood (`actwire.core.semantic_tap_permitted`). */
internal object SemanticTapPolicy {
    fun permitted(explicitRejected: Boolean, sameSnapshot: Boolean, knownNavigation: Boolean,
                  freshRole: Boolean, oldBounds: ControlBounds?, newBounds: ControlBounds?,
                  clearPoint: Boolean, conflictingControl: Boolean): Boolean {
        val flags =
            (if (explicitRejected) 1 else 0) or
            (if (sameSnapshot) 2 else 0) or
            (if (knownNavigation) 4 else 0) or
            (if (freshRole) 8 else 0) or
            (if (oldBounds != null) 16 else 0) or
            (if (newBounds != null) 32 else 0) or
            (if (clearPoint) 64 else 0) or
            (if (conflictingControl) 128 else 0)
        return Native.semanticTap(
            flags,
            oldBounds?.left ?: 0, oldBounds?.top ?: 0, oldBounds?.right ?: 0, oldBounds?.bottom ?: 0,
            newBounds?.left ?: 0, newBounds?.top ?: 0, newBounds?.right ?: 0, newBounds?.bottom ?: 0
        )
    }
    fun contains(bounds: ControlBounds, x: Int, y: Int): Boolean =
        Native.boundsContains(bounds.left, bounds.top, bounds.right, bounds.bottom, x, y)
}
