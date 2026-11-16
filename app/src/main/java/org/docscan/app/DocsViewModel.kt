package org.docscan.app

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.docscan.app.pdf.WatermarkSpec

class DocsViewModel(app: Application) : AndroidViewModel(app) {
    val repo = DocRepository(java.io.File(app.filesDir, "docs"))
    val docs = MutableStateFlow<List<Doc>>(emptyList())
    val trash = MutableStateFlow<List<Doc>>(emptyList())

    /** Image waiting in the crop/filter flow (temp file in cacheDir or an unregistered page file). */
    var pending: java.io.File? = null

    val signatures = SignatureStore(java.io.File(app.filesDir, "signatures"))
    val sigs = MutableStateFlow<List<java.io.File>>(emptyList())

    // a fresh process has no pending image, so anything left in cacheDir is an orphan
    init { cleanTempFiles(app.cacheDir); refresh() }

    private fun refresh() { docs.value = repo.list(false); trash.value = repo.list(true); sigs.value = signatures.list() }

    /** Runs a repository write off the main thread, then refreshes lists. */
    fun io(block: () -> Unit) = viewModelScope.launch(Dispatchers.IO) { block(); refresh() }

    fun create(name: String, onDone: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val d = repo.create(name); refresh()
            launch(Dispatchers.Main) { onDone(d.id) }
        }
    }

    /** Copies a gallery image to a temp file, then calls [onReady] on the main thread for the crop screen. */
    fun import(uri: Uri, cr: ContentResolver, onReady: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val f = java.io.File.createTempFile("import", ".jpg", getApplication<Application>().cacheDir)
            val ok = cr.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) }; true } ?: false
            if (ok) { pending = f; launch(Dispatchers.Main) { onReady() } } else f.delete()
        }
    }

    /** null = idle, else (pagesDone, total). */
    val exporting = MutableStateFlow<Pair<Int, Int>?>(null)
    val exportMessage = MutableStateFlow<String?>(null)

    /** Exports to a cache file and hands its FileProvider uri to [onReady] (main thread) for sharing. */
    fun sharePdf(id: String, name: String, ocr: Boolean, wm: WatermarkSpec?, onReady: (Uri) -> Unit) {
        if (exporting.value != null) return
        exporting.value = 0 to 1
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                val dir = java.io.File(app.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
                val f = java.io.File(dir, name.replace(Regex("[^\\w .-]"), "_") + ".pdf")
                val files = repo.get(id).pages.map { repo.pageFile(id, it) }
                f.outputStream().buffered().use { org.docscan.app.pdf.exportPdf(app, files, ocr, wm, it) { d, t -> exporting.value = d to t } }
                val uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.files", f)
                withContext(Dispatchers.Main) { onReady(uri) }
            } catch (e: Throwable) { exportMessage.value = "Échec du partage : ${e.message}" }
            exporting.value = null
        }
    }

    fun exportPdf(id: String, ocr: Boolean, wm: WatermarkSpec?, uri: Uri) {
        if (exporting.value != null) return
        exporting.value = 0 to 1
        viewModelScope.launch(Dispatchers.IO) {
            exportMessage.value = try {
                val files = repo.get(id).pages.map { repo.pageFile(id, it) }
                val out = getApplication<Application>().contentResolver.openOutputStream(uri, "w") ?: error("no output")
                out.buffered().use { org.docscan.app.pdf.exportPdf(getApplication(), files, ocr, wm, it) { d, t -> exporting.value = d to t } }
                "PDF exporté"
            } catch (e: Throwable) { "Échec de l'export : ${e.message}" }
            exporting.value = null
        }
    }
}
