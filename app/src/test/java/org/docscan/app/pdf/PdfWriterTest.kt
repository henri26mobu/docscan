package org.docscan.app.pdf

import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class PdfWriterTest {
    private fun jpeg(w: Int, h: Int): ByteArray {
        val o = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "jpg", o)
        return o.toByteArray()
    }

    private fun build(pages: List<PdfPage>) = ByteArrayOutputStream().also { PdfWriter.write(pages.size, { i -> pages[i] }, it) }.toByteArray()

    @Test fun twoPagesRoundTripWithInvisibleText() {
        val a4 = jpeg(1240, 1754)
        val pdf = build(listOf(
            PdfPage(a4, listOf(PdfWord("Café", 0.1f, 0.1f, 0.3f, 0.12f), PdfWord("(très)", 0.4f, 0.1f, 0.6f, 0.12f))),
            PdfPage(jpeg(800, 400), listOf(PdfWord("été\\", 0.1f, 0.2f, 0.3f, 0.25f))),
        ))
        // structure: header, xref offsets point at "N 0 obj", embedded JPEG untouched
        val s = String(pdf, Charsets.ISO_8859_1)
        assertTrue(s.startsWith("%PDF-1.4"))
        val xrefPos = s.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(s.substring(xrefPos).startsWith("xref\n0 10\n"))
        s.substring(xrefPos).lines().drop(3).take(9).forEachIndexed { i, l ->
            assertTrue(s.substring(l.substring(0, 10).toInt()).startsWith("${i + 1} 0 obj"))
        }
        assertTrue(s.contains("/Filter /DCTDecode"))
        assertTrue(String(pdf, Charsets.ISO_8859_1).contains(String(a4, Charsets.ISO_8859_1)))
        Loader.loadPDF(pdf).use { doc ->
            assertEquals(2, doc.numberOfPages)
            val p1 = doc.getPage(0).mediaBox
            assertEquals(595.276f, p1.width, 0.01f) // A4-like image -> A4
            assertTrue(doc.getPage(1).mediaBox.width > doc.getPage(1).mediaBox.height)
            val t = PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(doc)
            assertTrue(t, t.contains("Café") && t.contains("(très)"))
            assertTrue(PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(doc).contains("été\\"))
        }
    }

    @Test fun exifOrientationSwapsPageAndParses() {
        // insert a minimal EXIF APP1 (big endian, orientation 6) after SOI
        val j = jpeg(400, 200)
        val tiff = byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)
        val body = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte()) + body
        val rot = j.copyOfRange(0, 2) + app1 + j.copyOfRange(2, j.size)
        assertEquals(6, parseJpeg(rot).orientation)
        Loader.loadPDF(build(listOf(PdfPage(rot)))).use { assertTrue(it.getPage(0).mediaBox.height > it.getPage(0).mediaBox.width) }
    }

    @Test fun orientationMatrixMapsCorners() {
        // orientation 6: stored top-left (PDF-space 0,1) must land at displayed top-right (1,1)
        val m = PdfWriter.orientationMatrix(6)
        fun map(x: Int, y: Int) = (m[0] * x + m[2] * y + m[4]) to (m[1] * x + m[3] * y + m[5])
        assertEquals(1 to 1, map(0, 1))
        assertEquals(listOf(1, 0, 0, 1, 0, 0), PdfWriter.orientationMatrix(1).toList())
    }
}
