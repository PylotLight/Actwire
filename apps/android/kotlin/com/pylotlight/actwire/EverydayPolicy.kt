package com.pylotlight.actwire

import java.util.Locale

/** Thin adapter delegating platform policy to Blood (`pkg/core/policy.blood`). */
internal object EverydayPolicy {
    fun blockedPackage(pkg: String): Boolean = Native.callBool(1, pkg)
    fun blockedTarget(label: String): Boolean = Native.callBool(2, label)
    fun sensitiveField(identity: String): Boolean = Native.callBool(3, identity)
    fun chatApp(pkg: String): Boolean = Native.callBool(4, pkg)
    fun controlRole(pkg: String, klass: String, viewId: String): Boolean =
        Native.callBool(5, pkg, "$klass\t$viewId")
    fun customComposer(pkg: String, identity: String): Boolean =
        Native.callBool(6, pkg, identity)
    fun normLabel(value: String) = value.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private fun words(label: String) = normLabel(label).split(separators).filter { it.isNotEmpty() }

    // Keep ties in display order. Never break a tie by launcher or tree order.
    fun <T> best(query: String, candidates: List<T>, label: (T) -> String): List<T> {
        val parts = words(query)
        val key = parts.joinToString("")
        if (key.isEmpty()) return emptyList()
        val matches = mutableListOf<T>()
        var highest = 1
        for (candidate in candidates) {
            val name = label(candidate)
            val tokens = words(name)
            val compact = tokens.joinToString("")
            val score = when {
                normLabel(name) == normLabel(query) -> 6
                compact == key -> 5
                key in tokens -> 4
                key.length < 3 -> 0
                compact.startsWith(key) -> 3
                tokens.any { it.startsWith(key) } -> 2
                compact.contains(key) -> 1
                else -> 0
            }
            if (score < highest) continue
            if (score > highest) matches.clear()
            highest = score
            matches.add(candidate)
        }
        return matches
    }

    fun option(text: String): String = Native.callTx(1, text, 1024)
    fun number(value: String): Int? = Native.callU32(2, value).takeIf { it > 0 }
    fun choiceNumber(spoken: String): Int? = Native.callU32(1, spoken).takeIf { it > 0 }
    fun pageCount(total: Int) = Native.pageCount(total)
    fun pageRange(total: Int, page: Int): IntRange? =
        if (total > 0 && page in 0 until pageCount(total)) (page * 10) until minOf(total, (page + 1) * 10) else null
}
