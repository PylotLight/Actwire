package com.pylotlight.actwire

fun main() {
    val a = OcrLine("Aurora", OcrBounds(20,200,120,238),92)
    val b = a.copy(box=OcrBounds(20,400,120,438))
    val low = OcrLine("Low confidence", OcrBounds(20,500,200,538),40)
    val off = a.copy(box=OcrBounds(-1,0,100,30))
    val forbidden = a.copy(text="Delete")
    val accented = a.copy(text="Mélodie II", box=OcrBounds(20,600,230,640))
    val lines = VisualOcrPolicy.candidates(listOf(a,b,low,off,forbidden,accented),1080,1920)
    check(lines==listOf(a,b,accented))
    check(VisualOcrPolicy.verified(a,listOf(a,b)))
    check(!VisualOcrPolicy.verified(a,listOf(a,a)))
    check(!VisualOcrPolicy.verified(a,listOf(b)))
    check(!VisualOcrPolicy.verified(a,listOf(a.copy(text="Aurora shifted"))))
    check(VisualOcrPolicy.verified(a,listOf(a.copy(box=OcrBounds(22,202,121,240)))))
    check(VisualOcrPolicy.candidates(listOf(a,a.copy(text="Password")),1080,1920).isEmpty())
    check(VisualOcrPolicy.cleanLabel("bad\u202Etext")==null)
    check(OcrBounds(10,20,50,60).scale(100,100,200,300)==OcrBounds(20,60,100,180))
    // Two-line Telegram list. A strong message match cannot outrank a chat title.
    val rows = listOf(OcrBounds(0, 400, 900, 540), OcrBounds(0, 540, 900, 680))
    val title = OcrLine("Example News", OcrBounds(150, 422, 370, 458), 92)
    val preview = OcrLine("Private preview", OcrBounds(150, 478, 650, 513), 99)
    val timestamp = OcrLine("10 AM", OcrBounds(760, 426, 850, 454), 96)
    val second = OcrLine("Example Club", OcrBounds(150, 560, 350, 606), 89)
    val frame = listOf(second, timestamp, preview, title)
    check(VisualOcrPolicy.telegramCandidates(frame, 900, 2000, rows) == listOf(title, second))
    check(VisualOcrPolicy.telegramCandidates(frame + preview.copy(text = "Password"), 900, 2000, rows).isEmpty())
    check(VisualOcrPolicy.telegramCandidates(frame, 900, 2000, emptyList()) ==
        VisualOcrPolicy.candidates(frame, 900, 2000))
    println("OCR candidate bounds, duplicate labels, protected-screen and fresh recheck tests passed")
}
