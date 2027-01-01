package com.pylotlight.actwire

fun main() {
    var history = ""
    repeat(160) { history = Diagnostics.prepend("event $it", history) }
    check(history.lines() == (159 downTo 10).map { "event $it" })
    check(Diagnostics.prepend("x".repeat(500), "").length == 200)
    check(Diagnostics.outcome("Android accepted opening private-label.") == "Android accepted request")
    check(Diagnostics.outcome("Controls 1/1\n1. private-label") == null)
    check("private-text" !in Diagnostics.failure(IllegalArgumentException("private-text")))
    check(Diagnostics.failure(IllegalStateException("PCM stalled")).startsWith("PCM stalled"))
    check(!Diagnostics.safeTraceText("password 1234"))
    check(!Diagnostics.safeTraceText("send message"))
    check(Diagnostics.safeTraceText("Search"))
    check(Diagnostics.traceText("Line 1\nLine 2") == "Line 1 Line 2")
    check(Diagnostics.traceText("x".repeat(300)).length == 100)
    println("Diagnostic retention and redaction checks passed")
}
