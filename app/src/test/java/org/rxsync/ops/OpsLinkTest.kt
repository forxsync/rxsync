package org.rxsync.ops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Символические ссылки в файловых операциях: не раскрываются, цель не трогается. */
class OpsLinkTest {

    private fun item(path: String, dir: Boolean = false): OpsItem =
        OpsItem(path, OpsPath.name(path), dir, 0L)

    @Test
    fun copySkipsLinkAndKeepsTarget() {
        val ops = MemOps()
        ops.file("/a/f.txt", "текст")
        ops.link("/a/l")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }).copy(listOf(item("/a", true)), "/dest")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("/a/l", res.failures[0].path)
        assertEquals("текст", ops.text("/dest/a/f.txt"))
        assertNull(ops.files["/dest/a/l"])
        assertTrue(ops.links.contains("/a/l"))
    }

    @Test
    fun deleteLinkRemovesOnlyLink() {
        val ops = MemOps()
        ops.file("/a/target/x.txt", "цель")
        ops.link("/a/l")
        // Обзор показывает ссылку как папку — удаляется только сама ссылка.
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }).delete(listOf(item("/a/l", true)))
        assertEquals(1, res.done)
        assertTrue(res.failures.isEmpty())
        assertFalse(ops.links.contains("/a/l"))
        assertEquals("цель", ops.text("/a/target/x.txt"))
    }

    @Test
    fun linkIsNotCountedInEstimate() {
        val ops = MemOps()
        ops.file("/a/f.txt", "12345")
        ops.link("/a/l")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }).copy(listOf(item("/a", true)), "/dest")
        // Ссылка в оценку объёма не входит: сбой есть, но цель и файлы целы.
        assertEquals(1, res.failures.size)
        assertEquals("12345", ops.text("/dest/a/f.txt"))
    }
}
