package com.pylotlight.actwire

internal data class OcrBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    fun inside(width: Int, height: Int) = left >= 0 && top >= 0 && right <= width && bottom <= height && this.width > 1 && this.height > 1
    fun near(other: OcrBounds): Boolean =
        Native.ocrBoundsNear(left, top, right, bottom, other.left, other.top, other.right, other.bottom)
    fun scale(fromWidth: Int, fromHeight: Int, toWidth: Int, toHeight: Int): OcrBounds =
        OcrBounds(left * toWidth / fromWidth, top * toHeight / fromHeight,
            (right * toWidth + fromWidth - 1) / fromWidth, (bottom * toHeight + fromHeight - 1) / fromHeight)
}
internal data class OcrLine(val text: String, val box: OcrBounds, val confidence: Int)

/** Thin adapter delegating OCR filtering & secret checks to Blood (`pkg/core/ocr_telegram.blood`). */
internal object VisualOcrPolicy {
    fun safeFrame(lines: List<OcrLine>): Boolean = lines.none { Native.callBool(13, it.text) }
    fun cleanLabel(text: String): String? = Native.callTx(6, text, 512).takeIf { it.isNotEmpty() }
    fun candidates(lines: List<OcrLine>, width: Int, height: Int): List<OcrLine> {
        if (!safeFrame(lines)) return emptyList()
        return lines.mapNotNull { line ->
            val t = cleanLabel(line.text) ?: return@mapNotNull null
            if (line.confidence < 70 || !line.box.inside(width, height) || NavigationPolicy.consequential(t)) return@mapNotNull null
            OcrLine(t, line.box, line.confidence)
        }.distinctBy { it.box }.sortedWith(compareBy<OcrLine> { it.box.top }.thenBy { it.box.left }).take(40)
    }
    fun telegramCandidates(lines: List<OcrLine>, width: Int, height: Int, rows: List<OcrBounds>): List<OcrLine> {
        if (!safeFrame(lines)) return emptyList()
        val wide = rows.filter { it.width >= width * 3 / 4 && it.height in 1..height / 4 }
        if (wide.size < 2) return candidates(lines, width, height)
        val first = wide.minOf { it.top }
        val titles = lines.filter { line ->
            val box = line.box
            if (box.bottom <= first) return@filter true
            val center = (box.top + box.bottom) / 2
            val row = wide.singleOrNull { center in it.top until it.bottom } ?: return@filter false
            row.inside(width, height) && box.top >= row.top &&
                center < row.top + row.height / 2 && box.bottom <= row.top + row.height * 3 / 5 &&
                box.left - row.left in row.width / 10..row.width / 3 && box.right <= row.right
        }
        return candidates(titles, width, height)
    }
    fun verified(original: OcrLine, fresh: List<OcrLine>): Boolean =
        fresh.count { EverydayPolicy.normLabel(it.text) == EverydayPolicy.normLabel(original.text) && original.box.near(it.box) } == 1
}
