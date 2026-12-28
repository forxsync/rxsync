package org.rxsync.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.rxsync.crypto.TransitCrypto

/** Файловые операции архива: обход, sha256, атомарная копия, индекс, уборка. */
class ArchiveFsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    companion object {
        private lateinit var sealedIndex: ByteArray
        private val dataKey = ByteArray(32) { 0x55 }

        @BeforeClass
        @JvmStatic
        fun buildIndex() {
            val manifest = ArchiveManifest(
                listOf(ArchiveManifest.Entry("a/f.bin", 42, 1700000000000, "aa".repeat(32), "o1"))
            )
            sealedIndex = TransitCrypto.sealIndex(manifest.toJson(), dataKey, "пароль".toCharArray())
        }
    }

    private fun entry() = ArchiveManifest.Entry("p", 10, 1000, "h", "o")

    @Test
    fun walkFilesCollectsSortedPrefixedPaths() {
        val root = tmp.newFolder("src")
        File(root, "b.txt").writeText("b")
        File(root, "a.txt").writeText("a")
        val sub = File(root, "sub").apply { mkdirs() }
        File(sub, "c.txt").writeText("c")
        val out = ArrayList<ArchiveFs.PlanItem>()
        ArchiveFs.walkFiles(root, "root", out, emptyMap())
        assertEquals(listOf("root/a.txt", "root/b.txt", "root/sub/c.txt"), out.map { it.path })
        assertEquals(listOf(1L, 1L, 1L), out.map { it.size })
    }

    @Test
    fun walkFilesSkipsEmptyAndMissingDirs() {
        val out = ArrayList<ArchiveFs.PlanItem>()
        ArchiveFs.walkFiles(tmp.newFolder("empty"), "root", out, emptyMap())
        ArchiveFs.walkFiles(File(tmp.root, "missing"), "root", out, emptyMap())
        assertTrue(out.isEmpty())
    }

    @Test
    fun walkFilesSkipsDirectorySymlink() {
        val root = tmp.newFolder("src2")
        val outside = tmp.newFolder("outside2")
        File(outside, "secret.txt").writeText("s")
        java.nio.file.Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
        val out = ArrayList<ArchiveFs.PlanItem>()
        // Ссылка каталога не раскрывается: файлы снаружи в план не попадают.
        ArchiveFs.walkFiles(root, "root", out, emptyMap())
        assertTrue(out.isEmpty())
    }

    @Test
    fun planItemNeedsWorkOnNewChangedAndSameFiles() {
        assertTrue(ArchiveFs.PlanItem("p", File("f"), 1, 2, null).needsWork)
        assertTrue(ArchiveFs.PlanItem("p", File("f"), 2, 2, entry()).needsWork)
        assertTrue(ArchiveFs.PlanItem("p", File("f"), 1, 3, entry()).needsWork)
        assertFalse(ArchiveFs.PlanItem("p", File("f"), 10, 1000, entry()).needsWork)
    }

    @Test
    fun sha256MatchesKnownDigest() {
        val f = tmp.newFile("data.bin")
        f.writeBytes("hello world".toByteArray())
        assertEquals(
            "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9",
            ArchiveFs.sha256(f)
        )
    }

    @Test
    fun copyAtomicCopiesContentAndLeavesNoPart() {
        val src = tmp.newFile("s.bin")
        src.writeBytes(ByteArray(200_000) { (it % 251).toByte() })
        val dst = File(tmp.root, "d.bin")
        ArchiveFs.copyAtomic(src, dst)
        assertTrue(dst.isFile)
        assertArrayEquals(src.readBytes(), dst.readBytes())
        assertFalse(File(tmp.root, "d.bin.part").exists())
    }

    @Test
    fun copyAtomicFromMissingSourceThrowsAndRemovesPart() {
        val src = File(tmp.root, "missing.bin")
        val dst = File(tmp.root, "d.bin")
        var thrown = false
        try {
            ArchiveFs.copyAtomic(src, dst)
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue(thrown)
        assertFalse(dst.exists())
        assertFalse(File(tmp.root, "d.bin.part").exists())
    }

    @Test
    fun readIndexReturnsManifestForRightKey() {
        val f = tmp.newFile("index")
        f.writeBytes(sealedIndex)
        val m = ArchiveFs.readIndex(f, dataKey)
        assertEquals("a/f.bin", m?.entries?.single()?.path)
    }

    @Test
    fun readIndexReturnsNullForWrongKeyCorruptAndMissing() {
        val f = tmp.newFile("index")
        f.writeBytes(sealedIndex)
        val wrong = ByteArray(32) { 0x66 }
        assertNull(ArchiveFs.readIndex(f, wrong))
        val corrupt = sealedIndex.copyOf()
        corrupt[corrupt.size / 2] = (corrupt[corrupt.size / 2].toInt() xor 0x01).toByte()
        f.writeBytes(corrupt)
        assertNull(ArchiveFs.readIndex(f, dataKey))
        assertNull(ArchiveFs.readIndex(File(tmp.root, "no-such-index"), dataKey))
    }

    @Test
    fun readIndexRejectsOversizedFile() {
        val f = tmp.newFile("big")
        f.writeBytes(ByteArray((ArchiveFs.MAX_INDEX_BYTES + 1).toInt()))
        assertNull(ArchiveFs.readIndex(f, dataKey))
    }

    @Test
    fun hasPlainFindsOnlyFilesInDirectories() {
        val empty = tmp.newFolder("empty")
        val withNested = tmp.newFolder("nested")
        File(File(withNested, "sub").apply { mkdirs() }, "f.txt").writeText("x")
        assertFalse(ArchiveFs.hasPlain(emptyList()))
        assertFalse(ArchiveFs.hasPlain(listOf(empty)))
        assertFalse(ArchiveFs.hasPlain(listOf(File(tmp.root, "not-a-dir"))))
        assertTrue(ArchiveFs.hasPlain(listOf(empty, withNested)))
    }

    @Test
    fun containsFileSeesNestedFilesOnly() {
        val empty = tmp.newFolder("c-empty")
        assertFalse(ArchiveFs.containsFile(empty))
        val nested = tmp.newFolder("c-nested")
        File(File(nested, "a/b").apply { mkdirs() }, "f").writeText("x")
        assertTrue(ArchiveFs.containsFile(nested))
        assertFalse(ArchiveFs.containsFile(File(tmp.root, "missing-c")))
    }

    @Test
    fun removeEmptyInsideKeepsRootAndNonEmptyFolders() {
        val root = tmp.newFolder("r")
        val emptySub = File(root, "empty").apply { mkdirs() }
        val kept = File(root, "kept").apply { mkdirs() }
        File(kept, "f").writeText("x")
        ArchiveFs.removeEmptyInside(root)
        assertTrue(root.exists())
        assertFalse(emptySub.exists())
        assertTrue(kept.exists())
    }

    @Test
    fun removeSubdirsRemovesWholeEmptyChain() {
        val chain = File(File(tmp.root, "a/b/c").also { it.mkdirs() }, "")
        ArchiveFs.removeSubdirs(File(tmp.root, "a"))
        assertFalse(File(tmp.root, "a").exists())
        assertFalse(chain.exists())
        val kept = tmp.newFolder("k")
        File(kept, "f").writeText("x")
        ArchiveFs.removeSubdirs(kept)
        assertTrue(kept.exists())
    }

    @Test
    fun wipeTreeRemovesFilesAndDirs() {
        val root = tmp.newFolder("w")
        File(root, "f.bin").writeText("secret")
        File(File(root, "sub").apply { mkdirs() }, "g.bin").writeText("more")
        ArchiveFs.wipeTree(root)
        assertFalse(root.exists())
    }

    private fun assertArrayEquals(expected: ByteArray, actual: ByteArray) {
        assertTrue(expected.contentEquals(actual))
    }
}
