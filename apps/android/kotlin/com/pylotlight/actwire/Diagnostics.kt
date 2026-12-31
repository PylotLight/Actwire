package com.pylotlight.actwire

import android.content.Context
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Private, newest first. Only pass fixed event descriptions and numeric metadata. */
internal object Diagnostics {
    private const val KEY = "events"
    private val clock = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private fun prefs(context: Context) = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)

    @Synchronized fun record(context: Context, event: String) {
        // Storage failures must never interrupt microphone shutdown or recovery.
        try {
            val store = prefs(context)
            val entry = LocalDateTime.now().format(clock) + "  " + event
            val history = prepend(entry, store.getString(KEY, "").orEmpty())
            store.edit().putString(KEY, history).apply()
        } catch (_: RuntimeException) { android.util.Log.w("Actwire", "Diagnostic storage unavailable") }
    }

    internal fun prepend(entry: String, history: String): String =
        (sequenceOf(entry.take(200)) + history.lineSequence().filter { it.isNotEmpty() }).take(150).joinToString("\n")

    @Synchronized fun read(context: Context): String =
        prefs(context).getString(KEY, "").orEmpty().ifEmpty { "No diagnostic events yet." }

    @Synchronized fun clear(context: Context) = prefs(context).edit().remove(KEY).apply()

    // Never persist raw exceptions, transcripts, labels, or result strings.
    fun failure(error: Throwable): String {
        val frame = error.stackTrace.firstOrNull { it.className.startsWith("com.pylotlight.actwire.") }
        val reason = when (val message = error.message) {
            "PCM stalled", "PCM read failed", "Mic unavailable", "Mic did not start", "No PCM capture buffer",
            "Local ASR cannot keep up", "Speech decision took too long", "Cannot reset ASR",
            "Cannot reset neural VAD", "Cannot read neural VAD probability", "Cannot initialize neural VAD", "Cannot initialize local ASR",
            "Cannot initialize local ASR runtime", "ASR returned no transcript packet",
            "ASR returned invalid word offset", "Bundled model checksum mismatch",
            "BloodASR model preparation failed", "BloodASR model open failed" -> message
            else -> error.javaClass.simpleName
        }
        return if (frame == null) reason else "$reason (${frame.fileName}:${frame.lineNumber})"
    }

    fun outcome(message: String): String? = when {
        message.startsWith("Android accepted") -> "Android accepted request"
        message.startsWith("Android rejected") -> "Android rejected request"
        message.startsWith("Android couldn't open") -> "App launch failed"
        message.startsWith("Screen changed") || message.startsWith("Choices changed") -> "Selection stale or expired"
        message.startsWith("No matching") -> "No match"
        message.startsWith("No eligible") -> "No eligible target"
        message.startsWith("No unique") -> "Ambiguous target"
        message.startsWith("Proposal expired") -> "Confirmation expired"
        message.startsWith("Device locked") -> "Locked or inaccessible"
        message.startsWith("Try open") -> "Unrecognized command"
        message.endsWith("Nothing typed.") -> "Text insertion blocked"
        message.endsWith("Nothing clicked.") -> "Click cancelled or blocked"
        message.endsWith("outcome unverified.") -> "Action outcome unknown"
        else -> null
    }
}
