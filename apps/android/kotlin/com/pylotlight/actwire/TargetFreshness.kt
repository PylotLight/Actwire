package com.pylotlight.actwire

/** Ephemeral native identity; no persisted IDs, contents or geometry. A UID
 * alone is insufficient: labels, role, actions, clipping and ancestry must
 * still match. On recycled views, the label and location must stay unchanged. */
internal data class TargetIdentity(
    val uniqueId: String, val ancestry: List<String>, val bounds: ControlBounds?,
    val actions: List<Int>, val checkable: Boolean, val selected: Boolean
)

internal object TargetFreshness {
    fun sameScope(before: Snapshot, after: Snapshot): Boolean =
        before.connection == after.connection && before.packageName == after.packageName &&
            before.windowId == after.windowId && before.fixtureToken == after.fixtureToken &&
            before.telegramForum == after.telegramForum && before.telegramUnreliable == after.telegramUnreliable

    fun sameTarget(before: Control, after: Control): Boolean {
        if (before == after) return true
        val a = before.identity ?: return false
        val b = after.identity ?: return false
        if (before.label != after.label || before.className != after.className || before.viewId != after.viewId ||
            before.navigation != after.navigation || before.traceableLabel != after.traceableLabel ||
            before.telegramBounds != after.telegramBounds || a != b || a.bounds?.isValid != true) return false
        // Without a native UID, require the same path plus a resource identifier
        // or verified title-only Telegram row semantics. The complete-scan
        // uniqueness guard below is mandatory. Geometry alone is never proof.
        val titleOnlyRow = before.traceableLabel && before.telegramBounds?.isValid == true
        return a.uniqueId.isNotBlank() ||
            (before.path == after.path && (before.viewId.isNotBlank() || titleOnlyRow))
    }

    fun rebind(before: Snapshot, after: Snapshot, original: Control): Control? {
        if (!sameScope(before, after) || before.controls.singleOrNull { it.id == original.id } != original) return null
        if (before == after) return after.controls.singleOrNull { it == original }
        // Relax only reliably observed navigation. An incomplete Telegram list,
        // generic/consequential target or ambiguous identity retains strict mode.
        if (before.telegramUnreliable || after.telegramUnreliable || original.navigation == NavigationKind.NONE ||
            original.identity == null) return null
        val candidate = after.controls.singleOrNull { sameTarget(original, it) } ?: return null
        if (original.identity.uniqueId.isNotBlank()) {
            if (before.controls.count { it.identity?.uniqueId == original.identity.uniqueId } != 1 ||
                after.controls.count { it.identity?.uniqueId == original.identity.uniqueId } != 1) return null
        } else {
            // Resource IDs can be shared by recycler rows. Identical titles
            // cannot safely be rebound after a changed snapshot without a UID.
            fun count(s: Snapshot) = s.controls.count { it.label == original.label &&
                (original.telegramBounds != null || (it.viewId == original.viewId && it.className == original.className)) }
            if (count(before) != 1 || count(after) != 1) return null
        }
        return candidate
    }

    /** All original number badges remain valid or the list is stale.
     * Additions are allowed, but every offered original identity must survive. */
    fun choicesCurrent(before: Snapshot, after: Snapshot, offered: List<Control> = before.controls): Boolean =
        sameScope(before, after) && offered.isNotEmpty() && offered.all { rebind(before, after, it) != null }
}
