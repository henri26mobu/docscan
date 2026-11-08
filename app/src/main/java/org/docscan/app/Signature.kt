package org.docscan.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** PNGs (transparent background) in [dir], e.g. filesDir/signatures. */
class SignatureStore(private val dir: File) {
    init { dir.mkdirs() }

    fun list(): List<File> = (dir.listFiles { f -> f.name.endsWith(".png") } ?: emptyArray()).sortedBy { it.lastModified() }

    fun save(bmp: Bitmap): File {
        val f = File(dir, "sig_${UUID.randomUUID()}.png")
        val tmp = File(dir, f.name + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        check(tmp.renameTo(f))
        return f
    }

    fun delete(f: File) { f.delete() }
}

private val INK = Color(0xFF0D1B6B)
private const val INK_WIDTH = 6f

/** Quadratic curve through the midpoints of consecutive samples: smooth without a spline library. */
private fun smooth(pts: List<Offset>) = Path().apply {
    if (pts.isEmpty()) return@apply
    moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) {
        val m = (pts[i - 1] + pts[i]) / 2f
        quadraticTo(pts[i - 1].x, pts[i - 1].y, m.x, m.y)
    }
    lineTo(pts.last().x, pts.last().y)
}

private fun render(strokes: List<List<Offset>>): Bitmap {
    val all = strokes.flatten()
    val pad = INK_WIDTH * 2
    val minX = all.minOf { it.x } - pad; val minY = all.minOf { it.y } - pad
    val bmp = Bitmap.createBitmap((all.maxOf { it.x } + pad - minX).toInt().coerceAtLeast(1), (all.maxOf { it.y } + pad - minY).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = INK_WIDTH; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = INK.toArgb()
    }
    val c = AndroidCanvas(bmp)
    c.translate(-minX, -minY)
    strokes.forEach { c.drawPath(smooth(it).asAndroidPath(), paint) }
    return bmp
}

private fun Color.toArgb() = android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignatureScreen(vm: DocsViewModel, back: () -> Unit) {
    val saved by vm.sigs.collectAsState()
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var cur by remember { mutableStateOf<List<Offset>>(emptyList()) }
    Scaffold(topBar = { TopAppBar({ Text("Signature") }, navigationIcon = { TextButton(back) { Text("Retour") } }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.weight(1f).fillMaxWidth().background(Color(0xFFF2F2F2)).pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { cur = listOf(it) },
                    onDragEnd = { if (cur.size > 1) strokes += listOf(cur); cur = emptyList() },
                    onDragCancel = { cur = emptyList() },
                ) { change, _ -> change.consume(); cur = cur + change.position }
            }) {
                val st = Stroke(INK_WIDTH, cap = StrokeCap.Round, join = StrokeJoin.Round)
                strokes.forEach { drawPath(smooth(it), INK, style = st) }
                drawPath(smooth(cur), INK, style = st)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ strokes.clear(); cur = emptyList() }, Modifier.weight(1f)) { Text("Effacer") }
                Button({
                    val s = strokes.toList(); strokes.clear()
                    vm.io { vm.signatures.save(render(s)) }
                }, Modifier.weight(1f), enabled = strokes.isNotEmpty()) { Text("Enregistrer") }
            }
            Text("Signatures enregistrées")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(saved, key = { it.name }) { f ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Thumb(f, Modifier.size(96.dp, 64.dp).background(Color(0xFFF2F2F2)), ContentScale.Fit)
                        TextButton({ vm.io { vm.signatures.delete(f) } }) { Text("Supprimer") }
                    }
                }
            }
        }
    }
}

/** Pick a signature, drag it (one finger) and resize it (pinch) on the page, then burn it into the JPEG. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignPageScreen(vm: DocsViewModel, id: String, page: String, newSignature: () -> Unit, back: () -> Unit) {
    val file = vm.repo.pageFile(id, page)
    val saved by vm.sigs.collectAsState()
    val scope = rememberCoroutineScope()
    val bmp by produceState<Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { decodeBounded(file, 1600) }.getOrNull() } }
    var chosen by remember { mutableStateOf<File?>(null) }
    val sig by produceState<Bitmap?>(null, chosen) { value = chosen?.let { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it.path) } } }
    var cx by remember { mutableFloatStateOf(0.5f) } // signature centre / width as fractions of the page
    var cy by remember { mutableFloatStateOf(0.8f) }
    var wf by remember { mutableFloatStateOf(0.3f) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var hasOrig by remember { mutableStateOf(vm.repo.origFile(id, page).exists()) }

    Scaffold(topBar = { TopAppBar({ Text("Signer") }, navigationIcon = { TextButton(back) { Text("Retour") } }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            val b = bmp; val sg = sig
            if (b == null) Box(Modifier.weight(1f))
            else {
                val img = remember(b) { b.asImageBitmap() }
                val sgImg = remember(sg) { sg?.asImageBitmap() }
                Canvas(Modifier.weight(1f).fillMaxWidth().pointerInput(b) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val s = minOf(size.width / b.width.toFloat(), size.height / b.height.toFloat())
                        cx = (cx + pan.x / (b.width * s)).coerceIn(0f, 1f)
                        cy = (cy + pan.y / (b.height * s)).coerceIn(0f, 1f)
                        wf = (wf * zoom).coerceIn(0.05f, 1f)
                    }
                }) {
                    val s = minOf(size.width / b.width, size.height / b.height)
                    val ox = (size.width - b.width * s) / 2; val oy = (size.height - b.height * s) / 2
                    drawImage(img, dstOffset = IntOffset(ox.toInt(), oy.toInt()), dstSize = IntSize((b.width * s).toInt(), (b.height * s).toInt()))
                    if (sg != null && sgImg != null) {
                        val w = wf * b.width * s; val h = w * sg.height / sg.width
                        val tl = Offset(ox + cx * b.width * s - w / 2, oy + cy * b.height * s - h / 2)
                        drawImage(sgImg, dstOffset = IntOffset(tl.x.toInt(), tl.y.toInt()), dstSize = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)))
                        drawRect(Color.Cyan, tl, androidx.compose.ui.geometry.Size(w, h), style = Stroke(2f))
                    }
                }
            }
            LazyRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(saved, key = { it.name }) { f ->
                    Thumb(f, Modifier.size(96.dp, 64.dp).background(if (f == chosen) Color(0xFFB2EBF2) else Color(0xFFF2F2F2)).clickable { chosen = f }, ContentScale.Fit)
                }
                item { TextButton(newSignature) { Text("Nouvelle signature") } }
            }
            message?.let { Text(it, Modifier.padding(horizontal = 8.dp)) }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasOrig) OutlinedButton({
                    busy = true
                    scope.launch(Dispatchers.IO) {
                        runCatching { vm.repo.restoreOriginal(id, page) }
                        hasOrig = vm.repo.origFile(id, page).exists()
                        message = "Original restauré"; busy = false
                    }
                }, enabled = !busy) { Text("Restaurer l'original") }
                Spacer(Modifier.weight(1f))
                Button({
                    val sgFile = chosen ?: return@Button
                    busy = true
                    scope.launch(Dispatchers.IO) {
                        message = try {
                            vm.repo.replacePage(id, page) { out ->
                                val base = decodeBounded(file, 4000).copy(Bitmap.Config.ARGB_8888, true)
                                val s = BitmapFactory.decodeFile(sgFile.path) ?: error("signature illisible")
                                val w = wf * base.width; val h = w * s.height / s.width
                                val l = cx * base.width - w / 2; val t = cy * base.height - h / 2
                                AndroidCanvas(base).drawBitmap(s, null, RectF(l, t, l + w, t + h), Paint(Paint.FILTER_BITMAP_FLAG))
                                out.outputStream().use { base.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                            }
                            withContext(Dispatchers.Main) { back() }
                            null
                        } catch (e: Throwable) { "Échec : ${e.message}" }
                        busy = false
                    }
                }, enabled = !busy && sig != null) { Text("Appliquer") }
            }
        }
    }
}
