package org.rxsync.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Предпросмотр шифрованного запуска по индексу: что шифруется, что убирается из архива. */
class EncryptPreviewTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun entry(path: String, size: Long, mtime: Long) =
        ArchiveManifest.Entry(path, size, mtime, "aa".repeat(32), "o1")

    @Test
    fun plan_counts_new_and_changed_files() {
        val src = tmp.newFolder("src")
        val same = File(src, "a.txt").also { it.writeText("hello") }
        File(src, "c.txt").writeText("new-file")
        val manifest = ArchiveManifest(listOf(entry("src/a.txt", 5, same.lastModified())))
        val plan = EncryptPreview.plan(
            listOf(src), mapOf(src.path to manifest), emptyList(), listOf("-v"), false, emptySet()
        )
        assertEquals(1, plan.files)
        assertEquals(8L, plan.bytes)
        assertEquals(0, plan.deleted)
    }

    @Test
    fun plan_without_index_counts_every_file() {
        val src = tmp.newFolder("src")
        File(src, "a.txt").writeText("hello")
        File(src, "b.txt").writeText("world!")
        val plan = EncryptPreview.plan(listOf(src), emptyMap(), emptyList(), listOf("-v"), false, emptySet())
        assertEquals(2, plan.files)
        assertEquals(11L, plan.bytes)
        assertEquals(0, plan.deleted)
    }

    @Test
    fun plan_counts_missing_entries_as_deleted() {
        val src = tmp.newFolder("src")
        File(src, "a.txt").writeText("hello")
        val manifest = ArchiveManifest(listOf(entry("src/gone.txt", 3, 1000), entry("src/a.txt", 5, 1)))
        val plan = EncryptPreview.plan(
            listOf(src), mapOf(src.path to manifest), emptyList(), listOf("-v"), false, emptySet()
        )
        assertEquals(1, plan.deleted)
    }

    @Test
    fun plan_skips_excluded_and_keeps_missing_when_delete_plain() {
        val src = tmp.newFolder("src")
        File(src, "a.txt").writeText("hello")
        File(src, "skip.tmp").writeText("tmp")
        val manifest = ArchiveManifest(
            listOf(entry("src/skip.tmp", 3, 1000), entry("src/gone.txt", 3, 1000), entry("src/a.txt", 5, 1))
        )
        val excluded = EncryptPreview.plan(
            listOf(src), mapOf(src.path to manifest), listOf("*.tmp"), listOf("-v"), false, emptySet()
        )
        assertEquals(1, excluded.deleted)
        val kept = EncryptPreview.plan(
            listOf(src), mapOf(src.path to manifest), listOf("*.tmp"), listOf("-v"), true, emptySet()
        )
        assertEquals(0, kept.deleted)
        val goneUser = EncryptPreview.plan(
            listOf(src), mapOf(src.path to manifest), listOf("*.tmp"), listOf("-v"), true, setOf("gone.txt")
        )
        assertEquals(1, goneUser.deleted)
    }
}
