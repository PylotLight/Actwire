package com.pylotlight.actwire

/** Bounded, numeric-only aggregate over the existing fixed-format local timing
 * events. Never expose transcripts, target labels, app names, or timestamps. */
internal object TimingReport {
    private val trace = Regex("""\bid=\d+ us rank=(\d+)/(\d+) scan=(\d+)/(\d+) request=(\d+)/(\d+) receipt=(\d+)/(\d+)(?: voiceToRequest=(\d+))?$""")
    private data class Sample(val ranks: Long, val rank: Long, val scans: Long, val scan: Long,
                              val requests: Long, val request: Long, val receipts: Long, val receipt: Long,
                              val first: Long?)
    fun summarize(events: String): String {
        val rows = events.lineSequence().take(150).mapNotNull { line ->
            val match = trace.find(line) ?: return@mapNotNull null
            val nums = (1..8).map { match.groupValues[it].toLongOrNull() ?: return@mapNotNull null }
            if (nums.any { it !in 0..600_000_000L }) return@mapNotNull null
            val first = match.groupValues[9].toLongOrNull()?.takeIf { it in 0..600_000_000L }
            Sample(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5], nums[6], nums[7], first)
        }.toList()
        if (rows.isEmpty()) return "No command timing samples yet. Try several voice commands, then refresh."
        fun percentiles(values: List<Long>): String {
            if (values.isEmpty()) return "—"
            val sorted = values.sorted()
            fun p(percent: Int): String {
                val idx = ((sorted.size * percent + 99) / 100 - 1).coerceIn(0, sorted.lastIndex)
                return String.format(java.util.Locale.ROOT, "%.1f", sorted[idx] / 1000.0)
            }
            return "${p(50)} / ${p(95)} ms (n=${sorted.size})"
        }
        return listOf(
            "Actwire · recent command timings",
            "${rows.size} completed timing samples; ${rows.sumOf { it.requests }} requests; ${rows.sumOf { it.receipts }} observed receipts",
            "Last voice → first request p50/p95: ${percentiles(rows.mapNotNull { it.first })}",
            "Rank max per command p50/p95: ${percentiles(rows.filter { it.ranks > 0 }.map { it.rank })}",
            "Complete scan time per command p50/p95: ${percentiles(rows.filter { it.scans > 0 }.map { it.scan })}",
            "Request time per command p50/p95: ${percentiles(rows.filter { it.requests > 0 }.map { it.request })}",
            "Receipt max per command p50/p95: ${percentiles(rows.filter { it.receipts > 0 }.map { it.receipt })}",
            "Unknown or unobserved outcomes are not counted as verified. Based on retained local events only."
        ).joinToString("\n")
    }
}
