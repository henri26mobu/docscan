package org.docscan.app.ocr

import org.junit.Assert.*
import org.junit.Test

class OcrTest {
    private fun w(t: String, c: Int, l: Int = 10, r: Int = 50) = Word(t, Box(l, 20, r, 40), c)

    @Test fun filtersBlankLowConfAndEmptyBoxes() {
        val out = filterWords(listOf(w("ok", 90), w("  ", 99), w("bad", 10), w("flat", 90, 5, 5)))
        assertEquals(listOf("ok"), out.map { it.text })
    }

    @Test fun convertsToPageFractions() {
        val p = toPdfWords(listOf(w(" mot ", 90, 100, 200)), 1000, 100).single()
        assertEquals("mot", p.text)
        assertEquals(0.1f, p.left, 1e-6f); assertEquals(0.2f, p.right, 1e-6f)
        assertEquals(0.2f, p.top, 1e-6f); assertEquals(0.4f, p.bottom, 1e-6f)
    }
}
