package com.pylotlight.actwire

/** Thin adapter delegating container label joining to Blood (`actwire.core.combine_control_labels`). */
internal object ControlLabels {
    const val MAX_VISITS = 24
    const val MAX_DEPTH = 3
    const val MAX_PARTS = 3
    fun combine(parts: List<String>): String =
        if (parts.isEmpty()) "" else Native.callTx(3, parts.joinToString("\n"), 512)
}
