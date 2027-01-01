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
    // Shared pure Blood policy/math exports
    @JvmStatic external fun strBool(op: Int, a: ByteArray, b: ByteArray): Boolean
    @JvmStatic external fun strU32(op: Int, a: ByteArray): Int
    @JvmStatic external fun strTx(op: Int, a: ByteArray, out: ByteArray): Int
    @JvmStatic external fun navClassify(packet: ByteArray, flags: Int): Int
    @JvmStatic external fun pageCount(total: Int): Int
    @JvmStatic external fun armedTransition(armed: Boolean, suspended: Boolean, accessible: Boolean): Int
    @JvmStatic external fun semanticTap(flags: Int, l1: Int, t1: Int, r1: Int, b1: Int, l2: Int, t2: Int, r2: Int, b2: Int): Boolean
    @JvmStatic external fun boundsContains(l: Int, t: Int, r: Int, b: Int, x: Int, y: Int): Boolean
    @JvmStatic external fun mediaTarget(index: Int, minV: Int, maxV: Int, muted: Boolean, percent: Int): Int
    @JvmStatic external fun mediaPercent(index: Int, minV: Int, maxV: Int): Int
    @JvmStatic external fun cueGuardedMs(durationMs: Long, duringDecision: Boolean): Long
    @JvmStatic external fun cuePreviewBlock(reserved: Boolean, volume: Int, knownClip: Boolean): Int
    @JvmStatic external fun cueEligible(eventId: ByteArray, durationMs: Long): Boolean
    @JvmStatic external fun hudLayoutWidth(phase: Int, hasBrief: Boolean): Int
    @JvmStatic external fun hudDockWidth(available: Int, hasPanel: Boolean, width: Int): Int
    @JvmStatic external fun dockShift(anchor: Double, delta: Double, extent: Int, size: Int): Double
    @JvmStatic external fun dockAnchor(center: Double, origin: Int, extent: Int, size: Int): Double
    @JvmStatic external fun dockFling(state: DoubleArray, minX: Double, maxX: Double, minY: Double, maxY: Double, dt: Double): Boolean
    @JvmStatic external fun ocrBoundsNear(l1: Int, t1: Int, r1: Int, b1: Int, l2: Int, t2: Int, r2: Int, b2: Int): Boolean

    internal fun callBool(op: Int, a: String, b: String = ""): Boolean =
        strBool(op, a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    internal fun callU32(op: Int, a: String): Int =
        strU32(op, a.toByteArray(Charsets.UTF_8))
    internal fun callTx(op: Int, a: String, cap: Int = 2048): String {
        val out = ByteArray(cap)
        val n = strTx(op, a.toByteArray(Charsets.UTF_8), out)
        return if (n in 1..out.size) String(out, 0, n, Charsets.UTF_8) else ""
    }
}
