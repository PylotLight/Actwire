package com.pylotlight.actwire

internal enum class WorkflowRisk { SAFE, REVIEW }
internal enum class WorkflowVerify { FOREGROUND, DISPATCHED, DISPLAY }
internal enum class WorkflowKind { OPEN, MAPS, NAVIGATE, HOME, BACK, SCROLL_DOWN, SCROLL_UP, SHOW, MEDIA, PLAY_QUERY, TAP }

internal data class WorkflowStep(
    val kind: WorkflowKind,
    val arg: String,
    val risk: WorkflowRisk,
    val verify: WorkflowVerify
) {
    fun label(): String = when (kind) {
        WorkflowKind.OPEN -> "Open $arg"
        WorkflowKind.MAPS -> "Search maps for $arg"
        WorkflowKind.NAVIGATE -> if (arg == "home") "Navigate home" else "Navigate to $arg"
        WorkflowKind.PLAY_QUERY -> "Play $arg"
        WorkflowKind.TAP -> "Tap $arg"
        WorkflowKind.HOME -> "Go home"
        WorkflowKind.BACK -> "Go back"
        WorkflowKind.SCROLL_DOWN -> "Scroll down"
        WorkflowKind.SCROLL_UP -> "Scroll up"
        WorkflowKind.SHOW -> "Show controls"
        WorkflowKind.MEDIA -> when (arg) {
            "play" -> "Play music"
            "pause" -> "Pause music"
            "next" -> "Next track"
            else -> "Previous track"
        }
    }

    fun mediaCommand(): MediaCommand? = when (kind) {
        WorkflowKind.MEDIA -> when (arg) {
            "play" -> MediaCommand.PLAY
            "pause" -> MediaCommand.PAUSE
            "next" -> MediaCommand.NEXT
            "previous" -> MediaCommand.PREVIOUS
            else -> null
        }
        else -> null
    }
}

/** Validated transport representation of a Blood `workflow_packet`. */
internal data class WorkflowPlan(
    val requiresReview: Boolean,
    val summary: String,
    val steps: List<WorkflowStep>
) {
    companion object {
        private const val MAX_STEPS = 3
        private const val MAX_ARG_LEN = 160
        private const val MAX_SUMMARY_LEN = 220

        fun fromPacket(packet: String): WorkflowPlan? {
            if (packet.isEmpty() || packet.length > 2048) return null
            val lines = packet.split('\n')
            if (lines.size < 2) return null
            val header = lines.first().split('\t')
            if (header.size != 3 || header[0] != "workflow") return null
            val requiresReview = when (header[1]) {
                "auto" -> false
                "review" -> true
                else -> return null
            }
            val summary = header[2].trim()
            if (summary.isEmpty() || summary.length > MAX_SUMMARY_LEN) return null

            val steps = mutableListOf<WorkflowStep>()
            for (line in lines.drop(1)) {
                val fields = line.split('\t')
                if (fields.size != 5 || fields[0] != "step") return null
                val kind = when (fields[1]) {
                    "open" -> WorkflowKind.OPEN
                    "maps" -> WorkflowKind.MAPS
                    "navigate" -> WorkflowKind.NAVIGATE
                    "play_query" -> WorkflowKind.PLAY_QUERY
                    "tap" -> WorkflowKind.TAP
                    "home" -> WorkflowKind.HOME
                    "back" -> WorkflowKind.BACK
                    "scroll_down" -> WorkflowKind.SCROLL_DOWN
                    "scroll_up" -> WorkflowKind.SCROLL_UP
                    "show" -> WorkflowKind.SHOW
                    "media" -> WorkflowKind.MEDIA
                    else -> return null
                }
                val arg = fields[2]
                val needsArg = kind in setOf(WorkflowKind.OPEN, WorkflowKind.MAPS, WorkflowKind.NAVIGATE, WorkflowKind.PLAY_QUERY, WorkflowKind.TAP, WorkflowKind.MEDIA)
                if (needsArg && (arg.isEmpty() || arg.length > MAX_ARG_LEN)) return null
                if (!needsArg && arg.isNotEmpty()) return null
                if (kind == WorkflowKind.MEDIA && arg !in setOf("play", "pause", "next", "previous")) return null
                if ((kind == WorkflowKind.OPEN || kind == WorkflowKind.MAPS || kind == WorkflowKind.NAVIGATE || kind == WorkflowKind.PLAY_QUERY || kind == WorkflowKind.TAP) &&
                    (EverydayPolicy.blockedTarget(arg) || arg.contains(':') || arg.contains('/') || arg.contains(';'))) {
                    return null
                }
                val risk = when (fields[3]) {
                    "safe" -> WorkflowRisk.SAFE
                    "review" -> WorkflowRisk.REVIEW
                    else -> return null
                }
                val verify = when (fields[4]) {
                    "foreground" -> WorkflowVerify.FOREGROUND
                    "dispatched" -> WorkflowVerify.DISPATCHED
                    "display" -> WorkflowVerify.DISPLAY
                    else -> return null
                }
                val requiredVerify = when (kind) {
                    WorkflowKind.OPEN, WorkflowKind.MAPS, WorkflowKind.NAVIGATE -> WorkflowVerify.FOREGROUND
                    WorkflowKind.SHOW -> WorkflowVerify.DISPLAY
                    else -> WorkflowVerify.DISPATCHED
                }
                if (verify != requiredVerify) return null
                steps.add(WorkflowStep(kind, arg, risk, verify))
            }

            if (steps.isEmpty() || steps.size > MAX_STEPS) return null
            // Single-step workflows are allowed only for explicitly reviewed proposals.
            if (steps.size == 1 && !(requiresReview && steps.first().kind == WorkflowKind.MAPS)) return null
            // Discovery ("show controls") must be terminal because it awaits user choice.
            if (steps.dropLast(1).any { it.kind == WorkflowKind.SHOW }) return null
            // If any step requires review, the overall plan must require review.
            if (!requiresReview && steps.any { it.risk == WorkflowRisk.REVIEW }) return null
            return WorkflowPlan(requiresReview, summary, steps)
        }
    }
}

/** Pure step-progress and foreground-settlement tracker for JVM tests and Android execution. */
internal class WorkflowCursor(val plan: WorkflowPlan) {
    var completed = 0
        private set
    var cancelled = false
        private set
    private var expectedPackage: String? = null

    val isDone: Boolean get() = cancelled || completed >= plan.steps.size

    fun current(): WorkflowStep? = if (isDone) null else plan.steps[completed]

    fun expectForeground(expected: String?) {
        expectedPackage = expected
    }

    fun matchesForeground(currentPackage: String?): Boolean {
        if (currentPackage.isNullOrEmpty()) return false
        val expected = expectedPackage
        return expected != null && currentPackage == expected
    }

    fun advance(): Boolean {
        if (isDone) return false
        expectedPackage = null
        completed++
        return true
    }

    fun cancel() {
        cancelled = true
        expectedPackage = null
    }
}

/** Transport boundary for legacy native action strings. Unknown results fail
 * closed instead of passing a negative-prefix denylist. */
internal enum class WorkflowReceipt { REJECTED, REQUESTED, OBSERVED }
internal object WorkflowReceipts {
    fun fromNative(kind: WorkflowKind, message: String): WorkflowReceipt {
        val accepted = when (kind) {
            WorkflowKind.OPEN -> message.startsWith("Android accepted opening ") && message.endsWith(".")
            WorkflowKind.HOME -> message == "Android accepted Home."
            WorkflowKind.BACK -> message == "Android accepted Back."
            WorkflowKind.MAPS -> message.startsWith("Android accepted map search for ")
            WorkflowKind.NAVIGATE -> message.startsWith("Android accepted navigation request to ") && message.endsWith("Route not verified.")
            WorkflowKind.PLAY_QUERY -> message == "Android accepted media search request. Playback outcome not verified."
            WorkflowKind.SCROLL_UP, WorkflowKind.SCROLL_DOWN -> message.startsWith("Android accepted ") &&
                message.contains("scroll", ignoreCase = true)
            WorkflowKind.TAP -> message.startsWith("Android accepted ")
            WorkflowKind.MEDIA, WorkflowKind.SHOW -> false
        }
        return if (accepted) WorkflowReceipt.REQUESTED else WorkflowReceipt.REJECTED
    }
    fun fromMedia(receipt: MediaReceipt): WorkflowReceipt = when {
        !receipt.requested -> WorkflowReceipt.REJECTED
        receipt.audioStateObserved -> WorkflowReceipt.OBSERVED
        else -> WorkflowReceipt.REQUESTED
    }
}
