package com.pylotlight.actwire

/** Native state transitions. Session handles are used only on the Android main thread. */
internal object Native {
    init { System.loadLibrary("actwire") }
    fun ensureLoaded() = Unit
    const val IDLE = 0
    const val PREVIEW = 1
    const val REQUESTING = 2
    const val LISTENING = 3
    const val PROCESSING = 4
    const val FAILED = 5
    const val STATUS_EVENT = 1001
    @JvmStatic external fun open(): Long
    @JvmStatic external fun close(handle: Long): Boolean
    @JvmStatic external fun request(handle: Long): Long
    @JvmStatic external fun started(handle: Long, epoch: Long): Boolean
    @JvmStatic external fun stopped(handle: Long, epoch: Long): Boolean
    @JvmStatic external fun complete(handle: Long, epoch: Long): Boolean
    @JvmStatic external fun fail(handle: Long, epoch: Long): Boolean
    @JvmStatic external fun cancel(handle: Long): Boolean
    @JvmStatic external fun phase(handle: Long): Int
    @JvmStatic external fun decide(transcript: ByteArray, candidates: ByteArray, out: ByteArray): Int
    @JvmStatic external fun rank(transcript: ByteArray, candidates: ByteArray, out: ByteArray): Int
    @JvmStatic external fun spoken(packet: CharArray, scores: ByteArray): Int
    @JvmStatic external fun plan(transcript: ByteArray, out: ByteArray): Int
    @JvmStatic external fun workflow(transcript: ByteArray, out: ByteArray): Int
    @JvmStatic external fun goalHint(transcript: ByteArray): Int
    @JvmStatic external fun peak(pcm: ShortArray, count: Int): Int
    @JvmStatic external fun asrThreadEnter(): Boolean
    @JvmStatic external fun asrDotprod(): Boolean
    @JvmStatic external fun asrThreadLeave()
    @JvmStatic external fun asrPrepare(folder: ByteArray, size: Int): Int
    @JvmStatic external fun asrOpen(folder: ByteArray, size: Int): Long
    @JvmStatic external fun asrBegin(handle: Long): Boolean
    @JvmStatic external fun vadOpen(handle: Long): Long
    @JvmStatic external fun streamFrame(handle: Long, pcm: ShortArray): Int
    @JvmStatic external fun streamReset(handle: Long, waitForQuiet: Boolean): Boolean
    @JvmStatic external fun vadClose(handle: Long)
    @JvmStatic external fun streamRead(desk: Long, vad: Long, out: ByteArray): Int
    @JvmStatic external fun asrClose(handle: Long)
}
