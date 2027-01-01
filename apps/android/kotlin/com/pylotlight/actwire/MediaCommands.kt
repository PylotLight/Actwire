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
        fun parse(text: String): MediaCommand? = when (EverydayPolicy.normLabel(text).trimEnd('.', '!', '?')) {
            "play", "play music", "resume music", "resume media", "play media",
            "play audio", "resume", "unpause", "continue playing", "start music", "start playing" -> PLAY
            "pause", "pause music", "pause media", "pause audio",
            "stop music", "stop media", "stop playing", "stop playback" -> PAUSE
            "play pause", "play/pause", "toggle playback", "toggle music", "toggle media" -> TOGGLE
            "skip track", "next track", "next song", "skip song", "skip music",
            "skip this song", "skip" -> NEXT
            "previous track", "previous song", "last track", "last song", "prev track" -> PREVIOUS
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

    /** Asynchronous dispatch with verification, PLAY_PAUSE fallback (many Android
     * players ignore dedicated PLAY/PAUSE keycodes), and optional foreground
     * accessibility button fallback when no media session responded. */
    fun dispatchVerified(
        context: Context,
        command: MediaCommand,
        service: ActwireAccessibilityService? = null,
        onResult: (String) -> Unit
    ) {
        val manager = context.getSystemService(AudioManager::class.java)
        if (manager == null) { onResult("Media control unavailable."); return }
        val wasActive = manager.isMusicActive
        try {
            sendKey(manager, command.key)
            Diagnostics.record(context, "Media control dispatched • ${command.name} • wasActive=$wasActive")
        } catch (_: RuntimeException) {
            Diagnostics.record(context, "Media control failed • ${command.name}")
            onResult("Android couldn't dispatch media control.")
            return
        }
        val needsCheck = command == MediaCommand.PLAY || command == MediaCommand.PAUSE || command == MediaCommand.TOGGLE
        if (!needsCheck) {
            // For NEXT/PREVIOUS, if nothing is active and a visible Next/Previous button exists, try it.
            main.postDelayed({
                if (!wasActive && service != null && service.clickMediaControl(command)) {
                    Diagnostics.record(context, "Media button fallback clicked • ${command.name}")
                    onResult("${command.label} button clicked.")
                } else {
                    onResult("${command.label} requested. Playback outcome not verified.")
                }
            }, 120L)
            return
        }
        fun alreadyMatched(): Boolean = when (command) {
            MediaCommand.PLAY -> manager.isMusicActive
            MediaCommand.PAUSE -> !manager.isMusicActive
            MediaCommand.TOGGLE -> manager.isMusicActive != wasActive
            else -> false
        }
        main.postDelayed({
            if (alreadyMatched()) {
                CommandTiming.current?.verified()
                val msg = when (command) {
                    MediaCommand.PLAY -> "Playback started."
                    MediaCommand.PAUSE -> "Playback paused."
                    else -> if (manager.isMusicActive) "Playback started." else "Playback paused."
                }
                Diagnostics.record(context, "Media outcome verified • ${command.name}")
                onResult(msg)
                return@postDelayed
            }
            // Many music apps only handle KEYCODE_MEDIA_PLAY_PAUSE, not dedicated PLAY/PAUSE.
            val canToggleFallback = (command == MediaCommand.PLAY && !manager.isMusicActive) ||
                (command == MediaCommand.PAUSE && manager.isMusicActive)
            if (canToggleFallback) {
                try { sendKey(manager, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) } catch (_: RuntimeException) {}
            }
            main.postDelayed({
                if (alreadyMatched()) {
                    CommandTiming.current?.verified()
                    val msg = if (command == MediaCommand.PLAY) "Playback started." else "Playback paused."
                    Diagnostics.record(context, "Media outcome verified via play/pause fallback • ${command.name}")
                    onResult(msg)
                    return@postDelayed
                }
                if (service != null && service.clickMediaControl(command)) {
                    Diagnostics.record(context, "Media button fallback clicked • ${command.name}")
                    main.postDelayed({
                        val msg = if (alreadyMatched()) {
                            CommandTiming.current?.verified()
                            if (command == MediaCommand.PLAY) "Playback started." else "Playback paused."
                        } else "${command.label} button tapped."
                        onResult(msg)
                    }, 220L)
                } else {
                    onResult("${command.label} requested. No active player confirmed change.")
                }
            }, 220L)
        }, 200L)
    }

    /** Launch a media search & play intent (Spotify, YouTube Music, Auxio, etc.).
     * Falls back to unscoped handler and then PLAY media key if unavailable. */
    fun playQuery(context: Context, query: String, preferredPackage: String? = null): String {
        val clean = query.trim()
        if (clean.isEmpty()) return dispatch(context, MediaCommand.PLAY)
        val pm = context.packageManager
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, clean)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!preferredPackage.isNullOrBlank()) setPackage(preferredPackage)
        }
        val scopedTarget = if (!preferredPackage.isNullOrBlank()) intent.resolveActivity(pm) else null
        val launchIntent = when {
            scopedTarget != null -> intent
            else -> Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(SearchManager.QUERY, clean)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        if (launchIntent.resolveActivity(pm) == null) {
            Diagnostics.record(context, "No MEDIA_PLAY_FROM_SEARCH handler; falling back to PLAY key")
            return dispatch(context, MediaCommand.PLAY)
        }
        return try {
            CommandTiming.request { context.startActivity(launchIntent) }
            Diagnostics.record(context, "Media play-from-search dispatched • pkg=${launchIntent.`package` ?: "system"}")
            "Android accepted playing “$clean”."
        } catch (_: RuntimeException) {
            Diagnostics.record(context, "Media play-from-search failed")
            dispatch(context, MediaCommand.PLAY)
        }
    }
}
