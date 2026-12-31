package com.pylotlight.actwire

/** One bounded in-memory receipt for our own focused text insertion. No
 * clipboard, history, diagnostics or disk; never undo if field/content/cursor
 * changed or the receipt expired. */
internal data class FieldIdentity(
    val connection: Long, val pkg: String, val window: Int, val viewId: String,
    val klass: String, val path: List<Int>, val unique: String, val fixtureToken: Long
)
internal data class TextUndo(
    val field: FieldIdentity, val before: String, val start: Int, val end: Int,
    val after: String, val cursor: Int, val expiresAt: Long
) {
    fun accepts(now: Long, actual: FieldIdentity, text: String, selectionStart: Int, selectionEnd: Int): Boolean =
        now < expiresAt && actual == field && (field.unique.isNotBlank() || field.viewId.isNotBlank()) &&
            text == after && selectionStart == cursor && selectionEnd == cursor
}
internal data class NavigationUndo(val before: Snapshot, val after: Snapshot, val expiresAt: Long) {
    fun accepts(now: Long, current: Snapshot?): Boolean =
        now < expiresAt && current == after && before.packageName == after.packageName && before != after
}
