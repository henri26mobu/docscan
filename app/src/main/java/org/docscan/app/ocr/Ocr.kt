package org.docscan.app.ocr

import android.graphics.Bitmap
import org.docscan.app.pdf.PdfWord

/** Box in bitmap pixels, origin top-left. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

data class Word(val text: String, val box: Box, val conf: Int)

interface OcrEngine {
    suspend fun recognize(bitmap: Bitmap, lang: String): List<Word>
}

/** Drops blank and low-confidence words (Tesseract confidence is 0..100). */
fun filterWords(words: List<Word>, minConf: Int = 50) =
    words.filter { it.text.isNotBlank() && it.conf >= minConf && it.box.right > it.box.left && it.box.bottom > it.box.top }

/** Bitmap-pixel boxes -> page fractions, independent of the resolution the OCR ran at. */
fun toPdfWords(words: List<Word>, bmpWidth: Int, bmpHeight: Int) = words.map {
    PdfWord(it.text.trim(), it.box.left.toFloat() / bmpWidth, it.box.top.toFloat() / bmpHeight,
        it.box.right.toFloat() / bmpWidth, it.box.bottom.toFloat() / bmpHeight)
}
