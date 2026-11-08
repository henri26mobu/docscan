package org.docscan.app.pdf

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale

/** A word box as fractions (0..1) of the displayed page, origin top-left. */
data class PdfWord(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** [jpeg] is embedded as-is (DCTDecode, no recompression). [words] = invisible searchable text. */
class PdfPage(val jpeg: ByteArray, val words: List<PdfWord> = emptyList())

/**
 * Minimal multi-page PDF 1.4 writer: one JPEG per page + optional invisible text (render mode 3).
 *
 * shortcut: text uses the standard Helvetica font with WinAnsi (cp1252): accents and Western
 * European text are searchable/extractable, anything else (CJK, Cyrillic, Greek) becomes '?'.
 * Word width is estimated (0.5 em/char), so selection highlights are approximate; upgrade to an
 * embedded CIDFont + ToUnicode if other scripts or exact highlights are needed.
 */
object PdfWriter {
    private const val A4_W = 595.276f
    private const val A4_H = 841.89f
    private const val FALLBACK_DPI = 150f

    // EXIF orientation -> displayed (X, Yd-down) as xu*u + xv*v + xc / yu*u + yv*v + yc of stored (u, v)
    private val ORIENT = arrayOf(
        intArrayOf(1, 0, 0, 0, 1, 0), intArrayOf(-1, 0, 1, 0, 1, 0), intArrayOf(-1, 0, 1, 0, -1, 1),
        intArrayOf(1, 0, 0, 0, -1, 1), intArrayOf(0, 1, 0, 1, 0, 0), intArrayOf(0, -1, 1, 1, 0, 0),
        intArrayOf(0, -1, 1, -1, 0, 1), intArrayOf(0, 1, 0, -1, 0, 1),
    )

    /** cm matrix [a b c d e f] mapping the PDF unit-square image to the displayed unit square. */
    fun orientationMatrix(o: Int): IntArray {
        val t = ORIENT[o - 1]
        return intArrayOf(t[0], -t[3], -t[1], t[4], t[1] + t[2], 1 - t[4] - t[5])
    }

    /** Page size in points for a displayed image of [w] x [h] px: A4 when close to A4, else 150 dpi. */
    fun pageSize(w: Int, h: Int): Pair<Float, Float> {
        val ratio = maxOf(w, h).toFloat() / minOf(w, h)
        return if (Math.abs(ratio - A4_H / A4_W) < 0.03f) (if (w <= h) A4_W to A4_H else A4_H to A4_W)
        else (w * 72f / FALLBACK_DPI) to (h * 72f / FALLBACK_DPI)
    }

    fun write(count: Int, page: (Int) -> PdfPage, out: OutputStream) {
        val offsets = ArrayList<Long>()
        var pos = 0L
        fun put(b: ByteArray) { out.write(b); pos += b.size }
        fun put(s: String) = put(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(n: Int, body: String) { offsets.add(pos); check(offsets.size == n); put("$n 0 obj\n$body\nendobj\n") }
        fun f(v: Float) = String.format(Locale.US, "%.2f", v)

        put("%PDF-1.4\n"); put(byteArrayOf(0x25, 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), 0x0A))
        val fontObj = 3 + 3 * count
        obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        obj(2, "<< /Type /Pages /Count $count /Kids [${(0 until count).joinToString(" ") { "${3 + 3 * it} 0 R" }}] >>")
        for (i in 0 until count) {
            val p = page(i)
            val info = parseJpeg(p.jpeg)
            val swap = info.orientation >= 5
            val (dw, dh) = if (swap) info.height to info.width else info.width to info.height
            val (pw, ph) = pageSize(dw, dh)
            val m = orientationMatrix(info.orientation)
            val c = ByteArrayOutputStream()
            c.write("q ${f(pw * m[0])} ${f(ph * m[1])} ${f(pw * m[2])} ${f(ph * m[3])} ${f(pw * m[4])} ${f(ph * m[5])} cm /Im0 Do Q\n"
                .toByteArray(Charsets.ISO_8859_1))
            if (p.words.isNotEmpty()) c.write(textLayer(p.words, pw, ph))
            val content = c.toByteArray()
            val n = 3 + 3 * i
            obj(n, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${f(pw)} ${f(ph)}] " +
                "/Resources << /XObject << /Im0 ${n + 2} 0 R >> /Font << /F1 $fontObj 0 R >> >> /Contents ${n + 1} 0 R >>")
            offsets.add(pos)
            put("${n + 1} 0 obj\n<< /Length ${content.size} >>\nstream\n"); put(content); put("\nendstream\nendobj\n")
            offsets.add(pos)
            put("${n + 2} 0 obj\n<< /Type /XObject /Subtype /Image /Width ${info.width} /Height ${info.height} " +
                "/ColorSpace /${if (info.components == 1) "DeviceGray" else "DeviceRGB"} /BitsPerComponent 8 " +
                "/Filter /DCTDecode /Length ${p.jpeg.size} >>\nstream\n")
            put(p.jpeg); put("\nendstream\nendobj\n")
        }
        obj(fontObj, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        val xref = pos
        put("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) put(String.format(Locale.US, "%010d 00000 n \n", o))
        put("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }

    private fun textLayer(words: List<PdfWord>, pw: Float, ph: Float): ByteArray {
        val o = ByteArrayOutputStream()
        fun s(x: String) = o.write(x.toByteArray(Charsets.ISO_8859_1))
        s("BT 3 Tr\n")
        for (w in words) {
            val bytes = w.text.trim().toByteArray(charset("windows-1252"))
            if (bytes.isEmpty()) continue
            val size = ((w.bottom - w.top) * ph).coerceAtLeast(1f)
            val boxW = (w.right - w.left) * pw
            val tz = (boxW / (bytes.size * 0.5f * size) * 100f).coerceIn(10f, 1000f)
            s(String.format(Locale.US, "/F1 %.2f Tf %.1f Tz 1 0 0 1 %.2f %.2f Tm (", size, tz, w.left * pw, (1f - w.bottom) * ph + size * 0.2f))
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                if (v == '('.code || v == ')'.code || v == '\\'.code) s("\\${v.toChar()}")
                else if (v in 32..126) o.write(v) else s(String.format("\\%03o", v))
            }
            s(") Tj\n")
        }
        s("ET\n")
        return o.toByteArray()
    }
}
