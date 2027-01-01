package com.pylotlight.actwire

/** One final utterance. Only numeric measurements cross the diagnostics boundary.
 * Bind during synchronous main-thread work, never across an idle handler interval. */
internal class CommandTiming(private val lastVoice: Long, private val now: () -> Long = System::nanoTime) {
    companion object {
        private val active = ThreadLocal<CommandTiming>()
        val current: CommandTiming? get() = active.get()

        fun <T> during(timing: CommandTiming?, block: () -> T): T {
            val previous = current
            active.set(timing)
            return try { block() } finally { active.set(previous) }
        }

        fun <T> rank(block: () -> T): T {
            val timing = current ?: return block()
            val start = timing.now()
            return try { block() } finally {
                timing.rankMax = maxOf(timing.rankMax, timing.now() - start)
                timing.ranks++
            }
        }

        fun <T> scan(block: () -> T): T {
            val timing = current ?: return block()
            val start = timing.now()
            return try { block() } finally {
                timing.scanTotal += timing.now() - start
                timing.scans++
            }
        }

        fun <T> request(block: () -> T): T {
            val timing = current ?: return block()
            val start = timing.now()
            if (timing.requests++ == 0) timing.firstRequest = start - timing.lastVoice
            timing.latestRequest = start
            return try { block() } finally { timing.dispatchTotal += timing.now() - start }
        }
    }

    private var ranks = 0
    private var rankMax = 0L
    private var scans = 0
    private var scanTotal = 0L
    private var requests = 0
    private var firstRequest = 0L
    private var latestRequest = 0L
    private var dispatchTotal = 0L
    private var receipts = 0
    private var receiptMax = 0L

    fun verified() {
        if (requests == 0) return
        receiptMax = maxOf(receiptMax, now() - latestRequest)
        receipts++
    }

    fun summary() = "us rank=$ranks/${rankMax / 1000} scan=$scans/${scanTotal / 1000}" +
        " request=$requests/${dispatchTotal / 1000} receipt=$receipts/${receiptMax / 1000}" +
        if (requests > 0) " voiceToRequest=${firstRequest / 1000}" else ""
}
