package org.docscan.app.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.BitmapFactory
import android.graphics.Matrix
import kotlinx.coroutines.runBlocking
import org.docscan.app.ocr.TesseractEngine
import org.docscan.app.ocr.filterWords
import org.docscan.app.ocr.toPdfWords
import org.docscan.app.decodeBounded
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

private const val OCR_MAX_SIDE = 2600 // bigger = slower; boxes are fractions so any size works

/** Blocking: call off the main thread. [progress] gets (pagesDone, total). */
fun exportPdf(ctx: Context, files: List<File>, ocr: Boolean, wm: WatermarkSpec?, out: OutputStream, progress: (Int, Int) -> Unit) {
    val engine = if (ocr) TesseractEngine(ctx) else null
    progress(0, files.size)
    PdfWriter.write(files.size, { i ->
        val jpeg = files[i].readBytes()
        val words = engine?.let { runBlocking { ocrPage(it, jpeg) } } ?: emptyList() // OCR on the clean page
        val page = if (wm != null) watermarked(files[i], wm) else jpeg
        progress(i + 1, files.size)
        PdfPage(page, words)
    }, out)
}

private suspend fun ocrPage(engine: TesseractEngine, jpeg: ByteArray): List<PdfWord> {
    val info = parseJpeg(jpeg)
    var sample = 1
    while (maxOf(info.width, info.height) / (sample * 2) >= OCR_MAX_SIDE) sample *= 2
    val raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return emptyList()
    val m = Matrix().apply {
        when (info.orientation) {
            2 -> postScale(-1f, 1f); 3 -> postRotate(180f); 4 -> postScale(1f, -1f)
            5 -> { postRotate(90f); postScale(-1f, 1f) }; 6 -> postRotate(90f)
            7 -> { postRotate(270f); postScale(-1f, 1f) }; 8 -> postRotate(270f)
        }
    }
    val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    return toPdfWords(filterWords(engine.recognize(bmp, "eng+fra")), bmp.width, bmp.height)
}

/** The page re-encoded (JPEG q90, EXIF already applied) with the watermark drawn on it; the source file is untouched. */
fun watermarked(f: File, wm: WatermarkSpec): ByteArray {
    val bmp = decodeBounded(f, 3000).copy(Bitmap.Config.ARGB_8888, true)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GRAY; alpha = (wm.alpha * 255).toInt().coerceIn(0, 255)
        textSize = wm.sizeFrac * bmp.width; textAlign = Paint.Align.CENTER
    }
    val dy = -(paint.ascent() + paint.descent()) / 2
    val c = Canvas(bmp)
    for (p in Watermark.placements(wm.mode, bmp.width, bmp.height, paint.measureText(wm.text), paint.descent() - paint.ascent())) {
        c.save(); c.translate(p.x, p.y); c.rotate(p.angle); c.drawText(wm.text, 0f, dy, paint); c.restore()
    }
    return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it); bmp.recycle() }.toByteArray()
}
