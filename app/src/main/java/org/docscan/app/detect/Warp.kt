package org.docscan.app.detect

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** Pure-Kotlin perspective rectification and document filters on ARGB int arrays. */
object Warp {
    /** Homography (row-major 3x3, h33 = 1) mapping src[i] -> dst[i], from 4 correspondences. */
    fun homography(src: List<P>, dst: List<P>): DoubleArray {
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val x = src[i].x.toDouble(); val y = src[i].y.toDouble()
            val u = dst[i].x.toDouble(); val v = dst[i].y.toDouble()
            a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        for (c in 0 until 8) { // Gauss-Jordan with partial pivoting
            val p = (c until 8).maxBy { Math.abs(a[it][c]) }
            require(Math.abs(a[p][c]) > 1e-12) { "degenerate quad" }
            val t = a[c]; a[c] = a[p]; a[p] = t
            for (r in 0 until 8) if (r != c) {
                val f = a[r][c] / a[c][c]
                for (k in c..8) a[r][k] -= f * a[c][k]
            }
        }
        return DoubleArray(9) { if (it < 8) a[it][8] / a[it][it] else 1.0 }
    }

    /** Output size from the longest opposite edges, longest side capped to [maxSide]. */
    fun outSize(q: List<P>, maxSide: Int): Pair<Int, Int> {
        fun d(a: P, b: P) = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
        var w = max(d(q[0], q[1]), d(q[3], q[2])); var h = max(d(q[0], q[3]), d(q[1], q[2]))
        val k = maxSide / max(w, h)
        if (k < 1) { w *= k; h *= k }
        return max(1, w.roundToInt()) to max(1, h.roundToInt())
    }

    /** Samples [src] (sw x sh) inside quad [q] (TL,TR,BR,BL, src pixels) into an outW x outH image, bilinear. */
    fun warp(src: IntArray, sw: Int, sh: Int, q: List<P>, outW: Int, outH: Int): IntArray {
        val dst = listOf(P(0f, 0f), P(outW.toFloat(), 0f), P(outW.toFloat(), outH.toFloat()), P(0f, outH.toFloat()))
        val h = homography(dst, q) // output -> source
        val out = IntArray(outW * outH)
        for (j in 0 until outH) for (i in 0 until outW) {
            val x = i + 0.5; val y = j + 0.5
            val d = h[6] * x + h[7] * y + h[8]
            val sx = (h[0] * x + h[1] * y + h[2]) / d - 0.5
            val sy = (h[3] * x + h[4] * y + h[5]) / d - 0.5
            out[j * outW + i] = bilinear(src, sw, sh, sx, sy)
        }
        return out
    }

    private fun bilinear(s: IntArray, w: Int, h: Int, x: Double, y: Double): Int {
        val x0 = Math.floor(x).toInt(); val y0 = Math.floor(y).toInt()
        val fx = x - x0; val fy = y - y0
        fun px(xx: Int, yy: Int) = s[yy.coerceIn(0, h - 1) * w + xx.coerceIn(0, w - 1)]
        val p00 = px(x0, y0); val p10 = px(x0 + 1, y0); val p01 = px(x0, y0 + 1); val p11 = px(x0 + 1, y0 + 1)
        var r = 0xFF
        for (sh in intArrayOf(16, 8, 0)) {
            val v = ((p00 shr sh) and 255) * (1 - fx) * (1 - fy) + ((p10 shr sh) and 255) * fx * (1 - fy) +
                ((p01 shr sh) and 255) * (1 - fx) * fy + ((p11 shr sh) and 255) * fx * fy
            r = (r shl 8) or v.roundToInt().coerceIn(0, 255)
        }
        return r
    }
}
