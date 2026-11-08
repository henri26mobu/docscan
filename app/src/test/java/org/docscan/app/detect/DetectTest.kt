package org.docscan.app.detect

import org.junit.Assert.*
import org.junit.Test

class DetectTest {
    @Test fun letterboxLandscape() {
        val lb = DocQuadMath.letterbox(1000, 500)
        assertEquals(0.256f, lb.scale, 1e-6f)
        assertEquals(256, lb.newW); assertEquals(128, lb.newH)
        assertEquals(0f, lb.offX, 0f); assertEquals(64f, lb.offY, 0f)
    }

    @Test fun inverseLetterboxRoundTrip() {
        val lb = DocQuadMath.letterbox(3000, 4000)
        val p = DocQuadMath.toImage(P(lb.offX + 100f * lb.scale, lb.offY + 200f * lb.scale), lb)
        assertEquals(100f, p.x, 1e-3f); assertEquals(200f, p.y, 1e-3f)
    }

    @Test fun decodeArgmaxAndCoordinates() {
        val n = DocQuadMath.HM * DocQuadMath.HM
        val heat = FloatArray(4 * n) { -10f }
        val cells = listOf(10 to 12, 50 to 12, 50 to 50, 10 to 50) // (ix, iy)
        cells.forEachIndexed { c, (ix, iy) -> heat[c * n + iy * 64 + ix] = 5f }
        val lb = DocQuadMath.letterbox(256, 256) // identity
        val (pts, conf) = DocQuadMath.decode(heat, lb)
        assertEquals((10 + 0.5f) * 4, pts[0].x, 1e-4f); assertEquals((12 + 0.5f) * 4, pts[0].y, 1e-4f)
        assertEquals((50 + 0.5f) * 4, pts[2].x, 1e-4f)
        assertTrue(conf.all { it > 0.99f })
        assertNotNull(DocQuadMath.validate(pts, conf, 256, 256))
    }

    @Test fun orderCornersFromShuffled() {
        val tl = P(10f, 10f); val tr = P(100f, 20f); val br = P(95f, 150f); val bl = P(5f, 140f)
        assertEquals(listOf(tl, tr, br, bl), DocQuadMath.orderCorners(listOf(br, tl, bl, tr)))
    }

    @Test fun validateRejectsBowtieLowConfAndTiny() {
        val ok = floatArrayOf(.9f, .9f, .9f, .9f)
        val sq = listOf(P(0f, 0f), P(100f, 0f), P(100f, 100f), P(0f, 100f))
        assertNotNull(DocQuadMath.validate(sq, ok, 100, 100))
        assertNull(DocQuadMath.validate(sq, floatArrayOf(.9f, .2f, .9f, .9f), 100, 100))
        assertNull(DocQuadMath.validate(sq, ok, 1000, 1000)) // 10% ok -> 1% of 1000x1000 rejected
        assertFalse(DocQuadMath.isConvex(listOf(P(0f, 0f), P(100f, 100f), P(100f, 0f), P(0f, 100f))))
    }

    @Test fun homographyMapsCorners() {
        val s = listOf(P(0f, 0f), P(10f, 0f), P(10f, 10f), P(0f, 10f))
        val d = listOf(P(1f, 2f), P(30f, 5f), P(25f, 40f), P(-3f, 33f))
        val h = Warp.homography(s, d)
        for (i in 0 until 4) {
            val x = s[i].x; val y = s[i].y
            val w = h[6] * x + h[7] * y + 1
            assertEquals(d[i].x.toDouble(), (h[0] * x + h[1] * y + h[2]) / w, 1e-6)
            assertEquals(d[i].y.toDouble(), (h[3] * x + h[4] * y + h[5]) / w, 1e-6)
        }
    }

    @Test fun warpExtractsRectangle() {
        val w = 100; val h = 80
        val src = IntArray(w * h) { val x = it % w; val y = it / w; (0xFF shl 24) or (x shl 8) or y } // G=x, B=y
        val q = listOf(P(20f, 10f), P(60f, 10f), P(60f, 50f), P(20f, 50f))
        val out = Warp.warp(src, w, h, q, 40, 40)
        val p = out[5 * 40 + 7] // output (7,5) centre 7.5,5.5 -> src (27.5,15.5)
        assertEquals(27.5, ((p shr 8) and 255).toDouble(), 1.0)
        assertEquals(15.5, (p and 255).toDouble(), 1.0)
    }

    @Test fun warpPerspectiveKeepsInsideColour() {
        val w = 100; val h = 100
        val red = (0xFF shl 24) or (200 shl 16)
        val src = IntArray(w * h) { if (it % w in 20..79 && it / w in 20..79) red else -1 }
        val q = listOf(P(22f, 24f), P(78f, 20f), P(76f, 78f), P(24f, 76f)) // inside the red square
        assertTrue(Warp.warp(src, w, h, q, 30, 30).all { it == red })
    }

    @Test fun blackWhiteKeepsTextOnUnevenBackground() {
        val w = 64; val h = 64
        val px = IntArray(w * h) { val g = 150 + (it % w); (0xFF shl 24) or (g shl 16) or (g shl 8) or g } // gradient bg
        px[32 * w + 32] = 0xFF303030.toInt()
        val bw = Filters.blackWhite(px, w, h)
        assertEquals(0xFF000000.toInt(), bw[32 * w + 32])
        assertEquals(-1, bw[10 * w + 10]); assertEquals(-1, bw[50 * w + 60])
    }
}
