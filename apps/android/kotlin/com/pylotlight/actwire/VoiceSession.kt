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
            val alias = Regex("^(?:select|choose|pick)\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
            if (alias != null) return Click("click " + alias.groupValues[1])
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

/** A malformed or unsupported compound must not fall back to literal/fuzzy clicks. */
internal fun looksCompound(text: String): Boolean {
    val normalized = text.trim().trimEnd('.', '!', '?')
    return normalized.contains(',') || normalized.contains(';') ||
        Regex("\\b(then|twice|times)\\b", RegexOption.IGNORE_CASE).containsMatchIn(normalized) ||
        Regex("\\b(click|tap|press)\\b", RegexOption.IGNORE_CASE).findAll(normalized).count() > 1
}

/** Receipt gate shared by the real Android main-thread queue and JVM tests.
 * A dispatch can be acknowledged once and cannot advance on a stale receipt. */
internal class SequenceReceipts(private val labels: List<String>) {
    enum class Observation { WAIT, ADVANCED, REJECT }
    var completed = 0
        private set
    private var before: FixtureState? = null
    private var expected: FixtureState? = null
    private var cancelled = false
    fun expect(state: FixtureState, label: String): Boolean {
        if (cancelled || expected != null || completed >= labels.size || labels[completed] != label) return false
        val next = state.action(label)
        if (next == state) return false
        before = state
        expected = next
        return true
    }
    fun observe(state: FixtureState): Observation {
        if (cancelled || expected == null) return Observation.REJECT
        if (state == expected) {
            before = null; expected = null; completed++
            return Observation.ADVANCED
        }
        return if (state == before) Observation.WAIT else Observation.REJECT
    }
    fun cancel() { cancelled = true; before = null; expected = null }
}

/** Decision latency and saturation are recoverable audio boundaries, not ASR
 * failures. Callers serialize queue operations with this gate under their lock. */
internal class SpeechBufferGate {
    enum class Mode { ACCEPTING, DECIDING, OVERFLOW, STOPPED }
    var mode = Mode.ACCEPTING
        private set
    var dropped = 0
        private set
    var generation = 0L
        private set
    fun accepting() = mode == Mode.ACCEPTING
    fun beginDecision(queued: Int): Boolean {
        if (!accepting()) return false
        mode = Mode.DECIDING
        generation++
        dropped = queued
        return true
    }
    fun overflow(queued: Int): Boolean {
        if (!accepting()) return false
        mode = Mode.OVERFLOW
        generation++
        dropped = queued + 1
        return true
    }
    fun discard(frames: Int = 1) {
        if (mode == Mode.DECIDING || mode == Mode.OVERFLOW) dropped = (dropped + frames).coerceAtMost(100000)
    }
    fun resume(): Int? {
        if (mode != Mode.DECIDING && mode != Mode.OVERFLOW) return null
        val count = dropped
        mode = Mode.ACCEPTING
        generation++
        dropped = 0
        return count
    }
    fun stop() { mode = Mode.STOPPED; generation++ }
}

/** Pending UI work may expire before it starts. A claimed dispatch cannot be
 * replayed or cancelled into a second action; the capture epoch still protects it. */
internal class DecisionTicket {
    private val state = java.util.concurrent.atomic.AtomicInteger(0)
    fun claim() = state.compareAndSet(0, 1)
    fun expire() = state.compareAndSet(0, 2)
}

/** After discarded audio, never treat the tail of a phrase as a command. */
internal class QuietRearm {
    private var remaining = 0
    val waiting: Boolean get() = remaining > 0
    fun requireSilence() { remaining = 12 }
    fun frame(probability: Int): Boolean {
        if (remaining == 0) return true
        remaining = if (probability < 350) remaining - 1 else 12
        return false
    }
}
