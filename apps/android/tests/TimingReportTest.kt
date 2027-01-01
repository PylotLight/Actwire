package com.pylotlight.actwire

fun main() {
    val events = """
2027-01-01 12:00:01.000  Capture 1 +400ms • id=1 us rank=2/7000 scan=1/15000 request=1/5000 receipt=1/80005 voiceToRequest=384024
2027-01-01 12:00:02.000  Capture 1 +500ms • id=2 us rank=1/2000 scan=1/21000 request=1/9000 receipt=0/0 voiceToRequest=450000
2027-01-01 12:00:03.000  Candidate private name • score=100
2027-01-01 12:00:04.000  Capture 1 +600ms • id=3 us rank=1/3000 scan=0/0 request=0/0 receipt=0/0
""".trimIndent()
    val summary = TimingReport.summarize(events)
    check("3 completed timing samples; 2 requests; 1 observed receipts" in summary)
    check("384.0 / 450.0 ms (n=2)" in summary)
    check("private name" !in summary && "2027-01-01" !in summary)
    check("No command timing samples yet" in TimingReport.summarize("Candidate private name"))
    println("Redacted timing aggregate and percentile tests passed")
}
