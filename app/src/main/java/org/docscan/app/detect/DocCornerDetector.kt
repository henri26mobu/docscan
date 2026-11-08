package org.docscan.app.detect

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.io.File
import java.nio.FloatBuffer

/** DocQuadNet-256 corner detector. One ORT session, reused; call [detect] off the UI thread. */
class DocCornerDetector private constructor(ctx: Context) {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        // ORT loads from a path (mmap); the cached copy is keyed by the model file name.
        val f = File(ctx.cacheDir, "docquadnet256_v1.ort")
        if (!f.exists() || f.length() == 0L) {
            val tmp = File(ctx.cacheDir, f.name + ".tmp")
            ctx.assets.open("docquad/docquadnet256_trained_opset17.ort").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(f)
        }
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) } // CPU only
        session = env.createSession(f.absolutePath, opts)
    }

    /** Corners TL,TR,BR,BL in pixels of [bmp], or null when not reliable. */
    @Synchronized
    fun detect(bmp: Bitmap): List<P>? {
        val S = DocQuadMath.S
        val lb = DocQuadMath.letterbox(bmp.width, bmp.height)
        val sq = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val scaled = Bitmap.createScaledBitmap(bmp, lb.newW, lb.newH, true)
        Canvas(sq).apply { drawColor(Color.BLACK); drawBitmap(scaled, lb.offX.toInt().toFloat(), lb.offY.toInt().toFloat(), null) }
        val px = IntArray(S * S).also { sq.getPixels(it, 0, S, 0, 0, S, S) }
        if (scaled !== bmp) scaled.recycle()
        sq.recycle()
        val chw = FloatArray(3 * S * S)
        for (i in px.indices) { // NCHW, RGB, /255, no mean/std
            chw[i] = ((px[i] shr 16) and 0xFF) / 255f
            chw[S * S + i] = ((px[i] shr 8) and 0xFF) / 255f
            chw[2 * S * S + i] = (px[i] and 0xFF) / 255f
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, S.toLong(), S.toLong())).use { t ->
            session.run(mapOf("input" to t)).use { r ->
                @Suppress("UNCHECKED_CAST")
                val hm = r.get("corner_heatmaps").get().value as Array<Array<Array<FloatArray>>>
                val flat = FloatArray(4 * DocQuadMath.HM * DocQuadMath.HM)
                var k = 0
                for (c in 0 until 4) for (y in 0 until DocQuadMath.HM) for (x in 0 until DocQuadMath.HM) flat[k++] = hm[0][c][y][x]
                val (pts, conf) = DocQuadMath.decode(flat, lb)
                return DocQuadMath.validate(pts, conf, bmp.width, bmp.height)
            }
        }
    }

    companion object {
        @Volatile private var inst: DocCornerDetector? = null
        fun get(ctx: Context): DocCornerDetector =
            inst ?: synchronized(this) { inst ?: DocCornerDetector(ctx.applicationContext).also { inst = it } }
    }
}
