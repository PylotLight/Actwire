package com.pylotlight.actwire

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
            val packet = Native.callTx(2, text, 1024)
            return when {
                packet == "stop" -> Stop
                packet == "back" -> Back
                packet.startsWith("type\t") -> Type(packet.substring(5))
                packet.startsWith("click\t") -> Click(packet.substring(6))
                else -> Unknown
            }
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

/** Delegated to Blood (`actwire.core.looks_compound`). */
internal fun looksCompound(text: String): Boolean = Native.callBool(10, text)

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
