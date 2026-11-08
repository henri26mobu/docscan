package org.docscan.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.docscan.app.detect.DocCornerDetector
import org.docscan.app.detect.Filters
import org.docscan.app.detect.P
import org.docscan.app.detect.Warp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** Decodes [f] with a longest side of at most ~[maxSide] (power-of-two subsampling) and applies EXIF rotation. */
fun decodeBounded(f: File, maxSide: Int): Bitmap {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    var s = 1
    while (max(o.outWidth, o.outHeight) / s > maxSide) s *= 2
    val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
        ?: error("decode failed")
    val rot = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(270f) }
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { postScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply { postRotate(270f); postScale(-1f, 1f) }
        else -> return bmp
    }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, rot, true)
}

private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
private fun IntArray.toBitmap(w: Int, h: Int) = Bitmap.createBitmap(this, w, h, Bitmap.Config.ARGB_8888)

private class Warped(val px: IntArray, val w: Int, val h: Int)

private enum class Mode(val label: String) { ORIGINAL("Couleur"), GRAY("Gris"), BW("Noir et blanc") }

private fun apply(m: Mode, px: IntArray, w: Int, h: Int) = when (m) {
    Mode.ORIGINAL -> Filters.color(px, w, h)
    Mode.GRAY -> Filters.gray(px, w, h)
    Mode.BW -> Filters.blackWhite(px, w, h)
}

/** Crop (detected quad + 4 draggable handles) -> perspective warp -> filter choice -> page saved. Source: vm.pending. */
@Composable
fun CropScreen(vm: DocsViewModel, id: String, back: () -> Unit) {
    val src = vm.pending
    if (src == null) { LaunchedEffect(Unit) { back() }; return }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember { mutableStateOf<List<Offset>?>(null) } // normalised 0..1, TL,TR,BR,BL
    var busy by remember { mutableStateOf(true) }
    var warped by remember { mutableStateOf<Warped?>(null) }
    var mode by remember { mutableStateOf(Mode.ORIGINAL) }
    var previews by remember { mutableStateOf<Map<Mode, Bitmap>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun done() { src.delete(); vm.pending = null; back() }

    LaunchedEffect(src) {
        withContext(Dispatchers.Default) {
            runCatching {
                val b = decodeBounded(src, 1280)
                val det = runCatching { DocCornerDetector.get(ctx).detect(b) }.getOrNull()
                if (det == null) notice = "Aucun document détecté, ajustez les coins"
                preview = b
                quad = (det ?: listOf(P(0f, 0f), P(b.width.toFloat(), 0f), P(b.width.toFloat(), b.height.toFloat()), P(0f, b.height.toFloat())))
                    .map { Offset(it.x / b.width, it.y / b.height) }
            }.onFailure { error = "Image illisible" }
        }
        busy = false
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        val w = warped
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            if (w == null) {
                val b = preview; val q = quad
                if (b != null && q != null) CropCanvas(b, q) { quad = it }
            } else previews[mode]?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
            if (busy) CircularProgressIndicator()
            error?.let { Text(it) }
            if (w == null) notice?.let {
                Text(it, Modifier.align(Alignment.TopCenter).padding(8.dp).background(Color.Black.copy(alpha = .7f)).padding(8.dp), color = Color.White)
            }
        }
        if (w != null) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, { Text(m.label) }) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ if (w == null) done() else { warped = null; previews = emptyMap() } }, enabled = !busy) {
                Text(if (w == null) "Annuler" else "Recadrer")
            }
            Spacer(Modifier.weight(1f))
            Button({
                busy = true
                scope.launch2 {
                    if (w == null) {
                        // decodeBounded halves in powers of two: 3000 turned a 3264 px photo into 1632 px, so allow up to 4096
                        val full = decodeBounded(src, 4096)
                        val q = quad!!.map { P(it.x * full.width, it.y * full.height) }
                        val (ow, oh) = Warp.outSize(q, 2400)
                        val out = Warped(Warp.warp(full.pixels(), full.width, full.height, q, ow, oh), ow, oh)
                        full.recycle()
                        // small previews of the three filters
                        val k = minOf(1f, 800f / max(ow, oh))
                        val small = Bitmap.createScaledBitmap(out.px.toBitmap(ow, oh), (ow * k).toInt().coerceAtLeast(1), (oh * k).toInt().coerceAtLeast(1), true)
                        val sp = small.pixels()
                        previews = Mode.entries.associateWith { apply(it, sp, small.width, small.height).toBitmap(small.width, small.height) }
                        warped = out
                    } else {
                        val px = apply(mode, w.px, w.w, w.h)
                        val f = vm.repo.newPageFile(id)
                        f.outputStream().use { px.toBitmap(w.w, w.h).compress(Bitmap.CompressFormat.JPEG, 90, it) }
                        vm.io { vm.repo.registerPage(id, f) }
                        withContext(Dispatchers.Main) { done() }
                    }
                }.invokeOnCompletion { busy = false }
            }, enabled = !busy && quad != null) { Text(if (w == null) "Suivant" else "Enregistrer") }
        }
    }
}

private fun kotlinx.coroutines.CoroutineScope.launch2(block: suspend () -> Unit) =
    launch(Dispatchers.Default) { block() }

@Composable
private fun CropCanvas(bmp: Bitmap, quad: List<Offset>, onChange: (List<Offset>) -> Unit) {
    val img = remember(bmp) { bmp.asImageBitmap() }
    var cur by remember { mutableIntStateOf(-1) }
    val latest by rememberUpdatedState(quad)
    Canvas(Modifier.fillMaxSize().pointerInput(bmp) {
        // image is fitted and centred; map touch <-> normalised coordinates through that rect
        fun rect(): Triple<Float, Float, Float> {
            val s = minOf(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
            return Triple(s, (size.width - bmp.width * s) / 2, (size.height - bmp.height * s) / 2)
        }
        detectDragGestures(
            onDragStart = { p ->
                val (s, ox, oy) = rect()
                cur = latest.indices.minBy { i ->
                    val q = latest[i]; (Offset(ox + q.x * bmp.width * s, oy + q.y * bmp.height * s) - p).getDistance()
                }
            },
            onDragEnd = { cur = -1 }, onDragCancel = { cur = -1 },
        ) { change, delta ->
            change.consume()
            val (s, _, _) = rect()
            if (cur >= 0) onChange(latest.toMutableList().also {
                val o = it[cur]
                it[cur] = Offset((o.x + delta.x / (bmp.width * s)).coerceIn(0f, 1f), (o.y + delta.y / (bmp.height * s)).coerceIn(0f, 1f))
            })
        }
    }) {
        val s = minOf(size.width / bmp.width, size.height / bmp.height)
        val ox = (size.width - bmp.width * s) / 2; val oy = (size.height - bmp.height * s) / 2
        drawImage(img, dstOffset = androidx.compose.ui.unit.IntOffset(ox.toInt(), oy.toInt()),
            dstSize = androidx.compose.ui.unit.IntSize((bmp.width * s).toInt(), (bmp.height * s).toInt()))
        val pts = quad.map { Offset(ox + it.x * bmp.width * s, oy + it.y * bmp.height * s) }
        for (i in 0 until 4) drawLine(Color.Cyan, pts[i], pts[(i + 1) % 4], 4f)
        pts.forEach { drawCircle(Color.Cyan, 22f, it, style = Stroke(5f)); drawCircle(Color.Cyan.copy(alpha = .3f), 22f, it) }
    }
}
