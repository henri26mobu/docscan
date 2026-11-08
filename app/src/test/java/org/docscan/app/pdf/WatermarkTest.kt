package org.docscan.app.pdf

import org.junit.Assert.*
import org.junit.Test

class WatermarkTest {
    @Test fun centerIsOneUnrotated() {
        assertEquals(listOf(WmPlacement(300f, 400f, 0f)), Watermark.placements(WmMode.CENTER, 600, 800, 100f, 20f))
    }

    @Test fun diagonalFollowsPageDiagonal() {
        val p = Watermark.placements(WmMode.DIAGONAL, 600, 800, 100f, 20f).single()
        assertEquals(300f, p.x, 0f); assertEquals(400f, p.y, 0f)
        assertEquals(-53.13f, p.angle, 0.01f) // atan2(800, 600), counter-clockwise
    }

    @Test fun mosaicCoversPageStaggeredAndInside() {
        val ps = Watermark.placements(WmMode.MOSAIC, 600, 800, 100f, 20f)
        assertTrue(ps.size > 20)
        assertTrue(ps.all { it.x in 0f..600f && it.y in 0f..800f && it.angle == -30f })
        assertEquals(ps.size, ps.toSet().size)
        val rows = ps.groupBy { it.y }.values.toList()
        assertNotEquals(rows[0][0].x, rows[1][0].x, 0f) // odd rows are shifted
    }

    @Test fun mosaicOnTinyPageStillPlacesOne() {
        assertEquals(1, Watermark.placements(WmMode.MOSAIC, 10, 10, 500f, 100f).size)
    }

    @Test(expected = IllegalArgumentException::class) fun emptyTextRejected() {
        Watermark.placements(WmMode.CENTER, 10, 10, 0f, 5f)
    }
}
