package com.pylotlight.actwire

/** User-requested, bounded label derivation for actual clickable containers.
 * Child labels are never independent action targets; no guessing from pixels. */
internal object ControlLabels {
    const val MAX_VISITS = 24
    const val MAX_DEPTH = 3
    const val MAX_PARTS = 3
    fun combine(parts: List<String>): String {
        val unique = parts.map { it.trim() }.filter { it.isNotBlank() && it.length <= 80 &&
            !it.contains('\n') && !it.contains('\r') }.distinct()
        if (unique.isEmpty() || unique.size > MAX_PARTS) return ""
        val text = unique.joinToString(" · ")
        return text.takeIf { it.length <= 120 && it.toByteArray(Charsets.UTF_8).size <= 256 } ?: ""
    }
}
