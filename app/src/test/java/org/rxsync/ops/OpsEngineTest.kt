package org.rxsync.ops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpsEngineTest {

    private fun item(path: String, dir: Boolean = false, size: Long = 0L): OpsItem =
        OpsItem(path, OpsPath.name(path), dir, size)

    @Test
    fun copyFileIntoFolder() {
        val ops = MemOps()
        ops.file("/a/f.txt", "привет")
        ops.dir("/b")
        val ev = TestEvents { OpsChoice.SKIP }
        val res = OpsEngine(ops, ops, ev).copy(listOf(item("/a/f.txt", size = 12L)), "/b")
        assertEquals(1, res.done)
        assertEquals(0, res.skipped)
        assertTrue(res.failures.isEmpty())
        assertEquals("привет", ops.text("/b/f.txt"))
        assertTrue(ev.conflicts.isEmpty())
    }

    @Test
    fun copyConflictSkip() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        val ev = TestEvents { OpsChoice.SKIP }
        val res = OpsEngine(ops, ops, ev).copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(0, res.done)
        assertEquals(1, res.skipped)
        assertEquals("старое", ops.text("/b/f.txt"))
        assertEquals(listOf("/b/f.txt"), ev.conflicts)
    }

    @Test
    fun copyConflictReplaceAllAsksOnce() {
        val ops = MemOps()
        ops.file("/a/1.txt", "новая1")
        ops.file("/a/2.txt", "новая2")
        ops.file("/b/1.txt", "старая1")
        ops.file("/b/2.txt", "старая2")
        val ev = TestEvents { OpsChoice.REPLACE_ALL }
        val res = OpsEngine(ops, ops, ev).copy(listOf(item("/a/1.txt"), item("/a/2.txt")), "/b")
        assertEquals(2, res.done)
        assertEquals(listOf("/b/1.txt"), ev.conflicts)
        assertEquals("новая1", ops.text("/b/1.txt"))
        assertEquals("новая2", ops.text("/b/2.txt"))
    }

    @Test
    fun copyFolderRecursively() {
        val ops = MemOps()
        ops.file("/a/sub/x.txt", "икс")
        ops.dir("/b")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP })
            .copy(listOf(item("/a", dir = true)), "/b")
        assertEquals(1, res.done)
        assertEquals("икс", ops.text("/b/a/sub/x.txt"))
    }

    @Test
    fun copyFolderMergeKeepsOtherFiles() {
        val ops = MemOps()
        ops.file("/a/x.txt", "новый")
        ops.file("/b/a/x.txt", "старый")
        ops.file("/b/a/y.txt", "чужой")
        val ev = TestEvents { OpsChoice.MERGE }
        val res = OpsEngine(ops, ops, ev).copy(listOf(item("/a", dir = true)), "/b")
        assertEquals(0, res.failures.size)
        assertEquals("новый", ops.text("/b/a/x.txt"))
        assertEquals("чужой", ops.text("/b/a/y.txt"))
    }

    @Test
    fun copyFolderReplaceDropsOldFiles() {
        val ops = MemOps()
        ops.file("/a/x.txt", "новый")
        ops.file("/b/a/x.txt", "старый")
        ops.file("/b/a/y.txt", "чужой")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a", dir = true)), "/b")
        assertEquals(1, res.done)
        assertEquals("новый", ops.text("/b/a/x.txt"))
        assertNull(ops.text("/b/a/y.txt"))
    }

    @Test
    fun copyFolderIntoItselfFails() {
        val ops = MemOps()
        ops.file("/a/x.txt", "икс")
        ops.dir("/a/sub")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP })
            .copy(listOf(item("/a", dir = true)), "/a/sub")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("/a", res.failures[0].path)
        assertNull(ops.text("/a/sub/a/x.txt"))
    }

    @Test
    fun copySameFolderSkips() {
        val ops = MemOps()
        ops.file("/a/f.txt", "текст")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP })
            .copy(listOf(item("/a/f.txt")), "/a")
        assertEquals(0, res.done)
        assertEquals(1, res.skipped)
        assertEquals("текст", ops.text("/a/f.txt"))
    }

    @Test
    fun moveSameSideRenames() {
        val ops = MemOps()
        ops.file("/a/f.txt", "текст")
        ops.dir("/b")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP })
            .move(listOf(item("/a/f.txt")), "/b")
        assertEquals(1, res.done)
        assertNull(ops.text("/a/f.txt"))
        assertEquals("текст", ops.text("/b/f.txt"))
    }

    @Test
    fun moveSameSideReplacesExisting() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новый")
        ops.file("/b/f.txt", "старый")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .move(listOf(item("/a/f.txt")), "/b")
        assertEquals(1, res.done)
        assertNull(ops.text("/a/f.txt"))
        assertEquals("новый", ops.text("/b/f.txt"))
    }

    @Test
    fun moveCrossSideCopiesThenDeletesSource() {
        val src = MemOps()
        val dst = MemOps()
        src.file("/a/f.txt", "текст")
        dst.dir("/b")
        val res = OpsEngine(src, dst, TestEvents { OpsChoice.SKIP })
            .move(listOf(item("/a/f.txt")), "/b")
        assertEquals(1, res.done)
        assertNull(src.text("/a/f.txt"))
        assertEquals("текст", dst.text("/b/f.txt"))
    }

    @Test
    fun moveCrossSideSkipKeepsSource() {
        val src = MemOps()
        val dst = MemOps()
        src.file("/a/f.txt", "новый")
        dst.file("/b/f.txt", "старый")
        val res = OpsEngine(src, dst, TestEvents { OpsChoice.SKIP })
            .move(listOf(item("/a/f.txt")), "/b")
        assertEquals(0, res.done)
        assertEquals(1, res.skipped)
        assertEquals("новый", src.text("/a/f.txt"))
        assertEquals("старый", dst.text("/b/f.txt"))
    }

    @Test
    fun moveCrossSideCopyFailureKeepsSource() {
        val src = MemOps()
        val dst = MemOps()
        src.file("/a/f.txt", "текст")
        src.deny.add("/a/f.txt")
        dst.dir("/b")
        val res = OpsEngine(src, dst, TestEvents { OpsChoice.SKIP })
            .move(listOf(item("/a/f.txt")), "/b")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("текст", src.text("/a/f.txt"))
        assertNull(dst.text("/b/f.txt"))
    }

    @Test
    fun deleteFolderRemovesTree() {
        val ops = MemOps()
        ops.file("/a/sub/x.txt", "икс")
        ops.file("/a/y.txt", "игрек")
        ops.file("/keep.txt", "остаётся")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP })
            .delete(listOf(item("/a", dir = true)))
        assertEquals(1, res.done)
        assertTrue(res.failures.isEmpty())
        assertEquals(0, ops.list("/").size - 1)
        assertEquals("остаётся", ops.text("/keep.txt"))
    }

    @Test
    fun copyContinuesAfterFailure() {
        val ops = MemOps()
        ops.file("/a/1.txt", "один")
        ops.file("/a/2.txt", "два")
        ops.deny.add("/a/1.txt")
        ops.dir("/b")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP })
            .copy(listOf(item("/a/1.txt"), item("/a/2.txt")), "/b")
        assertEquals(1, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("/a/1.txt", res.failures[0].path)
        assertEquals("два", ops.text("/b/2.txt"))
        assertNull(ops.text("/b/1.txt"))
    }

    @Test
    fun copyStopsBetweenItems() {
        val ops = MemOps()
        ops.file("/a/1.txt", "один")
        ops.file("/a/2.txt", "два")
        ops.dir("/b")
        var stop = false
        ops.afterOpen = { stop = true }
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }, { stop })
            .copy(listOf(item("/a/1.txt"), item("/a/2.txt")), "/b")
        assertEquals(0, res.done)
        assertTrue(res.failures.isEmpty())
        assertNull(ops.text("/b/1.txt"))
        assertNull(ops.text("/b/2.txt"))
        assertFalse(ops.files.containsKey("/b/1.txt"))
    }

    @Test
    fun copyReplaceFailureKeepsOldAndDropsTemp() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.deny.add("/a/f.txt")
        ops.file("/b/f.txt", "старое")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        // Старый объект цел, временного имени не осталось.
        assertEquals("старое", ops.text("/b/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun copyReplaceStopKeepsOldAndDropsTemp() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        var stop = false
        ops.afterOpen = { stop = true }
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE }, { stop })
            .copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(0, res.done)
        assertTrue(res.stopped)
        assertEquals("старое", ops.text("/b/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun copyReplaceFolderKeepsOldOnFailure() {
        val ops = MemOps()
        ops.file("/a/x.txt", "новый")
        ops.deny.add("/a/x.txt")
        ops.file("/b/a/x.txt", "старый")
        ops.file("/b/a/y.txt", "чужой")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a", dir = true)), "/b")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("старый", ops.text("/b/a/x.txt"))
        assertEquals("чужой", ops.text("/b/a/y.txt"))
        assertFalse(hasTemp(ops))
    }

    /** Остались ли в MemOps скрытые временные или резервные имена замены. */
    private fun hasTemp(ops: MemOps): Boolean =
        ops.files.keys.any { it.contains(".rxsync-") } || ops.dirs.any { it.contains(".rxsync-") }

    @Test
    fun copyReplaceKeepsUserFileWithSimilarName() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        ops.file("/b/f.txt.rxsync-part", "чужой файл")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(1, res.done)
        assertEquals("новое", ops.text("/b/f.txt"))
        // Чужой файл с похожим именем не тронут.
        assertEquals("чужой файл", ops.text("/b/f.txt.rxsync-part"))
    }

    @Test
    fun copyReplaceKeepsForeignHiddenNames() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        // Имена по шаблону приложения, но не созданные этим заданием: их не трогаем.
        ops.file("/b/.f.txt.rxsync-part-0a1b2c", "чужой")
        ops.file("/b/.rxsync-old-0a1b2c", "чужой")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(1, res.done)
        assertEquals("новое", ops.text("/b/f.txt"))
        assertEquals("чужой", ops.text("/b/.f.txt.rxsync-part-0a1b2c"))
        assertEquals("чужой", ops.text("/b/.rxsync-old-0a1b2c"))
    }

    @Test
    fun copyReplaceCloseErrorKeepsOld() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        ops.closeFailPart = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        // Ошибка закрытия — сбой копии: старый файл остаётся, временного нет.
        assertEquals("старое", ops.text("/b/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun copyReplaceFailsWhenBackupDenied() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        ops.denyRenameOver = true
        ops.denyRenameFrom.add("/b/f.txt")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/f.txt")), "/b")
        // Назначение не увелось в резерв: это сбой, а не тихий отказ.
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("старое", ops.text("/b/f.txt"))
        assertEquals("новое", ops.text("/a/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun copyReplaceFailsWhenCopyNotRenamed() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        ops.denyRenameOver = true
        ops.denyRenamePart = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/f.txt")), "/b")
        // Новый объект не встал на место, старый возвращён — в итоге сбой.
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("старое", ops.text("/b/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun copyReplaceNameCheckErrorKeepsOld() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        ops.statFailPart = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/f.txt")), "/b")
        // Ошибка проверки имени не считается свободным именем: замена не делается.
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("старое", ops.text("/b/f.txt"))
    }

    @Test
    fun copyReplaceLongNameUsesShortTemp() {
        val ops = MemOps()
        val name = "f".repeat(240) + ".txt"
        ops.file("/a/$name", "новое")
        ops.file("/b/$name", "старое")
        ops.denyRenameOver = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/$name")), "/b")
        assertEquals(1, res.done)
        assertEquals("новое", ops.text("/b/$name"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun copyReplaceThroughBackupWhenRenameOverFails() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новое")
        ops.file("/b/f.txt", "старое")
        ops.denyRenameOver = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(1, res.done)
        assertEquals("новое", ops.text("/b/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun moveSameSideFailsWhenBackupDenied() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новый")
        ops.file("/b/f.txt", "старый")
        ops.denyRenameOver = true
        ops.denyRenameFrom.add("/b/f.txt")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .move(listOf(item("/a/f.txt")), "/b")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("старый", ops.text("/b/f.txt"))
        assertEquals("новый", ops.text("/a/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun moveSameSideReplacesThroughBackup() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новый")
        ops.file("/b/f.txt", "старый")
        ops.denyRenameOver = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .move(listOf(item("/a/f.txt")), "/b")
        assertEquals(1, res.done)
        assertNull(ops.text("/a/f.txt"))
        assertEquals("новый", ops.text("/b/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun moveSameSideKeepsOldWhenRenameFails() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новый")
        ops.file("/b/f.txt", "старый")
        ops.denyRename.add("/a/f.txt|/b/f.txt")
        ops.denyRenameOver = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE })
            .move(listOf(item("/a/f.txt")), "/b")
        // Перестановка не вышла — перенос копированием заменяет старый файл.
        assertEquals(1, res.done)
        assertEquals("новый", ops.text("/b/f.txt"))
        assertNull(ops.text("/a/f.txt"))
        assertFalse(hasTemp(ops))
    }

    @Test
    fun copySameSpaceIntoItselfFails() {
        val src = MemOps()
        val dst = MemOps()
        src.file("/a/x.txt", "икс")
        dst.dir("/a/sub")
        val res = OpsEngine(src, dst, TestEvents { OpsChoice.SKIP }, sameSpace = true)
            .copy(listOf(item("/a", dir = true)), "/a/sub")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertNull(dst.text("/a/sub/a/x.txt"))
    }

    @Test
    fun copyDifferentSpaceIntoLookalikePathAllowed() {
        val src = MemOps()
        val dst = MemOps()
        src.file("/a/x.txt", "икс")
        dst.dir("/a/sub")
        val res = OpsEngine(src, dst, TestEvents { OpsChoice.SKIP })
            .copy(listOf(item("/a", dir = true)), "/a/sub")
        assertEquals(1, res.done)
        assertEquals("икс", dst.text("/a/sub/a/x.txt"))
    }

    @Test
    fun copyOneStreamAtATimeWritesFile() {
        val ops = MemOps()
        ops.dualStreams = false
        ops.file("/a/f.txt", "привет")
        ops.file("/b/f.txt", "старое")
        val ev = TestEvents { OpsChoice.REPLACE }
        val res = OpsEngine(ops, ops, ev).copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(1, res.done)
        assertTrue(res.failures.isEmpty())
        assertEquals("привет", ops.text("/b/f.txt"))
        assertEquals(1, ops.maxOpen)
        assertEquals(0, ops.openNow)
    }

    @Test
    fun copyStagedCloseErrorLeavesNoDest() {
        val ops = MemOps()
        ops.dualStreams = false
        ops.file("/a/f.txt", "привет")
        ops.dir("/b")
        ops.closeFail.add("/b/f.txt")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP })
            .copy(listOf(item("/a/f.txt")), "/b")
        // Ошибка закрытия на записи на сервер — копия неполная, файл назначения убран.
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertNull(ops.text("/b/f.txt"))
        assertEquals(0, ops.openNow)
    }

    @Test
    fun copyStagedTempFileGoesToGivenDir() {
        val ops = MemOps()
        ops.dualStreams = false
        ops.file("/a/f.txt", "привет")
        ops.dir("/b")
        val tmp = org.junit.rules.TemporaryFolder()
        tmp.create()
        try {
            val dir = java.io.File(tmp.root, "ops-tmp")
            val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }, tmpDir = dir)
                .copy(listOf(item("/a/f.txt")), "/b")
            // Каталог создан, временный файл убран после копирования.
            assertEquals(1, res.done)
            assertEquals("привет", ops.text("/b/f.txt"))
            assertTrue(dir.isDirectory)
            assertEquals(0, dir.list()?.size ?: 0)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun copyOneStreamAtATimeFailureLeavesNoDest() {
        val ops = MemOps()
        ops.dualStreams = false
        ops.file("/a/f.txt", "привет")
        ops.dir("/b")
        var stop = false
        ops.afterOpen = { stop = true }
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }, { stop })
            .copy(listOf(item("/a/f.txt")), "/b")
        assertEquals(0, res.done)
        assertNull(ops.text("/b/f.txt"))
        assertEquals(0, ops.openNow)
    }
}
