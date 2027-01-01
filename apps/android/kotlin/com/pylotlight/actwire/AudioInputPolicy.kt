package com.pylotlight.actwire

/** Fixed reason codes, never a recording, microphone name or device id in diagnostics. */
internal enum class InputInterruption(val message: String) {
    SILENCED("Android silenced the microphone. Tap to listen again."),
    ROUTE_CHANGED("Microphone changed. Tap to listen again.")
}

/** Session-local observed route identity. Unknown initial routing is not reported as a change.
 * Once known, a different known route or loss of that route invalidates pending speech. */
internal class InputContinuity {
    private var route: Int? = null
    private var blocked: InputInterruption? = null
    @Synchronized fun observe(id: Int?, silenced: Boolean?): InputInterruption? {
        blocked?.let { return it }
        if (silenced == true) blocked = InputInterruption.SILENCED
        else if (route != null && route != id) blocked = InputInterruption.ROUTE_CHANGED
        else if (id != null) route = id
        return blocked
    }
}

internal data class SpeechAssist(val noiseSuppression: Boolean, val echoCancellation: Boolean, val prefix: Boolean)

/** Optional explicit request marker, not a wake-word detector or speaker verification.
 * Preserve original dictation payload; only strip a leading, whole marker. */
internal object AudioInputPolicy {
    private val marker = Regex("^act(?:\\s+)?wire(?:[\\s,:.!?—–-]+)", RegexOption.IGNORE_CASE)
    fun command(text: String, requirePrefix: Boolean, isStop: Boolean): String? {
        val value = text.trim()
        if (value.isEmpty()) return null
        val match = marker.find(value)
        if (match != null) return value.substring(match.range.last + 1).trim().takeIf { it.isNotEmpty() }
        return value.takeIf { !requirePrefix || isStop }
    }
}

/** Aggregate diagnostics only, never samples or transcript. */
internal class CaptureCounters {
    val samples = java.util.concurrent.atomic.AtomicLong()
    val dropped = java.util.concurrent.atomic.AtomicLong()
    val finals = java.util.concurrent.atomic.AtomicLong()
    val prefixBlocked = java.util.concurrent.atomic.AtomicLong()
    val overflows = java.util.concurrent.atomic.AtomicLong()
    fun summary() = "Audio session • samples=${samples.get()} droppedFrames=${dropped.get()} finals=${finals.get()} markerBlocked=${prefixBlocked.get()} overflow=${overflows.get()}"
}
