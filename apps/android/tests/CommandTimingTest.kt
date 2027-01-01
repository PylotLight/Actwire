package com.pylotlight.actwire

fun main() {
    var clock = 1_000_000L
    val timing = CommandTiming(clock) { clock }
    clock += 384_000_000
    CommandTiming.during(timing) {
        CommandTiming.scan { clock += 15_000 }
        CommandTiming.rank { clock += 7_000 }
        CommandTiming.rank { clock += 2_000 }
        check("voiceToRequest" !in timing.summary())
        check(CommandTiming.request { clock += 5_000; true })
        check("receipt=0/0" in timing.summary())
        clock += 80_000_000
        timing.verified()
    }
    check(CommandTiming.current == null)
    CommandTiming.request { clock += 1_000_000 }
    check(timing.summary() == "us rank=2/7 scan=1/15 request=1/5 receipt=1/80005 voiceToRequest=384024")
    check(runCatching {
        CommandTiming.during(timing) {
            CommandTiming.request { error("private") }
        }
    }.isFailure)
    check(CommandTiming.current == null && "private" !in timing.summary())
    check("voiceToRequest=384024" in timing.summary())
    println("Monotonic timing, dispatch isolation and verified receipt checks passed")
}
