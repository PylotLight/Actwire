package com.pylotlight.actwire

import java.text.Normalizer
import java.util.Locale

/**
 * Bounded, locale-independent text/English pronunciation heuristics, not an ML
 * confidence estimate. Ranking never grants permission to perform an action;
 * the accessibility host checks the fresh entire snapshot and target policy.
 */
internal object SpokenMatch {
    private const val MAX_KEY = 160
    private val marks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private fun words(text: String): List<String> = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        .replace(marks, "").split(separators).filter { it.isNotEmpty() }
    private fun key(text: String) = words(text).joinToString("").takeIf { it.length in 1..MAX_KEY }.orEmpty()

    internal fun normalizedIdentity(text: String): String = key(text)

    // Use Android's Unicode tables, then send the whole eligible snapshot to
    // Blood. Empty or oversized keys retain their slot and receive zero.
    private fun normalized(text: String): String {
        val tokens = words(text)
        return if (tokens.sumOf { it.length } in 1..MAX_KEY) tokens.joinToString(" ") else ""
    }

    private fun <T> scores(query: String, candidates: List<T>, label: (T) -> String): Pair<Int, ByteArray>? {
        if (candidates.size !in 1..4096) return null
        val q = normalized(query)
        if (q.isEmpty()) return null
        val packet = StringBuilder(q.length + 1 + minOf(candidates.size * 24, 16384)).append(q).append('\n')
        for (item in candidates) {
            packet.append(normalized(label(item))).append('\n')
            if (packet.length > 131072) return null
        }
        val chars = CharArray(packet.length)
        packet.getChars(0, packet.length, chars, 0)
        val scores = ByteArray(candidates.size)
        val cutoff = Native.spoken(chars, scores)
        return if (cutoff in 1..101) cutoff to scores else null
    }

    internal fun score(query: String, label: String): Int =
        scores(query, listOf(label)) { it }?.second?.first()?.toInt()?.and(127) ?: 0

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
    fun <T> rank(query: String, candidates: List<T>, label: (T) -> String): Result<T> =
        CommandTiming.rank { rankCandidates(query, candidates, label) }

    private fun <T> rankCandidates(query: String, candidates: List<T>, label: (T) -> String): Result<T> {
        if (query.length > MAX_KEY) return Result(emptyList())
        val (cutoff, scores) = scores(query, candidates, label) ?: return Result(emptyList())
        if (cutoff == 101) {
            val winner = scores.indices.singleOrNull { scores[it] < 0 } ?: return Result(emptyList())
            val item = candidates[winner]
            return Result(listOf(item), item)
        }
        val indices = scores.indices.filter { scores[it].toInt() >= cutoff }
            .sortedByDescending { scores[it] }
        return Result(indices.map { candidates[it] })
    }
}
