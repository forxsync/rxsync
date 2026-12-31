package org.rxsync.ops

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Файловые операции на устройстве и движок с настоящими файлами во временной папке. */
class LocalOpsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val ops = LocalOps()

    private val noAsk = object : OpsEvents {
        override fun conflict(dest: String, sourceDir: Boolean, destDir: Boolean, allowMerge: Boolean): OpsChoice = OpsChoice.SKIP
        override fun progress(p: OpsProgress) {}
    }

    private fun put(f: File, text: String) {
        f.parentFile?.mkdirs()
        f.writeText(text)
    }

    private fun itemOf(f: File): OpsItem =
        OpsItem(f.absolutePath, f.name, f.isDirectory, if (f.isDirectory) 0L else f.length())

    @Test
    fun listAndStat() {
        val dir = tmp.newFolder("a")
        put(File(dir, "f.txt"), "привет")
        File(dir, "sub").mkdir()
        val list = ops.list(dir.absolutePath).sortedBy { it.name }
        assertEquals(2, list.size)
        assertEquals("f.txt", list[0].name)
        assertFalse(list[0].dir)
        assertEquals(12L, list[0].size)
        assertEquals("sub", list[1].name)
        assertTrue(list[1].dir)
        assertNull(ops.stat(File(dir, "нет").absolutePath))
        assertEquals(true, ops.stat(File(dir, "sub").absolutePath)?.dir)
    }

    @Test
    fun copyFolderWithEngine() {
        val root = tmp.newFolder("src")
        put(File(root, "a/f.txt"), "один")
        put(File(root, "a/sub/b.txt"), "два")
        val dest = tmp.newFolder("dest")
        val res = OpsEngine(ops, ops, noAsk).copy(listOf(itemOf(File(root, "a"))), dest.absolutePath)
        assertEquals(1, res.done)
        assertTrue(res.failures.isEmpty())
        assertEquals("один", File(dest, "a/f.txt").readText())
        assertEquals("два", File(dest, "a/sub/b.txt").readText())
    }

    @Test
    fun moveRenamesOnDevice() {
        val root = tmp.newFolder("move")
        val f = File(root, "f.txt")
        put(f, "текст")
        val dest = tmp.newFolder("dest")
        val res = OpsEngine(ops, ops, noAsk).move(listOf(itemOf(f)), dest.absolutePath)
        assertEquals(1, res.done)
        assertFalse(f.exists())
        assertEquals("текст", File(dest, "f.txt").readText())
    }

    @Test
    fun replaceFileOnConflict() {
        val root = tmp.newFolder("conf")
        val src = File(root, "f.txt")
        put(src, "новый")
        val dest = tmp.newFolder("dest")
        val old = File(dest, "f.txt")
        put(old, "старый")
        val ask = object : OpsEvents {
            override fun conflict(dest: String, sourceDir: Boolean, destDir: Boolean, allowMerge: Boolean): OpsChoice = OpsChoice.REPLACE
            override fun progress(p: OpsProgress) {}
        }
        val res = OpsEngine(ops, ops, ask).copy(listOf(itemOf(src)), dest.absolutePath)
        assertEquals(1, res.done)
        assertEquals("новый", old.readText())
    }

    @Test
    fun deleteFolderRemovesTree() {
        val root = tmp.newFolder("del")
        put(File(root, "a/sub/x.txt"), "икс")
        put(File(root, "keep.txt"), "остаётся")
        val res = OpsEngine(ops, ops, noAsk).delete(listOf(itemOf(File(root, "a"))))
        assertEquals(1, res.done)
        assertFalse(File(root, "a").exists())
        assertTrue(File(root, "keep.txt").exists())
    }

    @Test
    fun copyFolderIntoItselfFails() {
        val root = tmp.newFolder("self")
        put(File(root, "a/x.txt"), "икс")
        File(root, "a/sub").mkdirs()
        val res = OpsEngine(ops, ops, noAsk).copy(listOf(itemOf(File(root, "a"))), File(root, "a/sub").absolutePath)
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertFalse(File(root, "a/sub/a").exists())
    }

    @Test
    fun copyStopsAndRemovesPartialFile() {
        val root = tmp.newFolder("stop")
        put(File(root, "f.txt"), "текст")
        val dest = tmp.newFolder("dest")
        var stop = false
        val engine = OpsEngine(ops, ops, noAsk, { stop })
        stop = true
        val res = engine.copy(listOf(itemOf(File(root, "f.txt"))), dest.absolutePath)
        assertEquals(0, res.done)
        assertFalse(File(dest, "f.txt").exists())
    }
    @Test
    fun symlinkListAndStatDoNotFollow() {
        val root = tmp.newFolder("links")
        put(File(root, "target/x.txt"), "цель")
        val link = File(root, "link").toPath()
        Files.createSymbolicLink(link, File(root, "target").toPath())
        val e = ops.list(root.absolutePath).first { it.name == "link" }
        assertTrue(e.link)
        assertFalse(e.dir)
        val st = ops.stat(link.toString())
        assertTrue(st?.link == true)
        assertFalse(st?.dir == true)
    }

    @Test
    fun symlinkDeleteKeepsTarget() {
        val root = tmp.newFolder("dellink")
        put(File(root, "target/x.txt"), "цель")
        val link = File(root, "link").toPath()
        Files.createSymbolicLink(link, File(root, "target").toPath())
        // Обзор показывает ссылку как папку: удаляется только сама ссылка.
        val res = OpsEngine(ops, ops, noAsk).delete(listOf(OpsItem(link.toString(), "link", true, 0L)))
        assertEquals(1, res.done)
        assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS))
        assertEquals("цель", File(root, "target/x.txt").readText())
    }

    @Test
    fun symlinkCopyIsRefused() {
        val root = tmp.newFolder("copylink")
        put(File(root, "target/x.txt"), "цель")
        val link = File(root, "link").toPath()
        Files.createSymbolicLink(link, File(root, "target").toPath())
        val dest = tmp.newFolder("dest")
        val res = OpsEngine(ops, ops, noAsk).copy(listOf(itemOf(File(root, "link"))), dest.absolutePath)
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertFalse(File(dest, "link").exists())
        assertFalse(File(dest, "link/x.txt").exists())
    }
}
