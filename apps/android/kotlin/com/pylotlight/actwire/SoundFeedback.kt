package com.pylotlight.actwire

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject

internal enum class CueEvent(val id: String, val title: String) {
    UI_TAP("ui_tap", "Touch"),
    MENU_OPEN("menu_open", "Open settings/menu"),
    ARM("arm", "Floating control enabled"),
    DISARM("disarm", "Floating control disabled"),
    LISTEN_START("listen_start", "Listening activation"),
    LISTEN_STOP("listen_stop", "Listening stopped"),
    CHOICE("choice", "Choices / review needed"),
    ACKNOWLEDGE("acknowledge", "Action request acknowledged"),
    ERROR("error", "Unavailable / error"),
    CANCEL("cancel", "Cancelled")
}

internal object CueCatalog {
    val ids = listOf("ui_click","detent","toggle_on","toggle_off","lock_latch","shutter","pop_bubble",
        "pop_in","pop_out","wood_tap","glass_tap","metal_tap","soft_thud","paper_slide","sub_drop",
        "micro_riser","bgrep_thock","tab_switch","whoosh","swish","zip","swipe","reverse_whoosh",
        "bgrep_motion","silk_cloth","whip_snap","deep_sub_pass","glass_sweep","single_drip",
        "finger_snap","clock_tick","power_up","power_down","alarm_beep","small_pop")
    fun title(id: String) = id.split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

    private val quiet = listOf("ui_click","paper_slide","toggle_on","toggle_off","pop_in","pop_out",
        "detent","glass_tap","soft_thud","small_pop")
    private val ruby = listOf("glass_tap","glass_sweep","power_up","power_down","toggle_on","pop_out",
        "single_drip","pop_bubble","soft_thud","reverse_whoosh")
    private val mechanical = listOf("wood_tap","tab_switch","lock_latch","toggle_off","toggle_on","toggle_off",
        "detent","bgrep_thock","metal_tap","pop_out")

    const val DEFAULT = "quiet"
    const val OFF = "off"
    const val PACK_DEFAULT = "pack"
    val packs = linkedMapOf(OFF to "Off", "quiet" to "Quiet minimal", "ruby" to "Ruby glass", "mechanical" to "Mechanical")
    fun resolve(pack: String, event: CueEvent, override: String): String? {
        if (pack == OFF || override == OFF) return null
        if (override in ids) return override
        val table = when (pack) { "ruby" -> ruby; "mechanical" -> mechanical; else -> quiet }
        return table[event.ordinal].takeIf { it in ids }
    }
}

/** Outcomes are acknowledgement/error categories, never a claim an arbitrary
 * app completed an action. Keep unknown progress/transcript text silent. */
internal object CuePolicy {
    fun outcome(message: String): CueEvent? = when {
        message.startsWith("Cancelled") || message.startsWith("Sequence cancelled") -> CueEvent.CANCEL
        message.startsWith("Android accepted") ||
            message.startsWith("Navigation tap dispatched.") ||
            message.startsWith("Sequence complete:") -> CueEvent.ACKNOWLEDGE
        message.startsWith("No accessibility match · scanning") || message.startsWith("Scanning screen") -> null
        message.endsWith("Nothing typed.") || message.endsWith("Nothing undone.") ||
            message.startsWith("No matching") || message.startsWith("No eligible") ||
            message.startsWith("Android rejected") || message.startsWith("Android couldn't") ||
            message.startsWith("Screen changed") || message.startsWith("Choices changed") ||
            message.startsWith("Proposal expired") || message.startsWith("Plan expired") ||
            message.startsWith("Screen OCR unavailable") || message.startsWith("Screen OCR timed out") ||
            message.startsWith("Speech recognition stopped") || message.startsWith("Audio capture stopped") ||
            message.startsWith("Device locked") || message.startsWith("Try saying") ||
            message.startsWith("Sequence stopped") -> CueEvent.ERROR
        message.startsWith("Media control unavailable") -> CueEvent.ERROR
        // Media keys were dispatched, not a verified playback change.
        message.endsWith("requested. Playback outcome not verified.") -> CueEvent.ACKNOWLEDGE
        else -> null
    }
    const val TAIL_GUARD_MS = 250L
    const val MAX_ACTIVATION_CLIP_MS = 500L
    const val MAX_DECISION_CLIP_MS = 1200L
    const val MAX_CLIP_MS = 3000L
    fun activationAllowed(durationMs: Long): Boolean = durationMs in 1..MAX_ACTIVATION_CLIP_MS
    fun guardedDuration(durationMs: Long, duringDecision: Boolean): Long =
        if (durationMs !in 1..MAX_CLIP_MS || (duringDecision && durationMs > MAX_DECISION_CLIP_MS)) 0L
        else durationMs + TAIL_GUARD_MS
}

internal object CuePreferences {
    private fun store(c: Context) = c.getSharedPreferences("actwire_sound_feedback", Context.MODE_PRIVATE)
    fun pack(c: Context) = store(c).getString("pack",CueCatalog.DEFAULT)?.takeIf { it in CueCatalog.packs } ?: CueCatalog.DEFAULT
    fun volume(c: Context) = store(c).getInt("volume",30).coerceIn(0,100)
    fun override(c: Context,e: CueEvent) = store(c).getString("event.${e.id}",CueCatalog.PACK_DEFAULT)
        ?.takeIf { it == CueCatalog.OFF || it == CueCatalog.PACK_DEFAULT || it in CueCatalog.ids } ?: CueCatalog.PACK_DEFAULT
    fun setPack(c: Context,v: String) { if (v in CueCatalog.packs) store(c).edit().putString("pack",v).apply() }
    fun setVolume(c: Context,v: Int) { store(c).edit().putInt("volume",v.coerceIn(0,100)).apply() }
    fun setOverride(c: Context,e: CueEvent,v: String) {
        if (v == CueCatalog.OFF || v == CueCatalog.PACK_DEFAULT || v in CueCatalog.ids)
            store(c).edit().putString("event.${e.id}",v).apply()
    }
    fun resetOverrides(c: Context) {
        val edit=store(c).edit(); CueEvent.entries.forEach { edit.remove("event.${it.id}") }; edit.apply()
    }
    fun resolved(c: Context,e: CueEvent) = CueCatalog.resolve(pack(c),e,override(c,e))
}

/** Process-local low-latency SoundPool; all methods called on the UI thread.
 * No audio focus, stream-volume writes, network, microphone, or file import. */
internal object CueAudio {
    private val main = Handler(Looper.getMainLooper())
    private var pool: SoundPool? = null
    private val samples = mutableMapOf<String,Int>()
    private val ready = mutableSetOf<Int>()
    private val failed = mutableSetOf<String>()
    private var durations: Map<String,Long>? = null
    private var activeStream = 0
    private var guardUntil = 0L
    private var reserved = false
    private var previewWanted: String? = null
    private var previewReply: ((Boolean)->Unit)? = null
    private var previewContext: Context? = null

    private fun engine(c: Context): SoundPool? {
        pool?.let { return it }
        return try {
            val p = SoundPool.Builder().setMaxStreams(1)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
            p.setOnLoadCompleteListener { _,sample,status ->
                main.post {
                    if (status == 0) ready.add(sample)
                    else samples.entries.firstOrNull { it.value==sample }?.key?.let { failed.add(it) }
                    val id = previewWanted
                    val ctx = previewContext
                    if (id != null && ctx != null && samples[id] == sample) {
                        val reply = previewReply
                        previewWanted=null; previewContext=null; previewReply=null
                        reply?.invoke(status == 0 && playId(ctx,id,false) > 0L)
                    }
                }
            }
            pool=p
            p
        } catch (_: RuntimeException) { null }
    }

    private fun catalog(c: Context): Map<String,Long> {
        durations?.let { return it }
        val map = try {
            val root = JSONObject(c.assets.open("actwire-sounds/catalog.json").bufferedReader().use { it.readText() })
            val values = root.getJSONArray("clips")
            (0 until values.length()).mapNotNull { index ->
                val clip=values.getJSONObject(index)
                val id=clip.getString("id")
                val duration=clip.getLong("duration_ms")
                if (id in CueCatalog.ids && clip.getString("file")=="$id.ogg" && duration in 1..CuePolicy.MAX_CLIP_MS) id to duration else null
            }.toMap()
        } catch (_: Exception) { emptyMap() }
        durations=map
        return map
    }
    private fun load(c: Context,id: String): Int? {
        samples[id]?.let { return it }
        if (id in failed || catalog(c)[id] == null) return null
        val p=engine(c) ?: return null
        return try {
            val sample = c.assets.openFd("actwire-sounds/$id.ogg").use { p.load(it,1) }
            if (sample != 0) { samples[id]=sample; sample } else { failed.add(id); null }
        } catch (_: Exception) { failed.add(id); null }
    }
    fun prepare(c: Context) {
        CueEvent.entries.mapNotNull { CuePreferences.resolved(c,it) }.distinct().forEach { load(c,it) }
    }

    private fun audible(c: Context): Boolean = try {
        val mode=c.getSystemService(AudioManager::class.java)?.ringerMode
        val filter=c.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        CuePreferences.volume(c)>0 && mode==AudioManager.RINGER_MODE_NORMAL &&
            filter == NotificationManager.INTERRUPTION_FILTER_ALL
    } catch (_: RuntimeException) { false }

    private fun playId(c: Context,id: String,duringDecision: Boolean): Long {
        if (!audible(c) || (reserved && !duringDecision)) return 0
        val duration=CuePolicy.guardedDuration(catalog(c)[id] ?: 0,duringDecision)
        if (duration == 0L) return 0
        val sample=load(c,id) ?: return 0
        if (sample !in ready) return 0
        val p=pool ?: return 0
        return try {
            if (activeStream != 0) p.stop(activeStream)
            val v=CuePreferences.volume(c)/100f
            activeStream=p.play(sample,v,v,1,0,1f)
            if (activeStream==0) 0L else {
                guardUntil=SystemClock.elapsedRealtime()+duration
                duration
            }
        } catch (_: RuntimeException) { 0 }
    }

    fun play(c: Context,event: CueEvent,duringDecision: Boolean=false): Long =
        CuePreferences.resolved(c,event)?.let { playId(c,it,duringDecision) } ?: 0L

    /** Activation is the last permitted cue before mic/model start. Any
     * previous UI/preview tail also contributes to the pre-mic guard. */
    fun reserve(c: Context): Long {
        if (reserved) return 0L
        stopPlayback()
        val id=CuePreferences.resolved(c,CueEvent.LISTEN_START)
        if(id!=null && CuePolicy.activationAllowed(catalog(c)[id] ?: 0)) playId(c,id,false)
        reserved=true
        return (guardUntil-SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    }
    fun release() { reserved=false }
    fun stopPlayback() {
        cancelPreview()
        if (activeStream != 0) {
            try { pool?.stop(activeStream) } catch (_: RuntimeException) {}
            if (guardUntil>SystemClock.elapsedRealtime())
                guardUntil=SystemClock.elapsedRealtime()+CuePolicy.TAIL_GUARD_MS
        }
        activeStream=0
    }
    private fun cancelPreview() {
        val reply=previewReply
        previewWanted=null; previewReply=null; previewContext=null
        reply?.invoke(false)
    }
    fun preview(c: Context,id: String,reply: (Boolean)->Unit) {
        cancelPreview()
        if (reserved || !audible(c) || id !in CueCatalog.ids) { reply(false); return }
        val sample=load(c,id) ?: run { reply(false); return }
        if (sample in ready) { reply(playId(c,id,false)>0); return }
        previewWanted=id; previewReply=reply; previewContext=c.applicationContext
        main.postDelayed({ if (previewReply === reply) cancelPreview() },2000L)
    }
    fun previewAllowed(c: Context) = !reserved && audible(c)
}
