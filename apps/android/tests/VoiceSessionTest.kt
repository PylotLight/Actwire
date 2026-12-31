package com.pylotlight.actwire
fun main() {
    val e = Endpoint()
    repeat(200) { check(e.frame(100) == Endpoint.Event.IDLE) }
    check(e.frame(950) == Endpoint.Event.IDLE)
    check(e.frame(100) == Endpoint.Event.IDLE)
    fun start() {
        check(e.frame(950) == Endpoint.Event.IDLE)
        check(e.frame(950) == Endpoint.Event.START)
    }
    fun end() {
        repeat(11) { check(e.frame(100) == Endpoint.Event.SPEECH) }
        check(e.frame(100) == Endpoint.Event.END)
        e.reset()
    }
    repeat(3) {
        start()
        repeat(8) { check(e.frame(100) == Endpoint.Event.SPEECH) }
        check(e.frame(950) == Endpoint.Event.SPEECH)
        end()
    }
    start()
    repeat(372) { check(e.frame(950) == Endpoint.Event.SPEECH) }
    check(e.frame(950) == Endpoint.Event.TOO_LONG)
    repeat(50) { check(e.frame(950) == Endpoint.Event.DRAIN) }
    repeat(12) { check(e.frame(100) == Endpoint.Event.DRAIN) }
    start(); end()
    val gate = UtteranceGate()
    check(gate.accept(1)); check(!gate.accept(1)); check(gate.accept(2)); check(!gate.accept(1))
    check(VoiceCommand.parse("Click next.") == VoiceCommand.Click("Click next."))
    check(VoiceCommand.parse("Select Chamber") == VoiceCommand.Click("click Chamber"))
    check(VoiceCommand.parse("Say select two") == VoiceCommand.Type("select two"))
    check(VoiceCommand.parse("Say hello world.") == VoiceCommand.Type("hello world."))
    check(VoiceCommand.parse("type click Next") == VoiceCommand.Type("click Next"))
    check(VoiceCommand.parse("stop listening!") == VoiceCommand.Stop)
    check(VoiceCommand.parse("back.") == VoiceCommand.Back)
    check(VoiceCommand.parse("type") == VoiceCommand.Unknown)
    check(VoiceCommand.parse("type " + "x".repeat(513)) == VoiceCommand.Unknown)
    check(VoiceCommand.parse("please click next") == VoiceCommand.Unknown)
    check(insertText("hello", 5, 5, "world.") == TextInsertion("hello world.", 12))
    check(insertText("before after", 0, 6, "new") == TextInsertion("new after", 3))
    check(insertText("", 0, 0, "Hello.") == TextInsertion("Hello.", 6))
    check(insertText("abc", -1, -1, "x") == null)
    check(insertText("abc", 3, 2, "x") == null)
    println("Neural endpoint, replay guard, and voice grammar regression tests passed")
}
