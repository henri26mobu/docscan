package org.docscan.app.detect

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

data class P(val x: Float, val y: Float)

/** Letterbox of a w x h image into a SxS square: scale, offsets and scaled size. */
data class Letterbox(val scale: Float, val offX: Float, val offY: Float, val newW: Int, val newH: Int)

/** Pure (Android-free) pre/post-processing for DocQuadNet-256. */
object DocQuadMath {
    const val S = 256
    const val HM = 64
    const val MIN_CONF = 0.5f

    fun letterbox(w: Int, h: Int): Letterbox {
        val s = min(S.toFloat() / w, S.toFloat() / h)
        val nw = (w * s).roundToInt().coerceIn(1, S)
        val nh = (h * s).roundToInt().coerceIn(1, S)
        return Letterbox(s, (S - nw) / 2f, (S - nh) / 2f, nw, nh)
    }

    fun sigmoid(v: Float) = 1f / (1f + exp(-v))

    /** Index of the max of heat[off until off+n] (relative to off). */
    fun argmax(heat: FloatArray, off: Int, n: Int = HM * HM): Int {
        var best = 0
        for (i in 1 until n) if (heat[off + i] > heat[off + best]) best = i
        return best
    }

    /** Heatmap cell -> position in the 256 input (cell centre, stride 4). */
    fun cellTo256(ix: Int, iy: Int) = P((ix + 0.5f) * 4f, (iy + 0.5f) * 4f)

    /** Inverse of the letterbox: 256-space point -> source image pixels. */
    fun toImage(p: P, lb: Letterbox) = P((p.x - lb.offX) / lb.scale, (p.y - lb.offY) / lb.scale)

    /** heat = flat [4][64][64]. Returns corners in image pixels (model order) and confidences. */
    fun decode(heat: FloatArray, lb: Letterbox): Pair<List<P>, FloatArray> {
        val conf = FloatArray(4)
        val pts = List(4) { c ->
            val off = c * HM * HM
            val a = argmax(heat, off)
            conf[c] = sigmoid(heat[off + a])
            toImage(cellTo256(a % HM, a / HM), lb)
        }
        return pts to conf
    }

    /** TL, TR, BR, BL from any order, by geometry (sums/differences of coordinates). */
    fun orderCorners(p: List<P>): List<P> {
        val tl = p.minBy { it.x + it.y }
        val br = p.maxBy { it.x + it.y }
        val tr = p.minBy { it.y - it.x }
        val bl = p.maxBy { it.y - it.x }
        return listOf(tl, tr, br, bl)
    }

    fun area(q: List<P>): Float {
        var a = 0f
        for (i in 0 until 4) { val p = q[i]; val n = q[(i + 1) % 4]; a += p.x * n.y - n.x * p.y }
        return abs(a) / 2f
    }

    fun isConvex(q: List<P>): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val a = q[i]; val b = q[(i + 1) % 4]; val c = q[(i + 2) % 4]
            val cr = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = if (cr > 0) 1 else if (cr < 0) -1 else return false
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    /** Ordered quad if all corners are confident, distinct, convex and cover >= 5% of the image; else null. */
    fun validate(pts: List<P>, conf: FloatArray, w: Int, h: Int): List<P>? {
        if (conf.any { it < MIN_CONF }) return null
        val q = orderCorners(pts)
        if (q.toSet().size < 4 || !isConvex(q) || area(q) < 0.05f * w * h) return null
        return q
    }
}
