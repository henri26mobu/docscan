package org.docscan.app.detect

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Document filters on ARGB int arrays. Common idea: estimate the paper (illumination) with a large
 * morphological closing + blur on a ~300 px copy, divide it out (removes shadows and colour cast),
 * apply a tone curve, then sharpen lightly. Constants were tuned on one real phone photo.
 * shortcut: fixed tuning, no per-page adaptation; revisit with more real photos.
 */
object Filters {
    private fun lum(p: Int) = (((p shr 16) and 255) * 299 + ((p shr 8) and 255) * 587 + (p and 255) * 114) / 1000

    /**
     * Tone curve fitted (black 60, white 248, gamma 2.0) so a page's tones match a reference scanner app's output
     * on the same photo (mean error ~2/255). Input is paper-normalised, paper = 255.
     * shortcut: fitted on one photo; revisit with more pages.
     */
    private fun curve(n: Int): Int {
        val t = ((n - 60) / 188f).coerceIn(0f, 1f)
        return (255f * t * t).roundToInt()
    }

    /** Colour page: per-channel paper normalisation, tone curve, light unsharp mask. */
    fun color(px: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(px.size) { 0xFF shl 24 }
        for (c in 0 until 3) {
            val s = sharpen(normalised(ByteArray(px.size) { ((px[it] shr (16 - 8 * c)) and 255).toByte() }, w, h), w, h)
            for (i in px.indices) out[i] = out[i] or ((s[i].toInt() and 255) shl (16 - 8 * c))
        }
        return out
    }

    /** Grey page: luminance, paper normalisation, tone curve, light unsharp mask. */
    fun gray(px: IntArray, w: Int, h: Int): IntArray {
        val s = sharpen(normalised(ByteArray(px.size) { lum(px[it]).toByte() }, w, h), w, h)
        return IntArray(px.size) { val v = s[it].toInt() and 255; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
    }

    /** Black and white page: paper-normalised luminance through a smooth threshold (keeps anti-aliased strokes). */
    fun blackWhite(px: IntArray, w: Int, h: Int): IntArray {
        val lumA = ByteArray(px.size) { lum(px[it]).toByte() }
        val bg = background(lumA, w, h)
        return IntArray(px.size) { i ->
            val n = min(1.2f, (lumA[i].toInt() and 255) / max(1f, bg.at(i % w, i / w)))
            var t = ((n - 0.80f) / 0.13f).coerceIn(0f, 1f)
            t = t * t * (3 - 2 * t)
            val v = (t * 255f).roundToInt()
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    /** Small float grid (~300 px) of the estimated paper brightness, sampled bilinearly at full-resolution coordinates. */
    class Bg(val d: FloatArray, val sw: Int, val sh: Int, val w: Int, val h: Int) {
        fun at(x: Int, y: Int): Float {
            val fx = ((x + 0.5f) * sw / w - 0.5f).coerceIn(0f, (sw - 1).toFloat())
            val fy = ((y + 0.5f) * sh / h - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val x0 = fx.toInt(); val y0 = fy.toInt(); val x1 = min(sw - 1, x0 + 1); val y1 = min(sh - 1, y0 + 1)
            val ax = fx - x0; val ay = fy - y0
            return (d[y0 * sw + x0] * (1 - ax) + d[y0 * sw + x1] * ax) * (1 - ay) +
                (d[y1 * sw + x0] * (1 - ax) + d[y1 * sw + x1] * ax) * ay
        }
    }

    fun background(ch: ByteArray, w: Int, h: Int): Bg {
        val s = max(1, max(w, h) / 300)
        val sw = max(1, w / s); val sh = max(1, h / s)
        var small = FloatArray(sw * sh)
        // area average down to the small grid
        for (y in 0 until sh) for (x in 0 until sw) {
            var sum = 0; var n = 0
            for (yy in y * s until min(h, (y + 1) * s)) for (xx in x * s until min(w, (x + 1) * s)) { sum += ch[yy * w + xx].toInt() and 255; n++ }
            small[y * sw + x] = sum / max(1, n).toFloat()
        }
        small = rank(small, sw, sh, 2, true)  // dilation: drops dark text
        small = rank(small, sw, sh, 2, false) // erosion: restores paper edges
        return Bg(blur(small, sw, sh, 2f), sw, sh, w, h)
    }

    private fun normalised(ch: ByteArray, w: Int, h: Int): ByteArray {
        val bg = background(ch, w, h)
        return ByteArray(ch.size) { i -> curve(((ch[i].toInt() and 255) / max(1f, bg.at(i % w, i / w)) * 255f).coerceIn(0f, 255f).roundToInt()).toByte() }
    }

    /** Unsharp mask; sigma follows the image size so previews and full pages look alike. */
    private fun sharpen(c: ByteArray, w: Int, h: Int): ByteArray {
        val sigma = max(0.8f, 1.3f * max(w, h) / 2400f)
        val f = FloatArray(c.size) { (c[it].toInt() and 255).toFloat() }
        val bl = blur(f, w, h, sigma)
        return ByteArray(c.size) { (f[it] + 0.6f * (f[it] - bl[it])).coerceIn(0f, 255f).roundToInt().toByte() }
    }

    /** Separable max (dilate) or min (erode) filter, window 2r+1. */
    private fun rank(a: FloatArray, w: Int, h: Int, r: Int, dilate: Boolean): FloatArray {
        fun pick(x: Float, y: Float) = if (dilate) kotlin.math.max(x, y) else kotlin.math.min(x, y)
        val t = FloatArray(a.size); val o = FloatArray(a.size)
        for (y in 0 until h) for (x in 0 until w) {
            var m = a[y * w + x]
            for (k in max(0, x - r)..min(w - 1, x + r)) m = pick(m, a[y * w + k])
            t[y * w + x] = m
        }
        for (y in 0 until h) for (x in 0 until w) {
            var m = t[y * w + x]
            for (k in max(0, y - r)..min(h - 1, y + r)) m = pick(m, t[k * w + x])
            o[y * w + x] = m
        }
        return o
    }

    /** Separable Gaussian blur with clamped borders. */
    fun blur(a: FloatArray, w: Int, h: Int, sigma: Float): FloatArray {
        val r = ceil(3 * sigma).toInt()
        val k = FloatArray(2 * r + 1) { exp(-((it - r) * (it - r)) / (2 * sigma * sigma)) }
        val sum = k.sum(); for (i in k.indices) k[i] /= sum
        val t = FloatArray(a.size); val o = FloatArray(a.size)
        for (y in 0 until h) for (x in 0 until w) {
            var v = 0f
            for (i in -r..r) v += k[i + r] * a[y * w + (x + i).coerceIn(0, w - 1)]
            t[y * w + x] = v
        }
        for (y in 0 until h) for (x in 0 until w) {
            var v = 0f
            for (i in -r..r) v += k[i + r] * t[(y + i).coerceIn(0, h - 1) * w + x]
            o[y * w + x] = v
        }
        return o
    }
}
