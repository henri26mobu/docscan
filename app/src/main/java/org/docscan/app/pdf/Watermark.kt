package org.docscan.app.pdf

import kotlin.math.atan2

enum class WmMode(val label: String) { CENTER("Centre"), DIAGONAL("Diagonale"), MOSAIC("Mosaïque") }

/** [sizeFrac] = text height as a fraction of the page width; [alpha] 0..1. */
data class WatermarkSpec(val text: String, val sizeFrac: Float, val alpha: Float, val mode: WmMode)

/** Text centre in pixels and rotation in degrees (clockwise, Canvas convention). */
data class WmPlacement(val x: Float, val y: Float, val angle: Float)

/** Pure placement of a [textW] x [textH] watermark on a [w] x [h] page. */
object Watermark {
    private const val MOSAIC_ANGLE = -30f

    fun placements(mode: WmMode, w: Int, h: Int, textW: Float, textH: Float): List<WmPlacement> {
        require(textW > 0 && textH > 0) { "empty text" }
        return when (mode) {
            WmMode.CENTER -> listOf(WmPlacement(w / 2f, h / 2f, 0f))
            WmMode.DIAGONAL -> listOf(WmPlacement(w / 2f, h / 2f, -Math.toDegrees(atan2(h.toDouble(), w.toDouble())).toFloat()))
            WmMode.MOSAIC -> {
                val sx = textW * 1.5f; val sy = textH * 4f
                val out = ArrayList<WmPlacement>()
                var row = 0; var y = sy / 2
                while (y < h) {
                    var x = if (row % 2 == 0) sx / 2 else sx
                    while (x < w) { out += WmPlacement(x, y, MOSAIC_ANGLE); x += sx }
                    y += sy; row++
                }
                out.ifEmpty { listOf(WmPlacement(w / 2f, h / 2f, MOSAIC_ANGLE)) }
            }
        }
    }
}
