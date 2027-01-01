package com.pylotlight.actwire

fun main() {
    check(SpeechFrame.event(2 + 16 + 32) == SpeechFrame.START)
    check(SpeechFrame.event(3 + 32) != SpeechFrame.END)
    check(SpeechFrame.event(4 + 32) == SpeechFrame.END)
    for (bad in listOf(-1, 0, 4, 4 + 16 + 32, 8 + 32, 12, 64)) {
        check(runCatching { SpeechFrame.event(bad) }.isFailure)
    }
    println("Only a valid final decode can reach dispatch")
}
