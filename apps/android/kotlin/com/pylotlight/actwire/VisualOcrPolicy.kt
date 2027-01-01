package com.pylotlight.actwire

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal data class OcrBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right-left
    val height get() = bottom-top
    fun inside(width: Int, height: Int) = left >= 0 && top >= 0 && right <= width && bottom <= height && this.width > 1 && this.height > 1
    // Pixel recheck tolerates a small OCR segmentation variation, not a moved row.
    fun near(other: OcrBounds): Boolean =
        abs(left-other.left)<=8 && abs(top-other.top)<=8 && abs(right-other.right)<=8 && abs(bottom-other.bottom)<=8
    fun scale(fromWidth: Int, fromHeight: Int, toWidth: Int, toHeight: Int): OcrBounds =
        OcrBounds(left*toWidth/fromWidth, top*toHeight/fromHeight,
            (right*toWidth+fromWidth-1)/fromWidth, (bottom*toHeight+fromHeight-1)/fromHeight)
}
internal data class OcrLine(val text: String, val box: OcrBounds, val confidence: Int)
internal object VisualOcrPolicy {
    private val secret = Regex("password|passcode|verification code|one.time|credit card|card number|cvv|security code|payment|checkout|sign in|log in|login", RegexOption.IGNORE_CASE)
    fun safeFrame(lines: List<OcrLine>) = lines.none { secret.containsMatchIn(it.text) }
    fun cleanLabel(text: String): String? {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        return clean.takeIf { it.length in 2..100 && it.none { c -> Character.isISOControl(c) || Character.getType(c)==Character.FORMAT.toInt() } &&
            it.any(Char::isLetterOrDigit) && !secret.containsMatchIn(it) }
    }
    fun candidates(lines: List<OcrLine>, width: Int, height: Int): List<OcrLine> {
        if (!safeFrame(lines)) return emptyList()
        return lines.mapNotNull { line ->
            val t = cleanLabel(line.text) ?: return@mapNotNull null
            if (line.confidence < 70 || !line.box.inside(width,height) || NavigationPolicy.consequential(t)) return@mapNotNull null
            OcrLine(t,line.box,line.confidence)
        }.distinctBy { it.box }.sortedWith(compareBy<OcrLine> { it.box.top }.thenBy { it.box.left }).take(40)
    }
    // Telegram's two-line chat cells have an avatar, a leading title and a
    // trailing timestamp. Keep the original OCR box for review and recheck.
    fun telegramCandidates(lines: List<OcrLine>, width: Int, height: Int, rows: List<OcrBounds>): List<OcrLine> {
        if (!safeFrame(lines)) return emptyList()
        val wide = rows.filter { it.width >= width * 3 / 4 && it.height in 1..height / 4 }
        if (wide.size < 2) return candidates(lines, width, height)
        val first = wide.minOf { it.top }
        val titles = lines.filter { line ->
            val box = line.box
            if (box.bottom <= first) return@filter true // header and folder tabs
            val center = (box.top + box.bottom) / 2
            val row = wide.singleOrNull { center in it.top until it.bottom } ?: return@filter false
            row.inside(width, height) && box.top >= row.top &&
                center < row.top + row.height / 2 && box.bottom <= row.top + row.height * 3 / 5 &&
                box.left - row.left in row.width / 10..row.width / 3 && box.right <= row.right
        }
        return candidates(titles, width, height)
    }

    fun verified(original: OcrLine, fresh: List<OcrLine>): Boolean =
        fresh.count { EverydayPolicy.normLabel(it.text)==EverydayPolicy.normLabel(original.text) && original.box.near(it.box) }==1
}
