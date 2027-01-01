package com.pylotlight.actwire

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent

internal enum class MediaCommand(val key: Int, val label: String) {
    PLAY(KeyEvent.KEYCODE_MEDIA_PLAY, "Play"),
    PAUSE(KeyEvent.KEYCODE_MEDIA_PAUSE, "Pause"),
    TOGGLE(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Play/pause"),
    NEXT(KeyEvent.KEYCODE_MEDIA_NEXT, "Next track"),
    PREVIOUS(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous track");

    companion object {
        fun parse(text: String): MediaCommand? = when (EverydayPolicy.normLabel(text).trimEnd('.', '!', '?')) {
            "play", "play music", "resume music", "resume media", "play media" -> PLAY
            "pause", "pause music", "pause media" -> PAUSE
            "play pause", "play/pause", "toggle playback", "toggle music" -> TOGGLE
            "skip track", "next track", "next song", "skip song", "skip music" -> NEXT
            "previous track", "previous song", "last track" -> PREVIOUS
            else -> null
        }
    }
}

internal object MediaCommands {
    fun dispatch(context: Context, command: MediaCommand): String {
        val manager = context.getSystemService(AudioManager::class.java) ?: return "Media control unavailable."
        return try {
            val now = SystemClock.uptimeMillis()
            CommandTiming.request {
                manager.dispatchMediaKeyEvent(KeyEvent(now,now,KeyEvent.ACTION_DOWN,command.key,0))
                manager.dispatchMediaKeyEvent(KeyEvent(now,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,command.key,0))
            }
            Diagnostics.record(context,"Media control dispatched • ${command.name}")
            "${command.label} requested. Playback outcome not verified."
        } catch (_: RuntimeException) {
            Diagnostics.record(context,"Media control failed • ${command.name}")
            "Android couldn't dispatch media control."
        }
    }
}
