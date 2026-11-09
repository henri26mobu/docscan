package org.docscan.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

data class Doc(
    val id: String,
    val name: String,
    val created: Long,
    val trashed: Boolean,
    val pages: List<String>, // file names, in order
)

/** One folder per document under [root]: meta.json + page JPEGs. */
class DocRepository(private val root: File) {
    init { root.mkdirs() }

    fun dir(id: String) = File(root, id)
    fun pageFile(id: String, page: String) = File(dir(id), page)

    fun list(trashed: Boolean): List<Doc> =
        (root.listFiles() ?: emptyArray()).mapNotNull { runCatching { get(it.name) }.getOrNull() }
            .filter { it.trashed == trashed }
            .sortedByDescending { it.created }

    fun get(id: String): Doc {
        val j = JSONObject(File(dir(id), "meta.json").readText())
        val p = j.getJSONArray("pages")
        return Doc(id, j.getString("name"), j.getLong("created"), j.optBoolean("trashed"),
            List(p.length()) { p.getString(it) })
    }

    private fun save(d: Doc) {
        val j = JSONObject().put("name", d.name).put("created", d.created)
            .put("trashed", d.trashed).put("pages", JSONArray(d.pages))
        val tmp = File(dir(d.id), "meta.json.tmp")
        tmp.writeText(j.toString())
        check(tmp.renameTo(File(dir(d.id), "meta.json")))
    }

    private fun update(id: String, f: (Doc) -> Doc) = save(f(get(id)))

    fun create(name: String): Doc {
        val d = Doc(UUID.randomUUID().toString(), name, System.currentTimeMillis(), false, emptyList())
        dir(d.id).mkdirs()
        save(d)
        return d
    }

    fun rename(id: String, name: String) = update(id) { it.copy(name = name) }
    fun trash(id: String) = update(id) { it.copy(trashed = true) }
    fun restore(id: String) = update(id) { it.copy(trashed = false) }
    fun deletePermanently(id: String) { dir(id).deleteRecursively() }

    /** Reserves a new, unregistered page file; call [registerPage] once it is written. */
    fun newPageFile(id: String) = File(dir(id), "page_${UUID.randomUUID()}.jpg")

    fun registerPage(id: String, file: File) = update(id) { it.copy(pages = it.pages + file.name) }

    fun addPage(id: String, data: InputStream) {
        val f = newPageFile(id)
        data.use { i -> f.outputStream().use { i.copyTo(it) } }
        registerPage(id, f)
    }

    fun deletePage(id: String, page: String) {
        update(id) { it.copy(pages = it.pages - page) }
        pageFile(id, page).delete()
        origFile(id, page).delete()
    }

    /** Backup of a page before its first in-place edit (e.g. signing). */
    fun origFile(id: String, page: String) = File(dir(id), page.removeSuffix(".jpg") + ".orig.jpg")

    private fun move(from: File, to: File) { Files.move(from.toPath(), to.toPath(), REPLACE_EXISTING, ATOMIC_MOVE) }

    /** Rewrites a page via temp file + atomic rename; the very first original is kept as [origFile]. */
    fun replacePage(id: String, page: String, write: (File) -> Unit) {
        val f = pageFile(id, page); val o = origFile(id, page)
        if (!o.exists()) {
            val t = File(o.path + ".tmp")
            try { f.copyTo(t, true); move(t, o) } finally { t.delete() }
        }
        val tmp = File(f.path + ".tmp")
        try { write(tmp); move(tmp, f) } finally { tmp.delete() }
    }

    /** Puts the original back (consuming the backup); false when there is none. */
    fun restoreOriginal(id: String, page: String): Boolean {
        val o = origFile(id, page)
        if (!o.exists()) return false
        move(o, pageFile(id, page)); return true
    }

    fun reversePages(id: String) = update(id) { it.copy(pages = it.pages.reversed()) }

    fun movePage(id: String, from: Int, to: Int) = update(id) { d ->
        d.copy(pages = d.pages.toMutableList().apply { add(to, removeAt(from)) })
    }
}

/** Deletes leftovers of interrupted imports/crops and half-written copies in [cacheDir]; keeps the cached model. */
fun cleanTempFiles(cacheDir: File) {
    cacheDir.listFiles()?.filter { it.isFile && (it.name.startsWith("import") || it.name.startsWith("pending") || it.name.endsWith(".tmp")) }
        ?.forEach { it.delete() }
}
