package org.docscan.app.pdf

/** What the PDF writer needs from a JPEG without decoding it. [orientation] is EXIF 1..8. */
class JpegInfo(val width: Int, val height: Int, val components: Int, val orientation: Int)

fun parseJpeg(b: ByteArray): JpegInfo {
    fun u8(i: Int) = b[i].toInt() and 0xFF
    fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
    require(b.size > 4 && u8(0) == 0xFF && u8(1) == 0xD8) { "not a JPEG" }
    var orientation = 1
    var i = 2
    while (i + 4 <= b.size) {
        if (u8(i) != 0xFF) { i++; continue }
        val m = u8(i + 1)
        if (m == 0xFF) { i++; continue }
        if (m == 0x01 || m in 0xD0..0xD8) { i += 2; continue }
        val len = u16(i + 2)
        if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) {
            val comps = u8(i + 9)
            require(comps == 1 || comps == 3) { "unsupported JPEG components: $comps (CMYK?)" }
            return JpegInfo(u16(i + 7), u16(i + 5), comps, orientation)
        }
        if (m == 0xE1 && len >= 16 && String(b, i + 4, 4, Charsets.ISO_8859_1) == "Exif") {
            orientation = exifOrientation(b, i + 10, i + 2 + len) ?: orientation
        }
        i += 2 + len
    }
    throw IllegalArgumentException("no SOF marker")
}

private fun exifOrientation(b: ByteArray, t: Int, end: Int): Int? {
    if (t + 8 > end) return null
    val le = b[t].toInt() == 'I'.code
    fun u16(i: Int) = if (le) (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
    else ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
    fun u32(i: Int) = if (le) u16(i) or (u16(i + 2) shl 16) else (u16(i) shl 16) or u16(i + 2)
    val ifd = t + u32(t + 4)
    if (ifd < t || ifd + 2 > end) return null
    for (k in 0 until u16(ifd)) {
        val e = ifd + 2 + 12 * k
        if (e + 12 > end) return null
        if (u16(e) == 0x0112) return u16(e + 8).takeIf { it in 1..8 }
    }
    return null
}
