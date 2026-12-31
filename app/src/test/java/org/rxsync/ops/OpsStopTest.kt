package org.rxsync.ops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Остановка задания: итог, буфер «Вырезать» и недокопированная папка назначения. */
class OpsStopTest {

    private fun item(path: String, dir: Boolean = false): OpsItem =
        OpsItem(path, OpsPath.name(path), dir, 0L)

    @Test
    fun stopMarksSummaryAndIsNotAFailure() {
        val ops = MemOps()
        ops.file("/a/1.txt", "один")
        ops.file("/a/2.txt", "два")
        ops.dir("/b")
        var stop = false
        ops.afterWriteClose = { stop = true }
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }, { stop })
            .copy(listOf(item("/a/1.txt"), item("/a/2.txt")), "/b")
        assertEquals(1, res.done)
        assertEquals(0, res.skipped)
        assertTrue(res.failures.isEmpty())
        assertTrue(res.stopped)
        // После остановки полный перенос не засчитывается: буфер «Вырезать» остаётся.
        assertFalse(res.complete)
        assertEquals("один", ops.text("/b/1.txt"))
        assertNull(ops.text("/b/2.txt"))
        assertEquals("два", ops.text("/a/2.txt"))
    }

    @Test
    fun stopInsideFolderRemovesPartialFolder() {
        val ops = MemOps()
        ops.file("/a/1.txt", "один")
        ops.file("/a/2.txt", "два")
        ops.dir("/b")
        var stop = false
        ops.afterOpen = { stop = true }
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }, { stop })
            .copy(listOf(item("/a", true)), "/b")
        assertEquals(0, res.done)
        assertTrue(res.failures.isEmpty())
        assertTrue(res.stopped)
        assertFalse(ops.dirs.contains("/b/a"))
        assertNull(ops.text("/b/a/1.txt"))
        assertEquals("один", ops.text("/a/1.txt"))
    }

    @Test
    fun stopInsideMergedFolderKeepsDestination() {
        val ops = MemOps()
        ops.file("/b/a/x.txt", "прежний")
        ops.file("/a/1.txt", "один")
        ops.file("/a/2.txt", "два")
        var stop = false
        ops.afterOpen = { stop = true }
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.MERGE }, { stop })
            .copy(listOf(item("/a", true)), "/b")
        assertEquals(0, res.done)
        assertTrue(res.stopped)
        // Папку, в которую шло слияние, не удаляем: в ней было чужое содержимое.
        assertEquals("прежний", ops.text("/b/a/x.txt"))
        assertTrue(ops.dirs.contains("/b/a"))
    }

    @Test
    fun stoppedSummaryIsNotComplete() {
        assertFalse(OpsSummary(1, 0, emptyList(), stopped = true).complete)
        assertTrue(OpsSummary(1, 0, emptyList(), stopped = false).complete)
    }
}
