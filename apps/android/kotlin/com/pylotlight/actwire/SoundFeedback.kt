package com.pylotlight.actwire

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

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
    const val DEFAULT = CueManifest.DEFAULT
    const val OFF = CueManifest.OFF
    const val PACK_DEFAULT = CueManifest.PACK_DEFAULT
    private var cached: CueLibrary? = null
    fun library(c: Context): CueLibrary {
        cached?.let { return it }
        val loaded=try {
            val data=c.assets.open("actwire-sounds/catalog.json").bufferedReader().use { it.readText() }
            CueManifest.parse(data)
        } catch (_: Exception) { null }
        return (loaded ?: CueManifest.empty).also { cached=it }
    }
    fun title(c:Context,id:String) = library(c).byId[id]?.label ?: CueManifest.title(id)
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
    fun pack(c: Context): String {
        val packs=CueCatalog.library(c).packs
        return store(c).getString("pack",CueCatalog.DEFAULT)?.takeIf { it in packs }
            ?: CueCatalog.DEFAULT.takeIf { it in packs } ?: CueCatalog.OFF
    }
    fun volume(c: Context) = store(c).getInt("volume",30).coerceIn(0,100)
    fun override(c: Context,e: CueEvent) = store(c).getString("event.${e.id}",CueCatalog.PACK_DEFAULT)
        ?.takeIf { it == CueCatalog.OFF || it == CueCatalog.PACK_DEFAULT || it in CueCatalog.library(c).byId } ?: CueCatalog.PACK_DEFAULT
    fun setPack(c: Context,v: String) { if (v in CueCatalog.library(c).packs) store(c).edit().putString("pack",v).apply() }
    fun setVolume(c: Context,v: Int) { store(c).edit().putInt("volume",v.coerceIn(0,100)).apply() }
    fun setOverride(c: Context,e: CueEvent,v: String) {
        if (v == CueCatalog.OFF || v == CueCatalog.PACK_DEFAULT ||
            CueCatalog.library(c).byId[v]?.let { CuePickerPolicy.eligible(it,e) } == true)
            store(c).edit().putString("event.${e.id}",v).apply()
    }
    fun resetOverrides(c: Context) {
        val edit=store(c).edit(); CueEvent.entries.forEach { edit.remove("event.${it.id}") }; edit.apply()
    }
    fun resolved(c: Context,e: CueEvent) = CueCatalog.library(c).resolve(pack(c),e,override(c,e))
}

/** UI-thread ownership; two overlapping CaptureService instances must not
 * play cues while their old/new recording teardown overlaps. */
internal class CueReservations<T> {
    private val owners = mutableSetOf<T>()
    val active get() = owners.isNotEmpty()
    fun acquire(owner:T) { owners.add(owner) }
    fun release(owner:T) { owners.remove(owner) }
    fun allows(owner:T, duringDecision:Boolean) = !active ||
        (duringDecision && owners.size == 1 && owner in owners)
}

/** Process-local low-latency SoundPool; all methods called on the UI thread.
 * No audio focus, stream-volume writes, network, microphone, or file import. */
internal object CueAudio {
    private val main = Handler(Looper.getMainLooper())
    private var pool: SoundPool? = null
    private val samples = java.util.LinkedHashMap<String,Int>(32,.75f,true)
    private var protectedSamples: Set<String> = emptySet()
    private var activeSample: String? = null
    private var activePreview=false
    private val ready = mutableSetOf<Int>()
    private val failed = mutableSetOf<String>()
    private var activeStream = 0
    private var guardUntil = 0L
    private val reservations = CueReservations<Context>()
    private val reserved get() = reservations.active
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
                    if (!samples.containsValue(sample)) return@post
                    val failedId=if(status==0) null else samples.entries.firstOrNull { it.value==sample }?.key
                    if (status == 0) ready.add(sample)
                    else failedId?.let { failed.add(it) }
                    val id = previewWanted
                    val ctx = previewContext
                    if (id != null && ctx != null && samples[id] == sample) {
                        val reply = previewReply
                        previewWanted=null; previewContext=null; previewReply=null
                        reply?.invoke(status == 0 && playId(ctx,id,false,preview=true) > 0L)
                    }
                    if(failedId!=null) {
                        samples.remove(failedId)
                        try { pool?.unload(sample) } catch (_:RuntimeException) {}
                    }
                }
            }
            pool=p
            p
        } catch (_: RuntimeException) { null }
    }

    private fun duration(c:Context,id:String)=CueCatalog.library(c).byId[id]?.durationMs ?: 0L
    private fun trimCache() {
        while(samples.size>=CueCachePolicy.MAX_SAMPLES) {
            val current=activeSample?.takeIf { guardUntil>SystemClock.elapsedRealtime() }
            val victim=CueCachePolicy.evict(samples.keys.toList(),protectedSamples+listOfNotNull(previewWanted),current) ?: break
            val sample=samples.remove(victim) ?: break
            ready.remove(sample)
            try { pool?.unload(sample) } catch (_:RuntimeException) {}
        }
    }
    private fun load(c: Context,id: String): Int? {
        samples[id]?.let { return it }
        if (id in failed || duration(c,id)==0L) return null
        trimCache()
        if (samples.size>=CueCachePolicy.MAX_SAMPLES) return null
        val p=engine(c) ?: return null
        return try {
            val sample = c.assets.openFd("actwire-sounds/$id.ogg").use { p.load(it,1) }
            if (sample != 0) { samples[id]=sample; sample } else { failed.add(id); null }
        } catch (_: Exception) { failed.add(id); null }
    }
    fun prepare(c: Context) {
        protectedSamples=CueEvent.entries.mapNotNull { CuePreferences.resolved(c,it) }.toSet()
        protectedSamples.forEach { load(c,it) }
    }

    private fun audible(c: Context): Boolean = try {
        val mode=c.getSystemService(AudioManager::class.java)?.ringerMode
        val filter=c.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        CuePreferences.volume(c)>0 && mode==AudioManager.RINGER_MODE_NORMAL &&
            filter == NotificationManager.INTERRUPTION_FILTER_ALL
    } catch (_: RuntimeException) { false }

    private fun playId(c: Context,id: String,duringDecision: Boolean,preview:Boolean=false): Long {
        if (!audible(c) || !reservations.allows(c,duringDecision)) return 0
        val duration=CuePolicy.guardedDuration(duration(c,id),duringDecision)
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
                activeSample=id
                activePreview=preview
                duration
            }
        } catch (_: RuntimeException) { 0 }
    }

    fun play(c: Context,event: CueEvent,duringDecision: Boolean=false): Long =
        CuePreferences.resolved(c,event)?.let { playId(c,it,duringDecision) } ?: 0L

    /** Activation is the last permitted cue before mic/model start. Any
     * previous UI/preview tail also contributes to the pre-mic guard. */
    fun reserve(c: Context): Long {
        if (reserved) { reservations.acquire(c); return 0L }
        stopPlayback()
        val id=CuePreferences.resolved(c,CueEvent.LISTEN_START)
        if(id!=null && CuePolicy.activationAllowed(duration(c,id))) playId(c,id,false)
        reservations.acquire(c)
        return (guardUntil-SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    }
    fun release(owner: Context) { reservations.release(owner) }
    fun stopPlayback() {
        cancelPreview()
        if (activeStream != 0) {
            try { pool?.stop(activeStream) } catch (_: RuntimeException) {}
            if (guardUntil>SystemClock.elapsedRealtime())
                guardUntil=SystemClock.elapsedRealtime()+CuePolicy.TAIL_GUARD_MS
        }
        activeStream=0
        activeSample=null
        activePreview=false
    }
    fun stopPreview() {
        cancelPreview()
        if(activePreview) stopPlayback()
    }
    private fun cancelPreview() {
        val reply=previewReply
        previewWanted=null; previewReply=null; previewContext=null
        reply?.invoke(false)
    }
    fun preview(c: Context,id: String,reply: (Boolean)->Unit) {
        cancelPreview()
        if (reserved || !audible(c) || id !in CueCatalog.library(c).byId) { reply(false); return }
        val sample=load(c,id) ?: run { reply(false); return }
        if (sample in ready) { reply(playId(c,id,false,preview=true)>0); return }
        previewWanted=id; previewReply=reply; previewContext=c.applicationContext
        main.postDelayed({ if (previewReply === reply) cancelPreview() },2000L)
    }
    fun previewAllowed(c: Context) = !reserved && audible(c)
}
