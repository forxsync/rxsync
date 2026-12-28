package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.Protocol

/** Опции rsync архива и восстановления, ключ кэша, разбор строки хода. */
class ArchiveArgsTest {

    private fun profile(block: Profile.() -> Unit = {}): Profile =
        Profile("p1").apply(block)

    @Test
    fun encryptBaseArgsStartsWithStatsProgressAndDash8() {
        val p = profile { direction = Direction.LOCAL }
        val args = ArchiveArgs.encryptBaseArgs(p, isSsh = false, helperCmd = null, keepDelete = true)
        assertEquals(listOf("--stats", "--info=progress2", "-8"), args.take(3))
    }

    @Test
    fun encryptBaseArgsKeepsDefaultsAndAddsRecursiveTimes() {
        val p = profile { direction = Direction.LOCAL }
        val args = ArchiveArgs.encryptBaseArgs(p, isSsh = false, helperCmd = null, keepDelete = true)
        assertTrue(args.contains("-v"))
        assertTrue(args.contains("--no-perms"))
        assertTrue(args.contains("-r"))
        assertTrue(args.contains("-t"))
        assertEquals(1, args.count { it == "-r" })
        assertEquals(1, args.count { it == "-t" })
    }

    @Test
    fun encryptBaseArgsFiltersDash8DashNAndDeleteByKeepDelete() {
        val p = profile {
            direction = Direction.LOCAL
            options = listOf("-v", "-8", "-n", "--delete", "-a")
            optionsSet = true
        }
        val keep = ArchiveArgs.encryptBaseArgs(p, isSsh = false, helperCmd = null, keepDelete = true)
        val drop = ArchiveArgs.encryptBaseArgs(p, isSsh = false, helperCmd = null, keepDelete = false)
        assertTrue(keep.contains("--delete"))
        assertFalse(drop.contains("--delete"))
        assertEquals(1, keep.count { it == "-8" })
        assertFalse(keep.contains("-n"))
        assertFalse(keep.contains("-r"))
        assertFalse(keep.contains("-t"))
    }

    @Test
    fun encryptBaseArgsSshAddsHelperAndRsyncPathOnlyIfCustom() {
        val p = profile { direction = Direction.TO_SERVER }
        val args = ArchiveArgs.encryptBaseArgs(p, isSsh = true, helperCmd = "/data/bin/rxssh", keepDelete = true)
        assertTrue(args.contains("-e"))
        assertEquals("/data/bin/rxssh", args[args.indexOf("-e") + 1])
        assertFalse(args.any { it.startsWith("--rsync-path") })
        assertFalse(args.any { it.startsWith("--port") })

        p.sshRsyncPath = " /usr/local/bin/rsync "
        val args2 = ArchiveArgs.encryptBaseArgs(p, isSsh = true, helperCmd = "/data/bin/rxssh", keepDelete = true)
        assertTrue(args2.contains("--rsync-path=/usr/local/bin/rsync"))
    }

    @Test
    fun encryptBaseArgsDaemonToServerAddsPort() {
        val p = profile {
            direction = Direction.TO_SERVER
            protocol = Protocol.DAEMON
            port = 1873
        }
        val args = ArchiveArgs.encryptBaseArgs(p, isSsh = false, helperCmd = null, keepDelete = true)
        assertTrue(args.contains("--port=1873"))
        p.direction = Direction.FROM_SERVER
        assertFalse(ArchiveArgs.encryptBaseArgs(p, isSsh = false, helperCmd = null, keepDelete = true)
            .any { it.startsWith("--port") })
    }

    @Test
    fun restoreBaseArgsStartsWithDash8AndFiltersForbiddenOptions() {
        val p = profile {
            direction = Direction.TO_SERVER
            options = listOf("-v", "-n", "--delete", "-c", "--stats", "--info=progress2", "-8", "--compress")
            optionsSet = true
        }
        val args = ArchiveArgs.restoreBaseArgs(p, local = false, isSsh = false, helperCmd = null)
        assertEquals("-8", args.first())
        assertTrue(args.contains("-v"))
        assertTrue(args.contains("--compress"))
        assertTrue(args.contains("-t"))
        assertFalse(args.contains("-n"))
        assertFalse(args.contains("--delete"))
        assertFalse(args.contains("-c"))
        assertFalse(args.contains("--stats"))
        assertFalse(args.any { it.startsWith("--info=") })
        assertEquals(1, args.count { it == "-8" })
    }

    @Test
    fun restoreBaseArgsLocalAddsNoRemoteFlags() {
        val p = profile { direction = Direction.LOCAL }
        val args = ArchiveArgs.restoreBaseArgs(p, local = true, isSsh = false, helperCmd = null)
        assertFalse(args.contains("-e"))
        assertFalse(args.any { it.startsWith("--rsync-path") })
        assertFalse(args.any { it.startsWith("--port") })
    }

    @Test
    fun restoreBaseArgsSshAddsHelperAndRsyncPath() {
        val p = profile {
            direction = Direction.TO_SERVER
            sshRsyncPath = "/usr/bin/rsync"
        }
        val args = ArchiveArgs.restoreBaseArgs(p, local = false, isSsh = true, helperCmd = "rxssh")
        assertEquals("rxssh", args[args.indexOf("-e") + 1])
        assertTrue(args.contains("--rsync-path=/usr/bin/rsync"))
    }

    @Test
    fun restoreBaseArgsDaemonAddsPort() {
        val p = profile {
            direction = Direction.TO_SERVER
            protocol = Protocol.DAEMON
            port = 2888
        }
        val args = ArchiveArgs.restoreBaseArgs(p, local = false, isSsh = false, helperCmd = null)
        assertTrue(args.contains("--port=2888"))
    }

    @Test
    fun parseProgressRejectsPercentBeyondHundred() {
        // Процент из строки сервера только 0–100; «200%» — не строка хода.
        assertNull(ArchiveArgs.parseProgress("f 200% 1MB/s 0:00:01"))
        assertEquals(
            ArchiveArgs.Progress("f", 100, "1MB/s", "0:00:01"),
            ArchiveArgs.parseProgress("f 100% 1MB/s 0:00:01")
        )
        assertEquals(
            ArchiveArgs.Progress("f", 0, "0B/s", "0:00:00"),
            ArchiveArgs.parseProgress("f 0% 0B/s 0:00:00")
        )
    }

    @Test
    fun allowDeleteSeesDeleteInDefaultsAndOwnOptions() {
        val p = profile { direction = Direction.LOCAL }
        assertFalse(ArchiveArgs.allowDelete(p))
        p.options = listOf("-v", "--delete")
        p.optionsSet = true
        assertTrue(ArchiveArgs.allowDelete(p))
    }

    @Test
    fun cacheKeyStripsEntryPrefix() {
        assertEquals("sub/f.txt", ArchiveArgs.cacheKey("root/sub/f.txt", "root/"))
        assertEquals("root/sub/f.txt", ArchiveArgs.cacheKey("root/sub/f.txt", "other/"))
        assertEquals("", ArchiveArgs.cacheKey("root/", "root/"))
    }

    @Test
    fun parseProgressReadsProgress2Line() {
        val p = ArchiveArgs.parseProgress(" backup.tar  45%   12.34MB/s    0:00:07 ")
        assertEquals(ArchiveArgs.Progress("backup.tar", 45, "12.34MB/s", "0:00:07"), p)
    }

    @Test
    fun parseProgressIgnoresTailAndRejectsNonProgress() {
        val p = ArchiveArgs.parseProgress("f.bin 100% 1.00GB/s 0:00:00 (xfr#1, to-chk=0/2)")
        assertEquals(ArchiveArgs.Progress("f.bin", 100, "1.00GB/s", "0:00:00"), p)
        assertNull(ArchiveArgs.parseProgress("sending incremental file list"))
        assertNull(ArchiveArgs.parseProgress("Number of files: 3"))
        assertNull(ArchiveArgs.parseProgress(""))
    }
}
