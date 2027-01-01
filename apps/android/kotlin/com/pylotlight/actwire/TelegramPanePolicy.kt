package com.pylotlight.actwire

/** Telegram renders an overlaid topic pane above a collapsed chat rail.
 * Android can still expose full-width old DialogCells. Never synthesize rail
 * geometry or choose among same-title rows at different positions. */
internal object TelegramPanePolicy {
    enum class Kind { CHAT, TOPIC, OTHER }
    data class Row(val id: Int, val label: String, val kind: Kind, val bounds: ControlBounds?)
    data class Result(val ids: Set<Int>, val forum: Boolean, val unreliable: Boolean, val suppressed: Int)

    private fun overlap(a: ControlBounds, b: ControlBounds): Boolean =
        (minOf(a.right,b.right)-maxOf(a.left,b.left)) > minOf(a.width,b.width)/3 &&
            (minOf(a.bottom,b.bottom)-maxOf(a.top,b.top)) > minOf(a.height,b.height)/3

    fun filter(rows: List<Row>, topicEvidence: Boolean, window: ControlBounds): Result {
        val forum = topicEvidence || rows.any { it.kind == Kind.TOPIC }
        val rejected = mutableSetOf<Int>()
        val chat = rows.filter { it.kind == Kind.CHAT }
        val topics = rows.filter { it.kind == Kind.TOPIC }
        val visibleRows = if (forum) topics else chat
        var unreliable = forum && topics.isEmpty()
        if (forum) rejected.addAll(chat.map { it.id })

        for (r in visibleRows) {
            val b = r.bounds
            if (b == null || !b.isValid || b.left < window.left || b.top < window.top ||
                b.right > window.right || b.bottom > window.bottom) {
                rejected.add(r.id); unreliable = true; continue
            }
            if (forum && chat.any { c -> c.bounds?.let { old ->
                    overlap(old,b) && b.left <= old.left && b.right >= old.right
                } == true }) {
                // A topic rectangle spanning the same stale rail bounds is
                // not independently exposed; refuse rather than guess a clip.
                rejected.add(r.id); unreliable = true
            }
        }
        for (i in visibleRows.indices) for (j in i+1 until visibleRows.size) {
            val a = visibleRows[i]; val b = visibleRows[j]
            val sameTitle = SpokenMatch.normalizedIdentity(a.label) == SpokenMatch.normalizedIdentity(b.label)
            val crossing = a.bounds != null && b.bounds != null && overlap(a.bounds,b.bounds)
            if (sameTitle || crossing) {
                // Both rows are unreliable. A duplicate title is not proof they
                // are the same target (RecyclerView can expose stale labels).
                rejected.add(a.id); rejected.add(b.id); unreliable = true
            }
        }
        if (forum) {
            for (r in rows.filter { it.kind == Kind.OTHER }) {
                val b = r.bounds ?: continue
                // A generic control superimposed on actual topic rows must not
                // advertise itself across the active pane.
                if (topics.any { t -> t.bounds?.let { overlap(b,it) } == true }) {
                    rejected.add(r.id); unreliable = true
                }
            }
        }
        return Result(rows.filterNot { it.id in rejected }.map { it.id }.toSet(), forum, unreliable, rejected.size)
    }
}
