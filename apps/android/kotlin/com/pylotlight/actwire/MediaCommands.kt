package com.pylotlight.actwire

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.KeyEvent

internal enum class MediaCommand(val key: Int, val label: String) {
    PLAY(KeyEvent.KEYCODE_MEDIA_PLAY, "Play"),
    PAUSE(KeyEvent.KEYCODE_MEDIA_PAUSE, "Pause"),
    TOGGLE(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Play/pause"),
    NEXT(KeyEvent.KEYCODE_MEDIA_NEXT, "Next track"),
    PREVIOUS(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous track");

    companion object {
        fun parse(text: String): MediaCommand? = when (Native.callU32(3, text)) {
            1 -> PLAY
            2 -> PAUSE
            3 -> TOGGLE
            4 -> NEXT
            5 -> PREVIOUS
            else -> null
        }
    }
}

internal object MediaCommands {
    private val main = Handler(Looper.getMainLooper())

    private fun sendKey(manager: AudioManager, keyCode: Int) {
        val down = SystemClock.uptimeMillis()
        CommandTiming.request {
            manager.dispatchMediaKeyEvent(KeyEvent(down, down, KeyEvent.ACTION_DOWN, keyCode, 0))
            manager.dispatchMediaKeyEvent(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0))
        }
    }

    /** Synchronous media key dispatch used by Home buttons and immediate callers. */
    fun dispatch(context: Context, command: MediaCommand): String {
        val manager = context.getSystemService(AudioManager::class.java) ?: return "Media control unavailable."
        return try {
            val wasActive = manager.isMusicActive
            sendKey(manager, command.key)
            Diagnostics.record(context, "Media control dispatched • ${command.name} • wasActive=$wasActive")
            "${command.label} requested. Playback outcome not verified."
        } catch (_: RuntimeException) {
            Diagnostics.record(context, "Media control failed • ${command.name}")
            "Android couldn't dispatch media control."
        }
    }

    /** Dispatch once, then observe global audio activity. Android does not
     * expose a per-player receipt here. Never send a toggle or click another
     * target after a merely unverified key, which could reverse or repeat it.
     * The delayed callback only observes state; stopping cannot cause another action. */
    fun dispatchVerified(
        context: Context,
        command: MediaCommand,
        onResult: (MediaReceipt) -> Unit
    ) {
        val manager = context.getSystemService(AudioManager::class.java)
        if (manager == null) {
            onResult(MediaReceipt(false, false, "Media control unavailable.")); return
        }
        val timing = CommandTiming.current
        val wasActive = manager.isMusicActive
        try {
            sendKey(manager, command.key)
            Diagnostics.record(context, "Media control dispatched • ${command.name} • wasActive=$wasActive")
        } catch (_: RuntimeException) {
            Diagnostics.record(context, "Media control failed • ${command.name}")
            onResult(MediaReceipt(false, false, "Android couldn't dispatch media control.")); return
        }
        if (command == MediaCommand.NEXT || command == MediaCommand.PREVIOUS) {
            onResult(MediaReceipt(true, false, "${command.label} requested. Track change not verified."))
            return
        }
        main.postDelayed({
            CommandTiming.during(timing) {
                val active = try { manager.isMusicActive } catch (_: RuntimeException) { null }
                val observed = active != null && when (command) {
                    MediaCommand.PLAY -> active
                    MediaCommand.PAUSE -> !active
                    MediaCommand.TOGGLE -> active != wasActive
                    else -> false
                }
                // This is a device audio-state observation, not proof of which
                // player handled the key or which track is playing.
                Diagnostics.record(context, "Media audio state • ${command.name} • observed=$observed")
                val message = if (observed) {
                    if (active == true) "Play requested; media audio active." else "Pause requested; media audio inactive."
                } else "${command.label} requested. Playback outcome not verified."
                onResult(MediaReceipt(true, observed, message))
            }
        }, 350L)
    }

    /** Send a literal search-and-play request, scoped to an explicitly
     * selected app when one exists. A missing handler is not a generic Play. */
    fun playQuery(context: Context, query: String, preferredPackage: String? = null): String {
        val clean = query.trim()
        if (clean.isEmpty()) return "Media search query unavailable."
        val pm = context.packageManager
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, clean)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!preferredPackage.isNullOrBlank()) setPackage(preferredPackage)
        }
        if (intent.resolveActivity(pm) == null) {
            Diagnostics.record(context, "No matching MEDIA_PLAY_FROM_SEARCH handler")
            return "Selected media app cannot play from search. Nothing requested."
        }
        return try {
            CommandTiming.request { context.startActivity(intent) }
            Diagnostics.record(context, "Media play-from-search dispatched")
            "Android accepted media search request. Playback outcome not verified."
        } catch (_: RuntimeException) {
            Diagnostics.record(context, "Media play-from-search failed")
            "Android couldn't open media search."
        }
    }
}

internal data class MediaReceipt(val requested: Boolean, val audioStateObserved: Boolean, val message: String)
