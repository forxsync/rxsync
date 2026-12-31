package org.rxsync.ops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.rxsync.data.Profile

/** Переименование и буфер операций: смена имени, замена, пропуск, общий буфер и его сброс. */
class OpsRenameTest {

    @Before
    fun clearClipboard() {
        OpsClipboard.clear()
    }

    private fun item(path: String, dir: Boolean = false): OpsItem =
        OpsItem(path, OpsPath.name(path), dir, 0L)

    @Test
    fun renameFile() {
        val ops = MemOps()
        ops.file("/a/f.txt", "текст")
        val ev = TestEvents { OpsChoice.SKIP }
        val res = OpsEngine(ops, ops, ev).rename(item("/a/f.txt"), "g.txt")
        assertEquals(1, res.done)
        assertTrue(res.failures.isEmpty())
        assertNull(ops.text("/a/f.txt"))
        assertEquals("текст", ops.text("/a/g.txt"))
    }

    @Test
    fun renameSameNameSkips() {
        val ops = MemOps()
        ops.file("/a/f.txt", "текст")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }).rename(item("/a/f.txt"), "f.txt")
        assertEquals(0, res.done)
        assertEquals(1, res.skipped)
        assertEquals("текст", ops.text("/a/f.txt"))
    }

    @Test
    fun renameOverExistingAsksAndReplaces() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новый")
        ops.file("/a/g.txt", "старый")
        val ev = TestEvents { OpsChoice.REPLACE }
        val res = OpsEngine(ops, ops, ev).rename(item("/a/f.txt"), "g.txt")
        assertEquals(1, res.done)
        assertEquals(listOf("/a/g.txt"), ev.conflicts)
        assertEquals("новый", ops.text("/a/g.txt"))
        assertNull(ops.text("/a/f.txt"))
    }

    @Test
    fun renameOverExistingSkipKeepsBoth() {
        val ops = MemOps()
        ops.file("/a/f.txt", "новый")
        ops.file("/a/g.txt", "старый")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }).rename(item("/a/f.txt"), "g.txt")
        assertEquals(0, res.done)
        assertEquals(1, res.skipped)
        assertEquals("новый", ops.text("/a/f.txt"))
        assertEquals("старый", ops.text("/a/g.txt"))
    }

    @Test
    fun renameFolder() {
        val ops = MemOps()
        ops.file("/a/sub/x.txt", "икс")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.SKIP }).rename(item("/a/sub", true), "sub2")
        assertEquals(1, res.done)
        assertEquals("икс", ops.text("/a/sub2/x.txt"))
        assertNull(ops.text("/a/sub/x.txt"))
    }

    @Test
    fun clipboardIsSharedBetweenProfiles() {
        OpsClipboard.put(OpsClip(OpsClip.Mode.COPY, "p1", false, "/a", listOf(item("/a/f.txt"))))
        assertEquals("p1", OpsClipboard.get()?.profileId)
        assertEquals(1, OpsClipboard.get()?.items?.size)
        // Буфер один на приложение: он виден и при работе с другим профилем.
        assertEquals("/a/f.txt", OpsClipboard.get()?.items?.firstOrNull()?.path)
    }

    @Test
    fun clipboardDroppedOnlyForSourceProfile() {
        OpsClipboard.put(OpsClip(OpsClip.Mode.CUT, "p1", false, "/", emptyList()))
        OpsClipboard.dropProfile("p2")
        assertEquals("p1", OpsClipboard.get()?.profileId)
        OpsClipboard.dropProfile("p1")
        assertNull(OpsClipboard.get())
    }

    @Test
    fun clipboardDroppedWhenConnectionChanged() {
        val p = Profile(id = "p1", host = "192.0.2.10", port = 873)
        OpsClipboard.put(OpsClip(OpsClip.Mode.COPY, "p1", true, "/a", listOf(item("/a/f.txt"))))
        val before = OpsClipboard.connKey(p)
        // Имя профиля на буфер не влияет.
        OpsClipboard.dropIfConnChanged("p1", before, OpsClipboard.connKey(p.copy(name = "другое")))
        assertEquals("p1", OpsClipboard.get()?.profileId)
        // Смена адреса — буфер из этого профиля больше не годится.
        OpsClipboard.dropIfConnChanged("p1", before, OpsClipboard.connKey(p.copy(host = "192.0.2.11")))
        assertNull(OpsClipboard.get())
    }

    @Test
    fun clipboardClearedByCommand() {
        OpsClipboard.put(OpsClip(OpsClip.Mode.CUT, "p1", false, "/", emptyList()))
        OpsClipboard.clear()
        assertNull(OpsClipboard.get())
    }

    @Test
    fun cutClipClearedOnlyWhenAllDone() {
        assertTrue(OpsSummary(1, 0, emptyList()).complete)
        // Пропуск или сбой — буфер остаётся, перенос можно повторить.
        assertTrue(!OpsSummary(1, 1, emptyList()).complete)
        assertTrue(!OpsSummary(1, 0, listOf(OpsFailure("/a/f.txt", "нет доступа"))).complete)
        assertTrue(!OpsSummary(0, 0, emptyList()).complete)
    }
    @Test
    fun renameInvalidNameFails() {
        val ops = MemOps()
        ops.file("/a/f.txt", "текст")
        ops.file("/a/keep.txt", "остаётся")
        ops.dir("/a/sub")
        for (bad in listOf(".", "..", "a/b", "a\\b", "a\nb", " ")) {
            val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE }).rename(item("/a/f.txt"), bad)
            assertEquals(0, res.done)
            assertEquals(1, res.failures.size)
        }
        assertEquals("текст", ops.text("/a/f.txt"))
        assertEquals("остаётся", ops.text("/a/keep.txt"))
        assertTrue(ops.dirs.contains("/a/sub"))
    }

    @Test
    fun renameFolderDoesNotOfferMerge() {
        val ops = MemOps()
        ops.file("/a/old/x.txt", "старый")
        ops.file("/a/new/y.txt", "назначение")
        val ev = TestEvents { OpsChoice.SKIP }
        val res = OpsEngine(ops, ops, ev).rename(item("/a/old", true), "new")
        // Слияние при переименовании не предлагается: ответ — пропустить или заменить.
        assertEquals(listOf(false), ev.allows)
        assertEquals(0, res.done)
        assertEquals(1, res.skipped)
        assertEquals("назначение", ops.text("/a/new/y.txt"))
        assertEquals("старый", ops.text("/a/old/x.txt"))
    }

    @Test
    fun renameFolderReplaceRemovesDestination() {
        val ops = MemOps()
        ops.file("/a/old/x.txt", "старый")
        ops.file("/a/new/y.txt", "назначение")
        val ev = TestEvents { OpsChoice.REPLACE }
        val res = OpsEngine(ops, ops, ev).rename(item("/a/old", true), "new")
        assertEquals(1, res.done)
        assertEquals("старый", ops.text("/a/new/x.txt"))
        assertNull(ops.text("/a/new/y.txt"))
    }

    @Test
    fun renameOverKeepsDestinationWhenRenameFails() {
        val ops = MemOps()
        ops.file("/a/old/x.txt", "старый")
        ops.file("/a/new/y.txt", "назначение")
        ops.denyRename.add("/a/old|/a/new")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE }).rename(item("/a/old", true), "new")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        // Не вышло — старый объект назначения возвращён на место, источник цел.
        assertEquals("назначение", ops.text("/a/new/y.txt"))
        assertEquals("старый", ops.text("/a/old/x.txt"))
    }

    @Test
    fun renameFailsWhenBackupDenied() {
        val ops = MemOps()
        ops.file("/a/old/x.txt", "старый")
        ops.file("/a/new/y.txt", "назначение")
        ops.denyRenameOver = true
        ops.denyRenameFrom.add("/a/new")
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE }).rename(item("/a/old", true), "new")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        assertEquals("назначение", ops.text("/a/new/y.txt"))
        assertEquals("старый", ops.text("/a/old/x.txt"))
    }

    @Test
    fun renameReportsKeptBackupWhenReturnFails() {
        val ops = MemOps()
        ops.file("/a/old/x.txt", "старый")
        ops.file("/a/new/y.txt", "назначение")
        ops.denyRenameOver = true
        ops.denyRename.add("/a/old|/a/new")
        ops.denyRenameOld = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE }).rename(item("/a/old", true), "new")
        assertEquals(0, res.done)
        assertEquals(1, res.failures.size)
        // Вернуть старый не удалось: он остался под скрытым именем, а не потерялся.
        assertEquals("старый", ops.text("/a/old/x.txt"))
        assertTrue(ops.dirs.any { it.startsWith("/a/") && it.contains(".rxsync-old-") })
    }

    @Test
    fun renameOverThroughBackupWhenRenameOverFails() {
        val ops = MemOps()
        ops.file("/a/old/x.txt", "старый")
        ops.file("/a/new/y.txt", "назначение")
        ops.denyRenameOver = true
        val res = OpsEngine(ops, ops, TestEvents { OpsChoice.REPLACE }).rename(item("/a/old", true), "new")
        assertEquals(1, res.done)
        assertEquals("старый", ops.text("/a/new/x.txt"))
        assertNull(ops.text("/a/new/y.txt"))
        assertEquals(1, ops.files.size)
    }

    @Test
    fun namesValidation() {
        for (good in listOf("a", "f.txt", "Новая папка", ".скрытый", "a-b (1)")) {
            assertTrue(good, OpsNames.valid(good))
        }
        for (bad in listOf("", " ", ".", "..", "a/b", "a\\b", "a\u0000b", "a\nb", "a\u007fb")) {
            assertTrue(bad, !OpsNames.valid(bad))
        }
    }
}
