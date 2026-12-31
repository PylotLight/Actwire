package com.pylotlight.actwire

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build
import android.os.Handler

/** Preferences are the only persisted media data; no playback metadata,
 * device names, original volume, or lease state are stored on disk. */
internal data class MediaPreference(val enabled: Boolean = true, val targetPercent: Int = 20) {
    val safePercent get() = targetPercent.coerceIn(0, 100)
}
internal object MediaPreferences {
    private fun store(context: Context) = context.getSharedPreferences("listening_media", Context.MODE_PRIVATE)
    fun get(context: Context) = MediaPreference(store(context).getBoolean("enabled", true),
        store(context).getInt("target_percent", 20).coerceIn(0, 100))
    fun save(context: Context, preference: MediaPreference) {
        store(context).edit().putBoolean("enabled", preference.enabled)
            .putInt("target_percent", preference.safePercent).apply()
    }
}

/** A stream index, mute state and session-local route fingerprint from public
 * platform APIs. No user/audio content or device name enters the fingerprint. */
internal data class MediaReading(val index: Int, val minimum: Int, val maximum: Int,
                                 val muted: Boolean, val route: String)
internal object MediaVolumePolicy {
    fun target(original: MediaReading, percent: Int): Int? {
        if (original.muted || original.minimum < 0 || original.maximum <= original.minimum ||
            original.index !in original.minimum..original.maximum || original.route.isBlank()) return null
        val target = original.minimum + ((original.maximum - original.minimum) * percent.coerceIn(0, 100) + 50) / 100
        // Absolute target against Android's media stream steps, NEVER a boost.
        return target.takeIf { it < original.index }
    }
    fun percent(reading: MediaReading): Int =
        if (reading.maximum > reading.minimum)
            (((reading.index - reading.minimum) * 100 + (reading.maximum - reading.minimum) / 2) /
                (reading.maximum - reading.minimum)).coerceIn(0, 100)
        else 0
}
internal data class MediaLease(val original: MediaReading, val applied: MediaReading) {
    fun owns(current: MediaReading?) = current == applied
}

/** Once per explicit listening session, including automatic recorder retries.
 * Pure bookkeeping tested separately from Android's audio stack. */
internal class MediaSessionLease {
    private var inSession = false
    private var attempted = false
    private var lease: MediaLease? = null
    fun begin() { if (!inSession) { inSession = true; attempted = false; lease = null } }
    fun claimAttempt(): Boolean {
        if (!inSession || attempted) return false
        attempted = true
        return true
    }
    fun set(value: MediaLease) { if (inSession && attempted) lease = value }
    fun observe(current: MediaReading?): Boolean {
        val owned = lease ?: return false
        if (!owned.owns(current)) { lease = null; return false }
        return true
    }
    fun hasLease() = lease != null
    fun end(current: MediaReading?): MediaReading? {
        val restore = lease?.takeIf { it.owns(current) }?.original
        lease = null; inSession = false; attempted = false
        return restore
    }
}

/** Main-thread status; the dashboard can show an honest result. */
internal object MediaAttenuationStatus {
    var text = "Applies when listening starts"
        private set
    private val observers = mutableSetOf<() -> Unit>()
    fun observe(listener: () -> Unit) { observers.add(listener) }
    fun forget(listener: () -> Unit) { observers.remove(listener) }
    fun update(value: String) {
        text = value
        observers.toList().forEach { it() }
    }
}

/** Adjusts STREAM_MUSIC only. No audio focus double-duck, recording, or
 * playback interception. API 33+ can query anticipated MEDIA routes; older
 * devices cannot safely verify an absolute-volume restore, so abstain. */
internal class MediaAttenuation(private val context: Context, private val main: Handler) {
    private val state = MediaSessionLease()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var callbackRegistered = false
    private var sessionPreference: MediaPreference? = null
    private val monitor = object : Runnable {
        override fun run() {
            if (!state.hasLease()) return
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                end()
                return
            }
            verifyOwnership()
            if (state.hasLease()) main.postDelayed(this, 750L)
        }
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = verifyOwnership()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = verifyOwnership()
    }

    private fun status(text: String, diagnostic: String) {
        MediaAttenuationStatus.update(text)
        Diagnostics.record(context, diagnostic)
    }

    // AudioManager API 33 returns anticipated media playback routes, rather
    // than merely the connected outputs. Include connected output topology as
    // an extra conservative guard against unplugging/pairing. Never log IDs.
    private fun routeKey(): String? {
        if (Build.VERSION.SDK_INT < 33) return null
        val manager = audio ?: return null
        val router = context.getSystemService(MediaRouter::class.java)
        val selected = router?.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
        if (selected?.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE) return null
        fun keys(list: Collection<AudioDeviceInfo>) = list.map { "${it.id}:${it.type}" }.sorted().joinToString(",")
        val routes = manager.getAudioDevicesForAttributes(attributes)
        if (routes.size != 1) return null
        return keys(routes) + "|" + keys(manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList())
    }
    private fun reading(): MediaReading? {
        val manager = audio ?: return null
        return try {
            val route = routeKey() ?: return null
            val stream = AudioManager.STREAM_MUSIC
            MediaReading(manager.getStreamVolume(stream), manager.getStreamMinVolume(stream),
                manager.getStreamMaxVolume(stream), manager.isStreamMute(stream), route)
        } catch (_: RuntimeException) { null }
    }
    fun begin() { state.begin(); sessionPreference = MediaPreferences.get(context) }
    fun listening() {
        if (!state.claimAttempt()) return
        val preference = sessionPreference ?: return
        if (!preference.enabled) {
            status("Media attenuation is off", "Media • off")
            return
        }
        val manager = audio ?: return
        try {
            if (!manager.isMusicActive) {
                status("No media playing at listening start", "Media • no active playback")
                return
            }
            if (manager.isVolumeFixed) {
                status("This output has fixed volume; unchanged", "Media • fixed volume")
                return
            }
            val original = reading()
            if (original == null) {
                status("Media route unavailable; volume unchanged", "Media • route unavailable")
                return
            }
            if (preference.safePercent == 0 && original.minimum > 0) {
                status("This output cannot safely mute; unchanged", "Media • mute unavailable")
                return
            }
            val target = MediaVolumePolicy.target(original, preference.safePercent)
            if (target == null) {
                status("Media is already quiet enough", "Media • already quiet")
                return
            }
            // Recheck immediately before the one mutation. A different route
            // or user-adjusted volume between reads must not be overwritten.
            if (reading() != original) {
                status("Media changed; volume left alone", "Media • changed before attenuation")
                return
            }
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            val actual = reading()
            if (actual == null || actual.route != original.route || actual.index != target ||
                actual.minimum != original.minimum || actual.maximum != original.maximum ||
                (target > original.minimum && actual.muted)) {
                status("Android did not verify the target volume; use volume keys", "Media • target unverified")
                return
            }
            state.set(MediaLease(original, actual))
            status(if (actual.index == 0 || actual.muted) "Media muted while listening"
                else "Media reduced to ~${MediaVolumePolicy.percent(actual)}% while listening",
                "Media • attenuation applied")
            try { manager.registerAudioDeviceCallback(devices, main); callbackRegistered = true }
            catch (_: RuntimeException) { /* read-only monitor still verifies */ }
            main.postDelayed(monitor, 750L)
        } catch (_: RuntimeException) {
            status("Android blocked media adjustment; unchanged or unverified", "Media • adjustment unavailable")
        }
    }

    private fun verifyOwnership() {
        if (!state.hasLease()) return
        if (!state.observe(reading())) {
            stopMonitoring()
            status("Media volume or route changed; leaving it alone", "Media • lease relinquished")
        }
    }
    private fun stopMonitoring() {
        main.removeCallbacks(monitor)
        if (callbackRegistered) {
            try { audio?.unregisterAudioDeviceCallback(devices) } catch (_: RuntimeException) {}
            callbackRegistered = false
        }
    }
    fun end() {
        stopMonitoring()
        sessionPreference = null
        val hadLease = state.hasLease()
        // End consumes the lease once, regardless of restore outcome.
        val observed = if (hadLease) reading() else null
        val original = state.end(observed)
        if (!hadLease) return
        if (original == null) {
            status("Media volume or route changed; leaving it alone", "Media • restore skipped")
            return
        }
        try {
            if (reading() != observed) {
                status("Media changed; leaving it alone", "Media • restore skipped")
                return
            }
            audio?.setStreamVolume(AudioManager.STREAM_MUSIC, original.index, 0)
            if (reading() == original) status("Media volume restored", "Media • restored")
            else status("Media restore not verified; use volume keys", "Media • restore unverified")
        } catch (_: RuntimeException) {
            status("Android blocked media restore; use volume keys", "Media • restore unavailable")
        }
    }
}
