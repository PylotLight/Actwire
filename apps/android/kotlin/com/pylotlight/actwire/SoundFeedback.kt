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
internal enum class CuePreviewStatus {
    PLAYED, PLAYED_MEDIA_MUTED, LISTENING, VOLUME_ZERO, MISSING_CLIP, LOAD_FAILED, AUDIO_ERROR, TIMEOUT, CANCELLED
}

internal object CuePolicy {
    fun outcome(message: String): CueEvent? = when {
        message.startsWith("Cancelled") || message.startsWith("Sequence cancelled") ||
            message.startsWith("Plan cancelled") -> CueEvent.CANCEL
        message.startsWith("Android accepted") ||
            message.startsWith("Navigation tap dispatched.") ||
            message.startsWith("Sequence complete:") ||
            message.startsWith("Plan complete:") ||
            message.startsWith("Playback started.") ||
            message.startsWith("Playback paused.") ||
            message.startsWith("Starting navigation") ||
            message.startsWith("Tapped Home in Maps.") ||
            message.endsWith("button clicked.") ||
            message.endsWith("button tapped.") ||
            message.startsWith("Returned to previous") ||
            message.startsWith("Actwire insertion undone.") -> CueEvent.ACKNOWLEDGE
        message.startsWith("No accessibility match · scanning") || message.startsWith("Scanning screen") ||
            message.startsWith("Step ") || message.startsWith("Running ") -> null
        message.endsWith("Nothing typed.") || message.endsWith("Nothing undone.") ||
            message.startsWith("No matching") || message.startsWith("No eligible") ||
            message.startsWith("No unique") || message.startsWith("No installed") ||
            message.startsWith("No active player") || message.startsWith("No such control") ||
            message.startsWith("No Telegram rows") || message.startsWith("No recent verified") ||
            message.startsWith("No verified recent") ||
            message.startsWith("Android rejected") || message.startsWith("Android couldn't") ||
            message.startsWith("Android action unavailable") ||
            message.startsWith("Screen changed") || message.startsWith("Choices changed") ||
            message.startsWith("Screen unavailable") || message.startsWith("Protected screen") ||
            message.startsWith("Destination unavailable") || message.startsWith("Protected destination") ||
            message.startsWith("Proposal expired") || message.startsWith("Plan expired") ||
            message.startsWith("Plan stopped") || message.startsWith("Plan unavailable") ||
            message.startsWith("Visual target changed") || message.startsWith("Visual target is covered") ||
            message.startsWith("Visual choice expired") || message.startsWith("Click request failed") ||
            message.startsWith("Screen OCR unavailable") || message.startsWith("Screen OCR timed out") ||
            message.startsWith("Speech recognition stopped") || message.startsWith("Audio capture stopped") ||
            message.startsWith("Device locked") || message.startsWith("Try saying") ||
            message.startsWith("Sequence stopped") || message.contains("No active player confirmed") ||
            message.contains("Playback still active.") ||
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
    /** Explicit audition ignores ringer Vibrate/Silent/DND (played via USAGE_MEDIA),
     * while still refusing playback during active mic reservation or 0% cue volume. */
    fun previewBlock(reserved: Boolean, volume: Int, knownClip: Boolean): CuePreviewStatus? = when {
        reserved -> CuePreviewStatus.LISTENING
        volume <= 0 -> CuePreviewStatus.VOLUME_ZERO
        !knownClip -> CuePreviewStatus.MISSING_CLIP
        else -> null
    }
    fun previewMessage(status: CuePreviewStatus, label: String): String = when (status) {
        CuePreviewStatus.PLAYED -> "Preview dispatched · $label"
        CuePreviewStatus.PLAYED_MEDIA_MUTED -> "Preview dispatched · $label (media volume is 0)"
        CuePreviewStatus.LISTENING -> "Preview unavailable · stop listening first."
        CuePreviewStatus.VOLUME_ZERO -> "Preview unavailable · turn up cue volume."
        CuePreviewStatus.MISSING_CLIP -> "Preview unavailable · sound clip missing."
        CuePreviewStatus.LOAD_FAILED -> "Preview unavailable · could not load sound."
        CuePreviewStatus.AUDIO_ERROR -> "Preview unavailable · audio playback failed."
        CuePreviewStatus.TIMEOUT -> "Preview timed out · try again."
        CuePreviewStatus.CANCELLED -> "Preview cancelled."
    }
}

internal object CuePreferences {
    const val DEFAULT_VOLUME = 65
    private fun store(c: Context) = c.getSharedPreferences("actwire_sound_feedback", Context.MODE_PRIVATE)
    fun pack(c: Context): String {
        val packs=CueCatalog.library(c).packs
        return store(c).getString("pack",CueCatalog.DEFAULT)?.takeIf { it in packs }
            ?: CueCatalog.DEFAULT.takeIf { it in packs } ?: CueCatalog.OFF
    }
    fun volume(c: Context) = store(c).getInt("volume",DEFAULT_VOLUME).coerceIn(0,100)
    fun playInSilent(c: Context) = store(c).getBoolean("play_in_silent",true)
    fun setPlayInSilent(c: Context,v: Boolean) { store(c).edit().putBoolean("play_in_silent",v).apply() }
    fun playWhileListening(c: Context) = store(c).getBoolean("play_while_listening",true)
    fun setPlayWhileListening(c: Context,v: Boolean) { store(c).edit().putBoolean("play_while_listening",v).apply() }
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
    private const val PREVIEW_MAX_SAMPLES = 8
    private var pool: SoundPool? = null
    private var previewPool: SoundPool? = null
    private val samples = java.util.LinkedHashMap<String,Int>(32,.75f,true)
    private val previewSamples = java.util.LinkedHashMap<String,Int>(12,.75f,true)
    private var protectedSamples: Set<String> = emptySet()
    private var activeSample: String? = null
    private var activePreviewSample: String? = null
    private var activePreview=false
    private val ready = mutableSetOf<Int>()
    private val previewReady = mutableSetOf<Int>()
    private val failed = mutableSetOf<String>()
    private val previewFailed = mutableSetOf<String>()
    private var activeStream = 0
    private var activePreviewStream = 0
    private var guardUntil = 0L
    private val reservations = CueReservations<Context>()
    private val reserved get() = reservations.active
    private var previewWanted: String? = null
    private var previewReply: ((CuePreviewStatus)->Unit)? = null
    private var previewContext: Context? = null
    private var pendingLiveId: String? = null
    private var pendingLiveContext: Context? = null

    private fun engine(c: Context): SoundPool? {
        pool?.let { return it }
        return try {
            // Use USAGE_MEDIA when playInSilent is enabled (default) so cues share
            // Android's media volume stream (same as music playback) and remain
            // audible on phones kept in Vibrate/Silent/DND.
            val usage = if (CuePreferences.playInSilent(c)) AudioAttributes.USAGE_MEDIA
                else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
            val p = SoundPool.Builder().setMaxStreams(2)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
            p.setOnLoadCompleteListener { _,sample,status ->
                main.post {
                    if (!samples.containsValue(sample)) return@post
                    val failedId=if(status==0) null else samples.entries.firstOrNull { it.value==sample }?.key
                    if (status == 0) ready.add(sample)
                    else failedId?.let { failed.add(it) }
                    val wanted = pendingLiveId
                    val wantedCtx = pendingLiveContext
                    if (wanted != null && wantedCtx != null && samples[wanted] == sample) {
                        pendingLiveId = null; pendingLiveContext = null
                        if (status == 0 && (CuePreferences.playWhileListening(wantedCtx) || !reserved))
                            playId(wantedCtx, wanted, duringDecision = false)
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

    /** Rebuild live SoundPool when audio routing preference (play in Vibrate/Silent) changes. */
    fun resetEngine(c: Context) {
        stopPlayback()
        pendingLiveId = null; pendingLiveContext = null
        try { pool?.release() } catch (_: RuntimeException) {}
        pool = null
        samples.clear()
        ready.clear()
        failed.clear()
        prepare(c)
    }

    private fun previewEngine(): SoundPool? {
        previewPool?.let { return it }
        return try {
            // Explicit in-app audition uses USAGE_MEDIA so Vibrate/Silent/DND
            // ringer settings do not swallow user-requested previews. Live cues
            // remain on USAGE_ASSISTANCE_SONIFICATION and respect silent/DND.
            val p = SoundPool.Builder().setMaxStreams(1)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
            p.setOnLoadCompleteListener { _,sample,status ->
                main.post {
                    if (!previewSamples.containsValue(sample)) return@post
                    val failedId=if(status==0) null else previewSamples.entries.firstOrNull { it.value==sample }?.key
                    if (status == 0) previewReady.add(sample)
                    else failedId?.let { previewFailed.add(it) }
                    val id = previewWanted
                    val ctx = previewContext
                    if (id != null && ctx != null && previewSamples[id] == sample) {
                        val reply = previewReply
                        previewWanted=null; previewContext=null; previewReply=null
                        val outcome = if (status == 0) playPreviewId(ctx, id) else CuePreviewStatus.LOAD_FAILED
                        reply?.invoke(outcome)
                    }
                    if(failedId!=null) {
                        previewSamples.remove(failedId)
                        try { previewPool?.unload(sample) } catch (_:RuntimeException) {}
                    }
                }
            }
            previewPool=p
            p
        } catch (_: RuntimeException) { null }
    }

    private fun duration(c:Context,id:String)=CueCatalog.library(c).byId[id]?.durationMs ?: 0L
    private fun trimCache() {
        while(samples.size>=CueCachePolicy.MAX_SAMPLES) {
            val current=activeSample?.takeIf { guardUntil>SystemClock.elapsedRealtime() }
            val victim=CueCachePolicy.evict(samples.keys.toList(),protectedSamples,current) ?: break
            val sample=samples.remove(victim) ?: break
            ready.remove(sample)
            try { pool?.unload(sample) } catch (_:RuntimeException) {}
        }
    }
    private fun trimPreviewCache() {
        while(previewSamples.size>=PREVIEW_MAX_SAMPLES) {
            val current=activePreviewSample?.takeIf { guardUntil>SystemClock.elapsedRealtime() }
            val victim=CueCachePolicy.evict(previewSamples.keys.toList(),setOfNotNull(previewWanted),current) ?: break
            val sample=previewSamples.remove(victim) ?: break
            previewReady.remove(sample)
            try { previewPool?.unload(sample) } catch (_:RuntimeException) {}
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
    private fun loadPreview(c: Context,id: String): Int? {
        previewSamples[id]?.let { return it }
        if (id in previewFailed || duration(c,id)==0L) return null
        trimPreviewCache()
        if (previewSamples.size>=PREVIEW_MAX_SAMPLES) return null
        val p=previewEngine() ?: return null
        return try {
            val sample = c.assets.openFd("actwire-sounds/$id.ogg").use { p.load(it,1) }
            if (sample != 0) { previewSamples[id]=sample; sample } else { previewFailed.add(id); null }
        } catch (_: Exception) { previewFailed.add(id); null }
    }
    fun prepare(c: Context) {
        protectedSamples=CueEvent.entries.mapNotNull { CuePreferences.resolved(c,it) }.toSet()
        protectedSamples.forEach { load(c,it) }
    }

    private fun mediaMuted(c: Context): Boolean = try {
        val manager = c.getSystemService(AudioManager::class.java) ?: return false
        manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    } catch (_: RuntimeException) { false }

    private fun audible(c: Context): Boolean {
        return try {
            if (CuePreferences.volume(c) <= 0) return false
            if (CuePreferences.playInSilent(c)) return true
            val mode=c.getSystemService(AudioManager::class.java)?.ringerMode
            val filter=c.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            mode==AudioManager.RINGER_MODE_NORMAL &&
                filter == NotificationManager.INTERRUPTION_FILTER_ALL
        } catch (_: RuntimeException) { false }
    }

    private fun playPreviewId(c: Context, id: String): CuePreviewStatus {
        val block = CuePolicy.previewBlock(!CuePreferences.playWhileListening(c) && reserved, CuePreferences.volume(c), id in CueCatalog.library(c).byId)
        if (block != null) return block
        val duration = CuePolicy.guardedDuration(duration(c, id), false)
        if (duration == 0L) return CuePreviewStatus.MISSING_CLIP
        val sample = loadPreview(c, id) ?: return CuePreviewStatus.LOAD_FAILED
        if (sample !in previewReady) return CuePreviewStatus.LOAD_FAILED
        val p = previewPool ?: return CuePreviewStatus.AUDIO_ERROR
        return try {
            if (activeStream != 0) { pool?.stop(activeStream); activeStream = 0; activeSample = null }
            if (activePreviewStream != 0) p.stop(activePreviewStream)
            val v = CuePreferences.volume(c) / 100f
            activePreviewStream = p.play(sample, v, v, 1, 0, 1f)
            if (activePreviewStream == 0) CuePreviewStatus.AUDIO_ERROR else {
                guardUntil = SystemClock.elapsedRealtime() + duration
                activePreviewSample = id
                activePreview = true
                if (mediaMuted(c)) CuePreviewStatus.PLAYED_MEDIA_MUTED else CuePreviewStatus.PLAYED
            }
        } catch (_: RuntimeException) { CuePreviewStatus.AUDIO_ERROR }
    }

    private fun playId(c: Context,id: String,duringDecision: Boolean): Long {
        val allowWhileListening = CuePreferences.playWhileListening(c)
        if (!audible(c) || (!allowWhileListening && !reservations.allows(c,duringDecision))) return 0
        val duration=CuePolicy.guardedDuration(duration(c,id),!allowWhileListening && duringDecision)
        if (duration == 0L) return 0
        val sample=load(c,id) ?: return 0
        if (sample !in ready) {
            // Queue the first uncached tap so it plays once ready instead of dropping silently.
            if (allowWhileListening || (!reserved && !duringDecision)) {
                pendingLiveId = id
                pendingLiveContext = c.applicationContext
            }
            return 0
        }
        val p=pool ?: return 0
        return try {
            if (activePreviewStream != 0) { previewPool?.stop(activePreviewStream); activePreviewStream = 0; activePreviewSample = null; activePreview = false }
            val v=CuePreferences.volume(c)/100f
            activeStream=p.play(sample,v,v,1,0,1f)
            if (activeStream==0) 0L else {
                guardUntil=SystemClock.elapsedRealtime()+duration
                activeSample=id
                activePreview=false
                duration
            }
        } catch (_: RuntimeException) { 0 }
    }

    fun play(c: Context,event: CueEvent,duringDecision: Boolean=false): Long =
        CuePreferences.resolved(c,event)?.let { playId(c,it,duringDecision) } ?: 0L

    /** Play the activation cue on listen start. When playWhileListening is
     * enabled (default), cues share the media volume stream and do not block
     * microphone startup with a pre-mic silence guard. */
    fun reserve(c: Context): Long {
        val allowWhileListening = CuePreferences.playWhileListening(c)
        if (allowWhileListening) {
            val id=CuePreferences.resolved(c,CueEvent.LISTEN_START)
            if(id!=null) playId(c,id,false)
            reservations.acquire(c)
            return 0L
        }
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
        var hadStream = false
        if (activeStream != 0) {
            try { pool?.stop(activeStream) } catch (_: RuntimeException) {}
            hadStream = true
        }
        if (activePreviewStream != 0) {
            try { previewPool?.stop(activePreviewStream) } catch (_: RuntimeException) {}
            hadStream = true
        }
        if (hadStream && guardUntil>SystemClock.elapsedRealtime())
            guardUntil=SystemClock.elapsedRealtime()+CuePolicy.TAIL_GUARD_MS
        activeStream=0
        activePreviewStream=0
        activeSample=null
        activePreviewSample=null
        activePreview=false
    }
    fun stopPreview() {
        cancelPreview()
        if (activePreviewStream != 0) {
            try { previewPool?.stop(activePreviewStream) } catch (_: RuntimeException) {}
            if (guardUntil>SystemClock.elapsedRealtime())
                guardUntil=SystemClock.elapsedRealtime()+CuePolicy.TAIL_GUARD_MS
        }
        activePreviewStream=0
        activePreviewSample=null
        if (activePreview) {
            activePreview=false
            if (activeStream != 0) {
                try { pool?.stop(activeStream) } catch (_: RuntimeException) {}
                activeStream=0
                activeSample=null
            }
        }
    }
    private fun cancelPreview(status: CuePreviewStatus = CuePreviewStatus.CANCELLED) {
        val reply=previewReply
        previewWanted=null; previewReply=null; previewContext=null
        reply?.invoke(status)
    }
    fun preview(c: Context,id: String,reply: (CuePreviewStatus)->Unit) {
        cancelPreview()
        val block = CuePolicy.previewBlock(!CuePreferences.playWhileListening(c) && reserved, CuePreferences.volume(c), id in CueCatalog.library(c).byId)
        if (block != null) { reply(block); return }
        val sample=loadPreview(c,id) ?: run { reply(CuePreviewStatus.LOAD_FAILED); return }
        if (sample in previewReady) { reply(playPreviewId(c,id)); return }
        previewWanted=id; previewReply=reply; previewContext=c.applicationContext
        main.postDelayed({ if (previewReply === reply) cancelPreview(CuePreviewStatus.TIMEOUT) },2000L)
    }
    fun previewBlock(c: Context): CuePreviewStatus? =
        CuePolicy.previewBlock(!CuePreferences.playWhileListening(c) && reserved, CuePreferences.volume(c), true)
    fun previewAllowed(c: Context) = previewBlock(c) == null
}
