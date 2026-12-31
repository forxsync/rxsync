package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Дерево архива по индексу: папки из путей файлов, размеры папок, порядок и поиск по имени. */
class ArchiveTreeTest {

    private fun e(path: String, size: Long = 1L, mtime: Long = 10L) =
        ArchiveManifest.Entry(path, size, mtime, "h", "obj-$path")

    @Test
    fun build_makes_folders_sizes_and_order() {
        val root = ArchiveTree.build(
            listOf(
                e("Док/a.txt", 10), e("Док/вложенный/b.txt", 5), e("c.txt", 3),
                e("Док/a.txt") // повтор пути не должен давать двойной размер
            )
        )
        assertTrue(root.dir)
        assertEquals("", root.path)
        assertEquals(listOf("Док", "c.txt"), root.children.map { it.name })
        val dok = root.children[0]
        assertTrue(dok.dir)
        assertEquals("Док", dok.path)
        assertEquals(15L, dok.size)
        assertEquals(listOf("вложенный", "a.txt"), dok.children.map { it.name })
        assertEquals("Док/вложенный", dok.children[0].path)
        assertEquals(5L, dok.children[0].size)
        assertEquals(18L, root.size)
    }

    @Test
    fun build_skips_unsafe_paths() {
        val root = ArchiveTree.build(listOf(e("../зло.txt"), e("/абс.txt"), e("ок/файл.txt")))
        assertEquals(listOf("ок"), root.children.map { it.name })
    }

    @Test
    fun entries_under_folder() {
        val list = listOf(e("Док/a.txt"), e("Док/вложенный/b.txt"), e("Доки/c.txt"), e("c.txt"))
        assertEquals(listOf("Док/a.txt", "Док/вложенный/b.txt"), ArchiveTree.entriesUnder(list, "Док").map { it.path })
        assertEquals(4, ArchiveTree.entriesUnder(list, "").size)
        assertTrue(ArchiveTree.entriesUnder(list, "Нет").isEmpty())
    }

    @Test
    fun search_by_file_name() {
        val list = listOf(e("Док/Отчёт.txt"), e("Док/смета.txt"), e("отчёты/итог.txt"))
        assertEquals(listOf("Док/Отчёт.txt"), ArchiveTree.search(list, "отчёт").map { it.path })
        assertEquals(listOf("отчёты/итог.txt"), ArchiveTree.search(list, "ИТОГ").map { it.path })
        assertEquals(3, ArchiveTree.search(list, " ").size)
        assertTrue(ArchiveTree.search(list, "нет такого").isEmpty())
    }

    @Test
    fun parent_of_path() {
        assertEquals("Док", ArchiveTree.parent("Док/a.txt"))
        assertEquals("", ArchiveTree.parent("a.txt"))
        assertEquals("", ArchiveTree.parent("/a.txt"))
    }

    @Test
    fun find_folder_by_path() {
        val root = ArchiveTree.build(listOf(e("Док/вложенный/b.txt"), e("Док/a.txt")))
        assertEquals("", ArchiveTree.find(root, "")!!.path)
        assertEquals("Док/вложенный", ArchiveTree.find(root, "Док/вложенный")!!.path)
        assertEquals(2, ArchiveTree.find(root, "/Док")!!.children.size)
        assertEquals(null, ArchiveTree.find(root, "Док/нет"))
        assertEquals(null, ArchiveTree.find(root, "Док/a.txt"))
    }
}
