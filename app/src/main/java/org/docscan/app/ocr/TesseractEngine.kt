package org.docscan.app.ocr

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.ResultIterator
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Offline OCR; traineddata (tessdata_fast, Apache-2.0) ships in assets/tessdata. */
class TesseractEngine(private val ctx: Context) : OcrEngine {
    private val dataDir = File(ctx.filesDir, "tesseract")

    private fun ensureData(lang: String) {
        val dir = File(dataDir, "tessdata").apply { mkdirs() }
        for (l in lang.split('+')) {
            val f = File(dir, "$l.traineddata")
            if (!f.exists()) {
                val tmp = File(dir, "$l.tmp")
                ctx.assets.open("tessdata/$l.traineddata").use { i -> tmp.outputStream().use { i.copyTo(it) } }
                check(tmp.renameTo(f))
            }
        }
    }

    override suspend fun recognize(bitmap: Bitmap, lang: String): List<Word> = withContext(Dispatchers.Default) {
        ensureData(lang)
        val tess = TessBaseAPI()
        try {
            check(tess.init(dataDir.path, lang)) { "tesseract init failed" }
            tess.setImage(bitmap)
            tess.utF8Text // runs the recognition
            val it: ResultIterator = tess.resultIterator ?: return@withContext emptyList()
            val out = ArrayList<Word>()
            it.begin()
            do {
                val r = it.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                out.add(Word(it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD) ?: "",
                    Box(r.left, r.top, r.right, r.bottom), it.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD).toInt()))
            } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
            it.delete()
            out
        } finally {
            tess.recycle()
        }
    }
}
