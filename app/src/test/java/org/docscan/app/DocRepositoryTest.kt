package org.docscan.app

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun createRenameTrashRestore() {
        val r = DocRepository(tmp.newFolder("docs"))
        val d = r.create("A")
        assertEquals(listOf("A"), r.list(false).map { it.name })
        r.rename(d.id, "B")
        assertEquals("B", r.get(d.id).name)
        r.trash(d.id)
        assertTrue(r.list(false).isEmpty())
        assertEquals(1, r.list(true).size)
        r.restore(d.id)
        assertEquals(1, r.list(false).size)
        r.deletePermanently(d.id)
        assertTrue(r.list(false).isEmpty())
    }

    @Test fun pagesAddMoveDelete() {
        val r = DocRepository(tmp.newFolder("docs"))
        val d = r.create("A")
        repeat(3) { r.addPage(d.id, byteArrayOf(it.toByte()).inputStream()) }
        val p = r.get(d.id).pages
        r.movePage(d.id, 0, 2)
        assertEquals(listOf(p[1], p[2], p[0]), r.get(d.id).pages)
        r.deletePage(d.id, p[1])
        assertEquals(listOf(p[2], p[0]), r.get(d.id).pages)
        assertFalse(r.pageFile(d.id, p[1]).exists())
    }

    @Test fun replacePageKeepsFirstOriginalAndRestores() {
        val r = DocRepository(tmp.newFolder("docs"))
        val d = r.create("A")
        r.addPage(d.id, byteArrayOf(1).inputStream())
        val p = r.get(d.id).pages[0]
        r.replacePage(d.id, p) { it.writeBytes(byteArrayOf(2)) }
        r.replacePage(d.id, p) { it.writeBytes(byteArrayOf(3)) }
        assertArrayEquals(byteArrayOf(3), r.pageFile(d.id, p).readBytes())
        assertArrayEquals(byteArrayOf(1), r.origFile(d.id, p).readBytes())
        assertEquals(listOf(p), r.get(d.id).pages)
        assertTrue(r.restoreOriginal(d.id, p))
        assertArrayEquals(byteArrayOf(1), r.pageFile(d.id, p).readBytes())
        assertFalse(r.restoreOriginal(d.id, p))
    }

    @Test fun failedReplaceLeavesPageIntact() {
        val r = DocRepository(tmp.newFolder("docs"))
        val d = r.create("A")
        r.addPage(d.id, byteArrayOf(1).inputStream())
        val p = r.get(d.id).pages[0]
        runCatching { r.replacePage(d.id, p) { it.writeBytes(byteArrayOf(9)); error("boom") } }
        assertArrayEquals(byteArrayOf(1), r.pageFile(d.id, p).readBytes())
        assertFalse(java.io.File(r.pageFile(d.id, p).path + ".tmp").exists())
        r.deletePage(d.id, p)
        assertFalse(r.origFile(d.id, p).exists())
    }

    @Test fun cleanTempFilesOnlyRemovesOrphans() {
        val c = tmp.newFolder("cache")
        listOf("import123.jpg", "pending_1.jpg", "docquadnet256_v1.ort.tmp", "docquadnet256_v1.ort", "other.bin").forEach { java.io.File(c, it).writeText("x") }
        java.io.File(c, "importdir").mkdir()
        cleanTempFiles(c)
        assertEquals(setOf("docquadnet256_v1.ort", "other.bin", "importdir"), c.list()!!.toSet())
    }
}
