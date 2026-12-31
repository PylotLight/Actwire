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
    println("Diagnostic retention and redaction checks passed")
}
