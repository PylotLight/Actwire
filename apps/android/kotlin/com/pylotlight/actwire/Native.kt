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
    @JvmStatic external fun peak(pcm: ShortArray, count: Int): Int
}
