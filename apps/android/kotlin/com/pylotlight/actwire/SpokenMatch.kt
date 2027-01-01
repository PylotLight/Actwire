package com.pylotlight.actwire

import java.text.Normalizer
import java.util.Locale

/**
 * Bounded, locale-independent text/English pronunciation heuristics, not an ML
 * confidence estimate. Ranking never grants permission to perform an action;
 * the accessibility host checks the fresh entire snapshot and target policy.
 */
internal object SpokenMatch {
    private const val MARGIN = 12
    private const val MAX_KEY = 160
    private val marks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private fun words(text: String): List<String> = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        .replace(marks, "").split(separators).filter { it.isNotEmpty() }
    private fun key(text: String) = words(text).joinToString("").takeIf { it.length in 1..MAX_KEY }.orEmpty()

    internal fun normalizedIdentity(text: String): String = key(text)

    // Retain vowels and consonant order instead of using a coarse Soundex code.
    // Equivalences are intentionally narrow; collisions still need a margin.
    private fun phonetic(key: String): String {
        if (key.length !in 5..MAX_KEY || key.any { it !in 'a'..'z' }) return ""
        return key.replace("ph", "f").replace("qu", "kw").replace("ck", "k")
            .replace(Regex("c(?=[eiy])"), "s").replace("c", "k")
            .replace("ee", "i").replace("y", "i")
    }

    private fun edits(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 2) return 3
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length)
                row[j] = minOf(row[j - 1] + 1, previous[j] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            previous = row
        }
        return previous[b.length]
    }

    internal fun score(query: String, label: String): Int {
        val q = key(query); val t = key(label)
        if (q.isEmpty() || t.isEmpty()) return 0
        if (q == t) return 100 // punctuation/case/emoji variants must tie
        if (q.length < 3) return 0
        val tokens = words(label)
        val p = phonetic(q)
        val distance = edits(q, t)
        if (p.isNotEmpty() && p == phonetic(t) && kotlin.math.abs(q.length - t.length) <= 2 && (distance <= 2 || minOf(q.length, t.length) >= 8 && distance == 3)) return 96
        if (minOf(q.length, t.length) >= 8 && distance == 1) return 93
        if (q in tokens || tokens.joinToString(" ").startsWith(words(query).joinToString(" ") + " ")) return 88
        if (minOf(q.length, t.length) >= 9 && distance == 2) return 76
        if (t.startsWith(q) || tokens.any { it.startsWith(q) }) return 68
        if (t.contains(q)) return 50
        return 0
    }

    data class Result<T>(val matches: List<T>, val direct: T? = null)
    internal enum class OpenRoute { APP, CONTROL, APP_CHOICES, CONTROL_CHOICES, NONE }
    /** The same routing used by final Open dispatch, including ambiguous
     * installed app identities and incomplete ordinary control matches. */
    fun openRoute(app: Boolean, appChoices: Int, control: Boolean, controlChoices: Int): OpenRoute = when {
        app -> OpenRoute.APP
        control -> OpenRoute.CONTROL
        appChoices > 0 -> OpenRoute.APP_CHOICES
        controlChoices > 0 -> OpenRoute.CONTROL_CHOICES
        else -> OpenRoute.NONE
    }
    fun <T> rank(query: String, candidates: List<T>, label: (T) -> String): Result<T> {
        if (query.length > MAX_KEY || key(query).isEmpty()) return Result(emptyList())
        val ranked = candidates.map { it to score(query, label(it)) }.filter { it.second > 0 }
            .sortedByDescending { it.second }
        val first = ranked.firstOrNull() ?: return Result(emptyList())
        val runner = ranked.getOrNull(1)?.second ?: 0
        // Full normalized identity is authoritative only if no other label
        // normalizes identically. Nonexact candidates need separation.
        val direct = if ((first.second == 100 && runner < 100) ||
            first.second >= 88 && first.second - runner >= MARGIN) first.first else null
        val shortlist = if (direct != null) listOf(direct) else ranked
            .filter { first.second - it.second < MARGIN }.map { it.first }
        return Result(shortlist, direct)
    }
}
