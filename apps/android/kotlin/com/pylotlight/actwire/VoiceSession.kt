package com.pylotlight.actwire

/** Same 512-sample/32 ms Silero boundary thresholds as the macOS host.
 * A long utterance is discarded until a full quiet boundary, never truncated. */
internal class Endpoint {
    enum class Event { IDLE, START, SPEECH, END, TOO_LONG, DRAIN }
    private var voiced = 0
    private var quiet = 0
    private var elapsed = 0
    private var speaking = false
    private var draining = false
    fun reset() { voiced = 0; quiet = 0; elapsed = 0; speaking = false; draining = false }
    fun frame(probability: Int): Event {
        require(probability in 0..1000)
        val voice = probability >= if (speaking || draining) 350 else 600
        if (draining) {
            quiet = if (voice) 0 else quiet + 1
            if (quiet >= 12) reset()
            return Event.DRAIN
        }
        if (!speaking) {
            voiced = if (voice) voiced + 1 else 0
            if (voiced < 2) return Event.IDLE
            speaking = true; elapsed = 2; quiet = 0
            return Event.START
        }
        elapsed++
        quiet = if (voice) 0 else quiet + 1
        if (elapsed >= 375) { draining = true; quiet = 0; return Event.TOO_LONG }
        return if (quiet >= 12) Event.END else Event.SPEECH
    }
}

/** Monotonic speech boundaries, consumed once per live session on the UI thread. */
internal class UtteranceGate {
    private var consumed = 0L
    fun accept(id: Long): Boolean {
        if (id <= consumed) return false
        consumed = id
        return true
    }
}

internal sealed interface VoiceCommand {
    data class Click(val text: String) : VoiceCommand
    data class Type(val payload: String) : VoiceCommand
    data object Stop : VoiceCommand
    data object Back : VoiceCommand
    data object Unknown : VoiceCommand
    companion object {
        fun parse(text: String): VoiceCommand {
            val trimmed = text.trim()
            val command = trimmed.trimEnd('.', '!', '?').lowercase(java.util.Locale.ROOT)
            if (command == "stop listening") return Stop
            if (command == "go back" || command == "back") return Back
            val m = Regex("^(?:type|say)\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
            if (m != null) {
                val payload = m.groupValues[1].trim()
                if (payload.length in 1..512 && payload.none { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() })
                    return Type(payload)
                return Unknown
            }
            return if (Regex("^(click|tap|press)\\s+.+$", RegexOption.IGNORE_CASE).matches(trimmed)) Click(trimmed) else Unknown
        }
    }
}

/** Pure insertion policy: respect selection and preserve all surrounding text. */
internal data class TextInsertion(val content: String, val cursor: Int)
internal fun insertText(existing: String, start: Int, end: Int, payload: String): TextInsertion? {
    if (existing.length > 8192 || payload.isBlank() || payload.length > 512 ||
        start !in 0..existing.length || end !in start..existing.length) return null
    val prefix = if (start == end && start > 0 && existing[start - 1].isLetterOrDigit() &&
        payload.first().isLetterOrDigit()) " " else ""
    return TextInsertion(existing.substring(0, start) + prefix + payload + existing.substring(end),
        start + prefix.length + payload.length)
}
