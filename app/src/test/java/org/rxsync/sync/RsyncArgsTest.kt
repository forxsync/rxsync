package org.rxsync.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.Protocol

/** Командная строка rsync, адрес модуля и демона, разбор чисел и размеров. */
class RsyncArgsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun profile() = Profile("p1")

    @Test
    fun buildArgsStartsWithPathAndServiceOptions() {
        val p = profile()
        p.direction = Direction.LOCAL
        val args = RsyncArgs.buildArgs("/usr/bin/rsync", p, "/a", "/b")
        assertEquals(
            listOf("/usr/bin/rsync", "--stats", "--info=progress2", "-8"),
            args.take(4)
        )
        assertTrue(args.contains("-v"))
        assertTrue(args.contains("-r"))
        assertTrue(args.contains("-t"))
        assertTrue(args.contains("--no-perms"))
        assertEquals("/a", args[args.size - 2])
        assertEquals("/b", args.last())
    }

    @Test
    fun buildArgsUsesProfileOptionsAndSkipsSecondDash8() {
        val p = profile()
        p.direction = Direction.LOCAL
        p.options = listOf("-v", "-8", "--bwlimit=100")
        p.optionsSet = true
        val args = RsyncArgs.buildArgs("rsync", p, "/a", "/b")
        assertTrue(args.contains("--bwlimit=100"))
        assertFalse(args.contains("-r"))
        assertEquals(1, args.count { it == "-8" })
    }

    @Test
    fun buildArgsAddsPortOnlyForDaemonNotSshOrLocal() {
        val p = profile()
        p.direction = Direction.TO_SERVER
        p.protocol = Protocol.DAEMON
        p.port = 1873
        assertTrue(RsyncArgs.buildArgs("rsync", p, "/a", "/b").contains("--port=1873"))
        p.protocol = Protocol.SSH
        assertFalse(RsyncArgs.buildArgs("rsync", p, "/a", "/b").contains("--port=1873"))
        p.direction = Direction.LOCAL
        p.protocol = Protocol.DAEMON
        assertFalse(RsyncArgs.buildArgs("rsync", p, "/a", "/b").contains("--port=1873"))
    }

    @Test
    fun buildArgsBackupDirFromTrashRoot() {
        val p = profile()
        p.direction = Direction.TO_SERVER
        p.options = listOf("-v", "-r", "--backup")
        p.optionsSet = true
        val now = 1_800_000_000_000L
        val dir = "/.rxsync-trash/" + org.rxsync.ops.TrashRules.dateName(now) + "/backup/Docs"
        val args = RsyncArgs.buildArgs("rsync", p, "/a", "/b", now = now, backupDir = dir)
        assertTrue(args.contains("--backup-dir=$dir"))
    }

    @Test
    fun buildArgsPutsExtraBeforeSourceAndTarget() {
        val p = profile()
        p.direction = Direction.LOCAL
        val args = RsyncArgs.buildArgs("rsync", p, "/a", "/b", listOf("--fake-super", "--xattrs"))
        assertTrue(args.indexOf("--fake-super") < args.indexOf("/a"))
        assertTrue(args.indexOf("--xattrs") < args.indexOf("/a"))
    }

    @Test
    fun buildArgsExcludesTrashAndAddsBackupDirForBackupOption() {
        val p = profile()
        p.direction = Direction.LOCAL
        val now = 1798743600000L
        val args = RsyncArgs.buildArgs("rsync", p, "/a", "/b", now = now)
        assertTrue(args.contains("--exclude=.rxsync-trash"))
        assertFalse(args.any { it.startsWith("--backup-dir=") })
        p.options = listOf("-v", "-r", "--delete", "--backup")
        p.optionsSet = true
        val a2 = RsyncArgs.buildArgs("rsync", p, "/a", "/b", now = now)
        assertTrue(a2.contains("--backup-dir=.rxsync-trash/" + org.rxsync.ops.TrashRules.dateName(now)))
        // Без опции «резервная папка» папка резерва не подставляется.
        p.options = listOf("-v", "-r", "--delete")
        val a3 = RsyncArgs.buildArgs("rsync", p, "/a", "/b", now = now)
        assertFalse(a3.any { it.startsWith("--backup-dir=") })
    }

    @Test
    fun modulePathStripsLeadingSlash() {
        assertEquals("data", RsyncArgs.modulePath("/data"))
        assertEquals("", RsyncArgs.modulePath("/"))
        assertEquals("data/", RsyncArgs.modulePath("/data/"))
        assertEquals("x /y", RsyncArgs.modulePath(" x /y "))
    }

    @Test
    fun hostPrefixBuildsUserAtHostColonColon() {
        val p = profile()
        p.rsyncUser = "user"
        p.host = "192.168.1.107"
        assertEquals("user@192.168.1.107::", RsyncArgs.hostPrefix(p))
        p.rsyncUser = "  "
        assertEquals("192.168.1.107::", RsyncArgs.hostPrefix(p))
    }

    @Test
    fun hostPrefixBracketsIpv6() {
        val p = profile()
        p.rsyncUser = "u"
        p.host = "2a03:d9c0:2000::d6"
        assertEquals("u@[2a03:d9c0:2000::d6]::", RsyncArgs.hostPrefix(p))
    }

    @Test
    fun parseNumStripsSeparatorsAndReturnsZeroForGarbage() {
        assertEquals(1234567L, RsyncArgs.parseNum("1,234,567"))
        assertEquals(42L, RsyncArgs.parseNum(" 42 "))
        assertEquals(1234L, RsyncArgs.parseNum("1 234"))
        assertEquals(0L, RsyncArgs.parseNum("abc"))
        assertEquals(0L, RsyncArgs.parseNum(""))
    }

    @Test
    fun parseSizeHandlesUnitsAndGarbage() {
        assertEquals(1234567L, RsyncArgs.parseSize("1,234,567"))
        assertEquals(512L, RsyncArgs.parseSize("512"))
        assertEquals(1024L, RsyncArgs.parseSize("1K"))
        assertEquals(1572864L, RsyncArgs.parseSize("1.5M"))
        assertEquals(1073741824L, RsyncArgs.parseSize("1G"))
        assertEquals(1073741824L, RsyncArgs.parseSize("1GiB"))
        assertEquals(1073741824L, RsyncArgs.parseSize("1 GB"))
        assertEquals(11070278205L, RsyncArgs.parseSize("10.31G"))
        assertEquals(-1L, RsyncArgs.parseSize("abc"))
        assertEquals(-1L, RsyncArgs.parseSize(""))
    }

    @Test
    fun deleteExtraneousRemovesUnknownFilesAndEmptyFolders() {
        val root = tmp.newFolder("d")
        File(root, "a.txt").writeText("a")
        File(root, "drop.txt").writeText("d")
        val sub = File(root, "sub").apply { mkdirs() }
        File(sub, "b.txt").writeText("b")
        val deep = File(sub, "deep").apply { mkdirs() }
        File(deep, "c.txt").writeText("c")
        val n = RsyncArgs.deleteExtraneous(root, "", setOf("a.txt", "sub/b.txt"))
        assertEquals(2, n)
        assertTrue(File(root, "a.txt").exists())
        assertFalse(File(root, "drop.txt").exists())
        assertTrue(File(sub, "b.txt").exists())
        assertFalse(File(deep, "c.txt").exists())
        assertFalse(deep.exists())
        assertTrue(sub.exists())
    }

    @Test
    fun deleteExtraneousMatchesKeepByPrefixedPath() {
        val root = tmp.newFolder("p")
        File(root, "a.txt").writeText("a")
        File(root, "b.txt").writeText("b")
        val n = RsyncArgs.deleteExtraneous(root, "root", setOf("root/a.txt"))
        assertEquals(1, n)
        assertTrue(File(root, "a.txt").exists())
        assertFalse(File(root, "b.txt").exists())
    }

    @Test
    fun deleteExtraneousMissingDirReturnsZero() {
        assertEquals(0, RsyncArgs.deleteExtraneous(File(tmp.root, "none"), "", emptySet()))
    }

    @Test
    fun deleteExtraneousDoesNotEnterDirectorySymlink() {
        val root = tmp.newFolder("mirror")
        val outside = tmp.newFolder("outside")
        File(outside, "secret.txt").writeText("s")
        File(outside, "keepme.txt").writeText("k")
        java.nio.file.Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
        // Ссылка каталога — обычная запись: внутрь не входим, файлы снаружи целы,
        // удаляется только сама ссылка (её нет в keep).
        val n = RsyncArgs.deleteExtraneous(root, "", emptySet())
        assertEquals(1, n)
        assertFalse(java.nio.file.Files.exists(File(root, "link").toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        assertTrue(File(outside, "secret.txt").exists())
        assertTrue(File(outside, "keepme.txt").exists())
    }

    @Test
    fun mkdirMissingRecognizesOnlyMissingParentFolder() {
        assertTrue(
            RsyncArgs.mkdirMissing(
                "rsync: [receiver] mkdir \"/lab/labtest\" (in rw-auth) failed: No such file or directory (2)"
            )
        )
        assertTrue(
            RsyncArgs.mkdirMissing(
                "mkdir \"/lab/labtest\" failed: No such file or directory"
            )
        )
        assertFalse(RsyncArgs.mkdirMissing("mkdir \"/lab/labtest\" failed: Permission denied (13)"))
        assertFalse(RsyncArgs.mkdirMissing("mkdir \"/lab/labtest\" failed: File exists (17)"))
        assertFalse(RsyncArgs.mkdirMissing("sending incremental file list"))
        assertFalse(RsyncArgs.mkdirMissing(""))
    }
}
