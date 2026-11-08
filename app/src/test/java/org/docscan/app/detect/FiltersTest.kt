package org.docscan.app.detect

import org.junit.Assert.assertTrue
import org.junit.Test

class FiltersTest {
    private val w = 240; private val h = 320

    /** Paper lit from left (bright) to right (dark, 45%), with a dark text bar. */
    private fun page(): IntArray = IntArray(w * h) {
        val x = it % w; val y = it / w
        val light = 1.0 - 0.55 * x / w
        val text = y in 100..102 && x in 60..180 // 3 px stroke, like real text; the paper estimate window is 5 px at this scale
        val v = ((if (text) 40 else 235) * light).toInt().coerceIn(0, 255)
        (0xFF shl 24) or (v shl 16) or ((v * 0.95).toInt() shl 8) or (v * 0.85).toInt() // warm cast
    }

    private fun g(p: Int) = (p shr 8) and 255
    private fun spread(px: IntArray, xs: IntRange, y: Int) = xs.map { g(px[y * w + it]) }.let { it.max() - it.min() }

    @Test fun grayFlattensIlluminationAndKeepsText() {
        val out = Filters.gray(page(), w, h)
        assertTrue("paper left bright", g(out[20 * w + 10]) > 225)
        assertTrue("paper right bright", g(out[20 * w + 230]) > 225)
        assertTrue("text dark", g(out[101 * w + 120]) < 90)
        assertTrue("paper flat across the page", spread(out, 10..230, 250) < 25)
    }

    @Test fun colorRemovesCast() {
        val out = Filters.color(page(), w, h)
        val p = out[250 * w + 120]
        val r = (p shr 16) and 255; val b = p and 255
        assertTrue("neutral paper (r=$r b=$b)", kotlin.math.abs(r - b) < 25 && r > 220)
    }

    @Test fun blackWhiteIsCleanOnShadow() {
        val out = Filters.blackWhite(page(), w, h)
        assertTrue("shadow side is white", g(out[20 * w + 230]) > 245)
        assertTrue("text is black", g(out[101 * w + 120]) < 20)
    }

    @Test fun blankPageStaysClean() {
        val px = IntArray(w * h) { 0xFFE0E0E0.toInt() }
        assertTrue(Filters.gray(px, w, h).all { g(it) in 200..255 })
        assertTrue(Filters.blackWhite(px, w, h).all { g(it) > 245 })
    }
}
