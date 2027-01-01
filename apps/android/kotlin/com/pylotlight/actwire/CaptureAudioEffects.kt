package com.pylotlight.actwire

import android.content.Context
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.media.audiofx.AcousticEchoCanceler

internal object SpeechAssistPreferences {
    private fun store(c: Context) = c.getSharedPreferences("actwire_speech_assist", Context.MODE_PRIVATE)
    fun get(c: Context) = SpeechAssist(
        store(c).getBoolean("noise", true),
        store(c).getBoolean("echo", false),
        store(c).getBoolean("prefix", false)
    )
    fun save(c: Context, v: SpeechAssist) {
        store(c).edit().putBoolean("noise", v.noiseSuppression)
            .putBoolean("echo", v.echoCancellation).putBoolean("prefix", v.prefix).apply()
    }
}

/** Effects are attached to exactly this AudioRecord session, without changing
 * system routing or touching other apps. Availability and actual enable state
 * are verified; the platform may still apply source-specific processing. */
internal class CaptureAudioEffects : AutoCloseable {
    private val effects = mutableListOf<AudioEffect>()
    enum class State { OFF, ENABLED, UNAVAILABLE, REJECTED }
    private fun attach(requested: Boolean, available: () -> Boolean, create: () -> AudioEffect?): State {
        if (!requested) return State.OFF
        return try {
            if (!available()) return State.UNAVAILABLE
            val e = create() ?: return State.UNAVAILABLE
            effects += e
            val accepted = e.enabled || e.setEnabled(true) == AudioEffect.SUCCESS
            if (accepted && e.enabled) State.ENABLED else State.REJECTED
        } catch (_: RuntimeException) { State.REJECTED }
    }
    fun configure(sessionId: Int, policy: SpeechAssist): String {
        val ns = attach(policy.noiseSuppression, NoiseSuppressor::isAvailable) { NoiseSuppressor.create(sessionId) }
        val aec = attach(policy.echoCancellation, AcousticEchoCanceler::isAvailable) { AcousticEchoCanceler.create(sessionId) }
        return "Input effects • noise=${ns.name} echo=${aec.name} marker=${if (policy.prefix) 1 else 0}"
    }
    override fun close() {
        effects.asReversed().forEach { try { it.release() } catch (_: RuntimeException) {} }
        effects.clear()
    }
}
