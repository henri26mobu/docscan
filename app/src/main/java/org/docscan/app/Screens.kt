package org.docscan.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.docscan.app.pdf.WatermarkSpec
import org.docscan.app.pdf.WmMode
import java.io.File

@Composable
fun Thumb(file: File, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, sample: Int = 4) {
    val bmp by produceState<Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            val o = BitmapFactory.Options().apply { inSampleSize = sample }
            runCatching { BitmapFactory.decodeFile(file.path, o) }.getOrNull()
        }
    }
    bmp?.let { Image(it.asImageBitmap(), null, modifier, contentScale = scale) }
        ?: Box(modifier)
}

@Composable
fun NameDialog(title: String, initial: String, onOk: (String) -> Unit, onCancel: () -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = { OutlinedTextField(t, { t = it }, singleLine = true) },
        confirmButton = { TextButton({ onOk(t.trim().ifEmpty { initial }) }) { Text("OK") } },
        dismissButton = { TextButton(onCancel) { Text("Annuler") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(vm: DocsViewModel, open: (String) -> Unit, scan: (String) -> Unit, openTrash: () -> Unit) {
    val docs by vm.docs.collectAsState()
    var naming by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { TopAppBar({ Text("Documents") }, actions = { TextButton(openTrash) { Text("Corbeille") } }) },
        floatingActionButton = { ExtendedFloatingActionButton({ naming = true }) { Text("Nouveau scan") } },
    ) { pad ->
        LazyColumn(Modifier.padding(pad)) {
            items(docs, key = { it.id }) { d ->
                ListItem(
                    headlineContent = { Text(d.name) },
                    supportingContent = { Text("${d.pages.size} page(s)") },
                    leadingContent = {
                        d.pages.firstOrNull()?.let { Thumb(vm.repo.pageFile(d.id, it), Modifier.size(56.dp)) }
                    },
                    modifier = Modifier.clickable { open(d.id) },
                )
            }
        }
    }
    if (naming) NameDialog("Nom du document", "Scan ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date())}",
        { naming = false; vm.create(it, scan) }, { naming = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(vm: DocsViewModel, back: () -> Unit) {
    val trash by vm.trash.collectAsState()
    Scaffold(topBar = { TopAppBar({ Text("Corbeille") }, navigationIcon = { TextButton(back) { Text("Retour") } }) }) { pad ->
        LazyColumn(Modifier.padding(pad)) {
            items(trash, key = { it.id }) { d ->
                ListItem(
                    headlineContent = { Text(d.name) },
                    trailingContent = {
                        Row {
                            TextButton({ vm.io { vm.repo.restore(d.id) } }) { Text("Restaurer") }
                            TextButton({ vm.io { vm.repo.deletePermanently(d.id) } }) { Text("Supprimer") }
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocScreen(vm: DocsViewModel, id: String, camera: () -> Unit, crop: () -> Unit, sign: (String) -> Unit, signatures: () -> Unit, back: () -> Unit) {
    val docs by vm.docs.collectAsState()
    val doc = docs.firstOrNull { it.id == id }
    var renaming by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    val cr = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { u -> vm.import(u, cr, crop) } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var exportDialog by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var withOcr by remember { mutableStateOf(true) }
    var wmOn by remember { mutableStateOf(false) }
    var wmText by remember { mutableStateOf("COPIE") }
    var wmSize by remember { mutableFloatStateOf(0.1f) }
    var wmAlpha by remember { mutableFloatStateOf(0.3f) }
    var wmMode by remember { mutableStateOf(WmMode.DIAGONAL) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        it?.let { u -> vm.exportPdf(id, withOcr, if (wmOn && wmText.isNotBlank()) WatermarkSpec(wmText, wmSize, wmAlpha, wmMode) else null, u) }
    }
    val progress by vm.exporting.collectAsState()
    val message by vm.exportMessage.collectAsState()
    if (doc == null) { LaunchedEffect(Unit) { back() }; return }

    Scaffold(
        topBar = {
            TopAppBar(
                { Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(back) { Text("Retour") } },
                actions = {
                    TextButton({ sharing = false; exportDialog = true }, enabled = doc.pages.isNotEmpty() && progress == null) { Text("PDF") }
                    Box {
                        TextButton({ menu = true }) { Text("⋮") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Partager") }, { menu = false; sharing = true; withOcr = false; wmOn = false; exportDialog = true })
                            DropdownMenuItem({ Text("Signatures") }, { menu = false; signatures() })
                            DropdownMenuItem({ Text("Inverser l'ordre des pages") }, { menu = false; vm.io { vm.repo.reversePages(id) } })
                            DropdownMenuItem({ Text("Renommer") }, { menu = false; renaming = true })
                            DropdownMenuItem({ Text("Corbeille") }, { menu = false; vm.io { vm.repo.trash(id) }; back() })
                        }
                    }
                },
            )
        },
        bottomBar = {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(camera, Modifier.weight(1f)) { Text("Caméra") }
                OutlinedButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f)) { Text("Galerie") }
            }
        },
    ) { pad ->
        PageGrid(vm, doc, Modifier.padding(pad), sign, { viewing = it }) { deleting = it }
    }
    viewing?.let { PageViewer(vm, doc, it) { viewing = null } }
    if (exportDialog) AlertDialog(
        onDismissRequest = { exportDialog = false },
        title = { Text(if (sharing) "Partager en PDF" else "Exporter en PDF") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(withOcr, { withOcr = it })
                    Text("avec texte cherchable (OCR)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(wmOn, { wmOn = it })
                    Text("avec filigrane")
                }
                if (wmOn) {
                    OutlinedTextField(wmText, { wmText = it }, singleLine = true)
                    Text("Taille")
                    Slider(wmSize, { wmSize = it }, valueRange = 0.03f..0.3f)
                    Text("Opacité")
                    Slider(wmAlpha, { wmAlpha = it }, valueRange = 0.05f..1f)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        WmMode.entries.forEach { m -> FilterChip(wmMode == m, { wmMode = m }, { Text(m.label) }) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                exportDialog = false
                val wm = if (wmOn && wmText.isNotBlank()) WatermarkSpec(wmText, wmSize, wmAlpha, wmMode) else null
                if (sharing) vm.sharePdf(id, doc.name, withOcr, wm) { u ->
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf")
                        .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                } else saver.launch("${doc.name}.pdf")
            }) { Text(if (sharing) "Partager" else "Exporter") }
        },
        dismissButton = { TextButton({ exportDialog = false }) { Text("Annuler") } },
    )
    progress?.let { (d, t) ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Export en cours") },
            text = { Column { Text("Page $d / $t"); LinearProgressIndicator(progress = { d.toFloat() / t }, modifier = Modifier.fillMaxWidth()) } },
            confirmButton = {},
        )
    }
    message?.let {
        AlertDialog(onDismissRequest = { vm.exportMessage.value = null }, text = { Text(it) },
            confirmButton = { TextButton({ vm.exportMessage.value = null }) { Text("OK") } })
    }
    if (renaming) NameDialog("Renommer", doc.name, { renaming = false; vm.io { vm.repo.rename(id, it) } }, { renaming = false })
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Supprimer cette page ?") },
            confirmButton = { TextButton({ deleting = null; vm.io { vm.repo.deletePage(id, p) } }) { Text("Supprimer") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Annuler") } },
        )
    }
}

/** Long-press a page then drag over another one to move it there. */
@Composable
fun PageGrid(vm: DocsViewModel, doc: Doc, modifier: Modifier, onSign: (String) -> Unit, onView: (Int) -> Unit, onDelete: (String) -> Unit) {
    val state = rememberLazyGridState()
    var dragged by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val pages = doc.pages
    LazyVerticalGrid(
        GridCells.Fixed(3), modifier.fillMaxSize().padding(4.dp), state,
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(pages, key = { _, p -> p }) { i, p ->
            val isDragged = dragged == p
            Box(
                Modifier.aspectRatio(0.75f).clickable { onView(i) }
                    .graphicsLayer {
                        if (isDragged) { translationX = dragOffset.x; translationY = dragOffset.y; alpha = 0.7f }
                    }
                    .pointerInput(p) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragged = p; dragOffset = androidx.compose.ui.geometry.Offset.Zero },
                            onDragEnd = { dragged = null },
                            onDragCancel = { dragged = null },
                            onDrag = { change, delta ->
                                change.consume()
                                dragOffset += delta
                                val cur = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == p } ?: return@detectDragGesturesAfterLongPress
                                val centre = IntOffset(
                                    (cur.offset.x + cur.size.width / 2 + dragOffset.x).toInt(),
                                    (cur.offset.y + cur.size.height / 2 + dragOffset.y).toInt())
                                val target = state.layoutInfo.visibleItemsInfo.firstOrNull {
                                    it.key != p && centre.x in it.offset.x until it.offset.x + it.size.width &&
                                        centre.y in it.offset.y until it.offset.y + it.size.height
                                }
                                if (target != null) {
                                    // the item jumps to the target slot: keep the finger-relative offset
                                    dragOffset += androidx.compose.ui.geometry.Offset(
                                        (cur.offset.x - target.offset.x).toFloat(), (cur.offset.y - target.offset.y).toFloat())
                                    vm.io { vm.repo.movePage(doc.id, pages.indexOf(p), target.index) }
                                }
                            },
                        )
                    },
            ) {
                Thumb(vm.repo.pageFile(doc.id, p), Modifier.fillMaxSize())
                val chip = Modifier.padding(4.dp).background(Color(0xFFEADDFF).copy(alpha = 0.92f), RoundedCornerShape(8.dp)) // fond teinté : lisible même sur une page blanche
                Text("${i + 1}", Modifier.align(Alignment.BottomStart).then(chip).padding(horizontal = 8.dp, vertical = 2.dp), color = Color.Black)
                TextButton({ onDelete(p) }, Modifier.align(Alignment.TopEnd).then(chip)) { Text("X") }
                TextButton({ onSign(p) }, Modifier.align(Alignment.BottomEnd).then(chip)) { Text("Signer") }
            }
        }
    }
}

/** Full-screen swipeable view of the pages; the buttons move the current page one slot. */
@Composable
fun PageViewer(vm: DocsViewModel, doc: Doc, start: Int, close: () -> Unit) {
    val pager = androidx.compose.foundation.pager.rememberPagerState(start) { doc.pages.size }
    var follow by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(doc.pages) { follow?.let { f -> doc.pages.indexOf(f).takeIf { it >= 0 }?.let { pager.scrollToPage(it) } }; follow = null }
    androidx.compose.ui.window.Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
                doc.pages.getOrNull(i)?.let { Thumb(vm.repo.pageFile(doc.id, it), Modifier.fillMaxSize(), ContentScale.Fit, 2) }
            }
            val cur = pager.currentPage
            fun move(to: Int) { follow = doc.pages[cur]; vm.io { vm.repo.movePage(doc.id, cur, to) } }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Button({ move(cur - 1) }, enabled = cur > 0) { Text("◀ Avant") }
                Text("${cur + 1} / ${doc.pages.size}", color = Color.White)
                Button({ move(cur + 1) }, enabled = cur < doc.pages.size - 1) { Text("Après ▶") }
            }
            TextButton(close, Modifier.align(Alignment.TopEnd).padding(8.dp)) { Text("Fermer") }
        }
    }
}
