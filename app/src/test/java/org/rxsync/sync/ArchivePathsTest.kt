package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Проверки путей и имён из индекса архива: защита от выхода за папку назначения. */
class ArchivePathsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun relativePathsAreSafe() {
        assertTrue(ArchivePaths.safeRelative("a.txt"))
        assertTrue(ArchivePaths.safeRelative("dir/a.txt"))
        assertTrue(ArchivePaths.safeRelative("a/b/c/d.bin"))
        assertTrue(ArchivePaths.safeRelative("..hidden"))
        assertTrue(ArchivePaths.safeRelative("a..b/c"))
        assertTrue(ArchivePaths.safeRelative("имя с пробелом.txt"))
    }

    @Test
    fun traversalAndAbsolutePathsAreRejected() {
        assertFalse(ArchivePaths.safeRelative(""))
        assertFalse(ArchivePaths.safeRelative("/etc/passwd"))
        assertFalse(ArchivePaths.safeRelative("../secret"))
        assertFalse(ArchivePaths.safeRelative("a/../../secret"))
        assertFalse(ArchivePaths.safeRelative("a/.."))
        assertFalse(ArchivePaths.safeRelative("./a"))
        assertFalse(ArchivePaths.safeRelative("a/./b"))
        assertFalse(ArchivePaths.safeRelative("a//b"))
        assertFalse(ArchivePaths.safeRelative("a/"))
        assertFalse(ArchivePaths.safeRelative("a\u0000b"))
    }

    @Test
    fun backslashIsNotSeparatorButNotRejectedInPaths() {
        // Обратная косая черта в пути — обычный символ имени файла на Android;
        // запрет касается только имени объекта.
        assertTrue(ArchivePaths.safeRelative("a\\b"))
        assertFalse(ArchivePaths.safeObjectName("a\\b"))
    }

    @Test
    fun objectNamesAreSimple() {
        assertTrue(ArchivePaths.safeObjectName("abc123"))
        assertTrue(ArchivePaths.safeObjectName("0123456789abcdef"))
        assertFalse(ArchivePaths.safeObjectName(""))
        assertFalse(ArchivePaths.safeObjectName("."))
        assertFalse(ArchivePaths.safeObjectName(".."))
        assertFalse(ArchivePaths.safeObjectName("a/b"))
        assertFalse(ArchivePaths.safeObjectName("../a"))
        assertFalse(ArchivePaths.safeObjectName("a\\b"))
        assertFalse(ArchivePaths.safeObjectName("a\u0000b"))
    }

    @Test
    fun pathsInsideRoot() {
        val root = File(tmp.root, "dest").apply { mkdirs() }.canonicalFile
        val inside = File(root, "sub/file.txt")
        val sibling = File(tmp.root, "dest-other/file.txt")
        assertTrue(ArchivePaths.insideRoot(inside, root))
        assertTrue(ArchivePaths.insideRoot(File(root, "file.txt"), root))
        assertFalse(ArchivePaths.insideRoot(sibling, root))
        assertFalse(ArchivePaths.insideRoot(File(tmp.root, "elsewhere"), root))
    }

    @Test
    fun symlinkLeavingRootIsRejected() {
        val root = File(tmp.root, "dest2").apply { mkdirs() }.canonicalFile
        val outside = File(tmp.root, "outside").apply { mkdirs() }
        val link = File(root, "link")
        java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath())
        assertFalse(ArchivePaths.insideRoot(File(link, "file.txt"), root))
    }

    @Test
    fun baseNameReturnsLastFolderOfPath() {
        assertEquals("Download", ArchivePaths.baseName("/storage/Download"))
        assertEquals("APK", ArchivePaths.baseName("Backup/Test/APK"))
        assertEquals("x", ArchivePaths.baseName("/x/"))
        assertEquals("x", ArchivePaths.baseName("/x"))
        assertEquals("", ArchivePaths.baseName(""))
        assertEquals("", ArchivePaths.baseName("/"))
        assertEquals("b", ArchivePaths.baseName(" /a/b "))
    }

    @Test
    fun sourceNameGivesRootForServerRootAndKeepsFolderName() {
        assertEquals("Download", ArchivePaths.sourceName("/storage/Download"))
        assertEquals("sub", ArchivePaths.sourceName("ro/sub"))
        assertEquals("root", ArchivePaths.sourceName("/"))
        assertEquals("root", ArchivePaths.sourceName("///"))
        assertEquals("root", ArchivePaths.sourceName(" / "))
        assertEquals("", ArchivePaths.sourceName(""))
        assertTrue(ArchivePaths.isRoot("/"))
        assertTrue(ArchivePaths.isRoot(" // "))
        assertFalse(ArchivePaths.isRoot(""))
        assertFalse(ArchivePaths.isRoot("/a"))
    }
}
