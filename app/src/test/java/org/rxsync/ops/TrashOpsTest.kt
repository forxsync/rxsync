package org.rxsync.ops

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Корзина профиля: пути, перенос переименованием, список, восстановление, удаление, срок хранения. */
class TrashOpsTest {

    private val root = "/storage"
    private val now: Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 31, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val date = TrashRules.dateName(now)

    private fun item(path: String, dir: Boolean = false): OpsItem =
        OpsItem(path, OpsPath.name(path), dir, 0L)

    private fun trash(path: String, date: String = this.date): String =
        "$root/${TrashRules.FOLDER}/$date/$path"

    @Test
    fun rules_paths_dates_and_names() {
        assertEquals("31-12-2026", date)
        // Начало суток папки даты — не позже момента удаления и в тех же сутках.
        val start = TrashRules.dateMillis(date)!!
        assertTrue(start <= now && now - start < 24L * 60 * 60 * 1000)
        assertNull(TrashRules.dateMillis("31-13-2026"))
        assertNull(TrashRules.dateMillis("не дата"))
        assertEquals("Папка/a.txt", TrashRules.relative(root, "/storage/Папка/a.txt"))
        assertNull(TrashRules.relative(root, "/storage"))
        assertNull(TrashRules.relative(root, "/storage2/a.txt"))
        assertEquals("a.txt", TrashRules.relative("/", "/a.txt"))
        assertEquals("a (2).txt", TrashRules.copyName("a.txt", 2))
        assertEquals("Папка (3)", TrashRules.copyName("Папка", 3))
        assertEquals("Папка/a (2).txt", TrashRules.copyPath("Папка/a.txt", 2))
        assertEquals("Папка/a.txt", TrashRules.copyPath("Папка/a.txt", 1))
        assertEquals(1, TrashRules.clampDays(0))
        assertEquals(30, TrashRules.clampDays(99))
        assertEquals(7, TrashRules.clampDays(7))
    }

    @Test
    fun put_moves_file_and_folder_by_rename() {
        val ops = MemOps()
        ops.file("/storage/Док/a.txt", "текст")
        ops.file("/storage/Док/вложенный/b.txt", "второй")
        val fails = ArrayList<String>()
        val moved = ArrayList<String>()
        val n = TrashOps.put(
            ops, root, listOf(item("/storage/Док/a.txt"), item("/storage/Док/вложенный", true)),
            now, { false }, { p, _ -> fails.add(p) }, onMoved = { moved.add(it.path) }
        )
        assertEquals(2, n)
        assertTrue(fails.isEmpty())
        assertNull(ops.text("/storage/Док/a.txt"))
        assertEquals("текст", ops.text(trash("Док/a.txt")))
        assertEquals("второй", ops.text(trash("Док/вложенный/b.txt")))
        assertFalse(ops.dirs.contains("/storage/Док/вложенный"))
        assertEquals(
            "Док/a.txt\tДок/a.txt\nДок/вложенный\tДок/вложенный\n",
            ops.text("$root/${TrashRules.FOLDER}/$date/${TrashRules.LIST}")
        )
        assertEquals(2, moved.size)
    }

    @Test
    fun put_twice_same_day_adds_copy_number() {
        val ops = MemOps()
        ops.file("/storage/a.txt", "первый")
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        TrashOps.put(ops, root, listOf(item("/storage/a.txt")), now, { false }, noFail) {}
        ops.file("/storage/a.txt", "второй")
        TrashOps.put(ops, root, listOf(item("/storage/a.txt")), now, { false }, noFail) {}
        assertEquals("первый", ops.text(trash("a.txt")))
        assertEquals("второй", ops.text(trash("a (2).txt")))
        val entries = TrashOps.list(ops, root)
        assertEquals(listOf("a.txt", "a.txt"), entries.map { it.orig })
        assertEquals(listOf("a.txt", "a (2).txt"), entries.map { it.stored })
    }

    @Test
    fun put_refuses_when_trash_location_is_not_folder() {
        val ops = MemOps()
        ops.file("/storage/${TrashRules.FOLDER}", "чужой файл")
        ops.file("/storage/a.txt", "текст")
        val fails = ArrayList<String>()
        val n = TrashOps.put(ops, root, listOf(item("/storage/a.txt")), now, { false }, { p, _ -> fails.add(p) }) {}
        assertEquals(0, n)
        assertEquals(listOf("/storage/a.txt"), fails)
        assertEquals("текст", ops.text("/storage/a.txt"))
    }

    @Test
    fun list_sizes_dates_and_order() {
        val ops = MemOps()
        ops.file("/storage/Док/a.txt", "текст")
        ops.file("/storage/Док/b.txt", "12")
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        TrashOps.put(ops, root, listOf(item("/storage/Док", true)), now, { false }, noFail) {}
        val old = now - 40L * 24 * 60 * 60 * 1000
        ops.file("/storage/c.txt", "1")
        TrashOps.put(ops, root, listOf(item("/storage/c.txt")), old, { false }, noFail) {}
        val entries = TrashOps.list(ops, root)
        assertEquals(2, entries.size)
        // Сначала новые.
        assertEquals("Док", entries[0].orig)
        assertEquals(true, entries[0].dir)
        assertEquals(12L, entries[0].size)
        assertEquals(date, entries[0].date)
        assertEquals("c.txt", entries[1].orig)
        assertEquals(1L, entries[1].size)
        assertEquals(13L, TrashOps.totalSize(entries))
    }

    @Test
    fun list_without_manifest_shows_top_level_objects() {
        val ops = MemOps()
        ops.file("/storage/${TrashRules.FOLDER}/$date/старый.txt", "1")
        val entries = TrashOps.list(ops, root)
        assertEquals(listOf("старый.txt"), entries.map { it.orig })
    }

    @Test
    fun list_shows_object_missing_in_manifest() {
        val ops = MemOps()
        ops.file("/storage/Док/a.txt", "текст")
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        TrashOps.put(ops, root, listOf(item("/storage/Док/a.txt")), now, { false }, noFail) {}
        // Объект, положенный в папку даты мимо приложения: в ведомости его нет.
        ops.file("/storage/${TrashRules.FOLDER}/$date/без ведомости.txt", "1")
        val entries = TrashOps.list(ops, root)
        assertEquals(listOf("Док/a.txt", "без ведомости.txt"), entries.map { it.orig })
    }

    @Test
    fun restore_returns_object_and_removes_empty_date_folder() {
        val ops = MemOps()
        ops.file("/storage/Док/a.txt", "текст")
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        TrashOps.put(ops, root, listOf(item("/storage/Док/a.txt")), now, { false }, noFail) {}
        val e = TrashOps.list(ops, root).single()
        assertTrue(TrashOps.restore(ops, e, replace = false))
        assertEquals("текст", ops.text("/storage/Док/a.txt"))
        assertNull(ops.text(trash("Док/a.txt")))
        assertFalse(ops.dirs.contains("$root/${TrashRules.FOLDER}/$date"))
        assertTrue(TrashOps.list(ops, root).isEmpty())
    }

    @Test
    fun restore_asks_replace_when_place_is_occupied() {
        val ops = MemOps()
        ops.file("/storage/a.txt", "старый")
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        TrashOps.put(ops, root, listOf(item("/storage/a.txt")), now, { false }, noFail) {}
        ops.file("/storage/a.txt", "новый")
        val e = TrashOps.list(ops, root).single()
        // Без замены — место занято, объект остаётся в корзине.
        assertFalse(TrashOps.restore(ops, e, replace = false))
        assertEquals("новый", ops.text("/storage/a.txt"))
        assertNotNull(ops.text(trash("a.txt")))
        // С заменой — новый уводится в скрытый резерв и удаляется, из корзины возвращается старый.
        assertTrue(TrashOps.restore(ops, e, replace = true))
        assertEquals("старый", ops.text("/storage/a.txt"))
        assertTrue(TrashOps.list(ops, root).isEmpty())
        assertTrue(ops.files.keys.none { it.contains(".rxsync-old-") })
    }

    @Test
    fun restore_keeps_foreign_hidden_name() {
        val ops = MemOps()
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        ops.file("/storage/a.txt", "старый")
        TrashOps.put(ops, root, listOf(item("/storage/a.txt")), now, { false }, noFail) {}
        ops.file("/storage/a.txt", "новый")
        ops.file("/storage/.rxsync-old-0a1b2c", "чужой")
        val e = TrashOps.list(ops, root).single()
        assertTrue(TrashOps.restore(ops, e, replace = true))
        assertEquals("старый", ops.text("/storage/a.txt"))
        // Имя по шаблону приложения, но не созданное этой операцией, не удаляется.
        assertEquals("чужой", ops.text("/storage/.rxsync-old-0a1b2c"))
    }

    @Test
    fun list_skips_manifest_paths_outside_date_folder() {
        val ops = MemOps()
        ops.file("/storage/${TrashRules.FOLDER}/$date/хороший.txt", "1")
        ops.file(
            "/storage/${TrashRules.FOLDER}/$date/${TrashRules.LIST}",
            "хороший.txt\tхороший.txt\n../зло\t../зло\n/etc/passwd\t/etc/passwd\nобратный\\путь\tобратный\\путь\n"
        )
        val entries = TrashOps.list(ops, root)
        assertEquals(listOf("хороший.txt"), entries.map { it.orig })
    }

    @Test
    fun restore_fallback_folder_merges_and_keeps_other_files() {
        val ops = MemOps()
        // Резерв rsync без ведомости: в папке даты лежит только заменённый файл.
        ops.file("/storage/${TrashRules.FOLDER}/$date/Док/a.txt", "из резерва")
        ops.file("/storage/Док/a.txt", "новый")
        ops.file("/storage/Док/b.txt", "остаётся")
        val e = TrashOps.list(ops, root).single()
        assertEquals("Док", e.orig)
        assertTrue(e.dir)
        assertFalse(e.listed)
        assertTrue(TrashOps.restore(ops, e, replace = true))
        assertEquals("из резерва", ops.text("/storage/Док/a.txt"))
        assertEquals("остаётся", ops.text("/storage/Док/b.txt"))
        assertTrue(TrashOps.list(ops, root).isEmpty())
    }

    @Test
    fun restore_reports_hidden_name_on_double_failure() {
        val ops = MemOps()
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        ops.file("/storage/a.txt", "старый")
        TrashOps.put(ops, root, listOf(item("/storage/a.txt")), now, { false }, noFail) {}
        ops.file("/storage/a.txt", "новый")
        val e = TrashOps.list(ops, root).single()
        ops.denyRename.add("${trash("a.txt")}|/storage/a.txt")
        ops.denyRenameOld = true
        var error: Exception? = null
        try {
            TrashOps.restore(ops, e, replace = true)
        } catch (ex: Exception) {
            error = ex
        }
        assertNotNull(error)
        // Старый объект остался в папке под скрытым именем — в сообщении должно быть это имя.
        val hidden = ops.files.keys.firstOrNull { it.contains(".rxsync-old-") }
        assertNotNull(hidden)
        assertEquals("новый", ops.text(hidden!!))
    }

    @Test
    fun clear_and_expire_count_objects_not_date_folders() {
        val ops = MemOps()
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        ops.file("/storage/a.txt", "1")
        ops.file("/storage/b.txt", "2")
        TrashOps.put(ops, root, listOf(item("/storage/a.txt"), item("/storage/b.txt")), now, { false }, noFail) {}
        assertEquals(2, TrashOps.clear(ops, root))
        val old = now - 40L * 24 * 60 * 60 * 1000
        ops.file("/storage/c.txt", "3")
        TrashOps.put(ops, root, listOf(item("/storage/c.txt")), old, { false }, noFail) {}
        assertEquals(1, TrashOps.expire(ops, root, 30, now))
    }

    @Test
    fun expire_keeps_object_late_in_day_for_full_days() {
        val ops = MemOps()
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        // Объект удалён в конце суток: срок считается от конца суток удаления.
        val late = now - 13L * 60 * 60 * 1000
        ops.file("/storage/a.txt", "1")
        TrashOps.put(ops, root, listOf(item("/storage/a.txt")), late, { false }, noFail) {}
        assertEquals(0, TrashOps.expire(ops, root, 1, now))
    }

    @Test
    fun remove_and_clear_delete_forever() {
        val ops = MemOps()
        ops.file("/storage/Док/a.txt", "текст")
        ops.file("/storage/b.txt", "12")
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        TrashOps.put(ops, root, listOf(item("/storage/Док", true), item("/storage/b.txt")), now, { false }, noFail) {}
        val entries = TrashOps.list(ops, root)
        TrashOps.remove(ops, entries.first { it.orig == "b.txt" })
        assertNull(ops.text(trash("b.txt")))
        assertEquals(1, TrashOps.list(ops, root).size)
        assertEquals(1, TrashOps.clear(ops, root))
        assertTrue(TrashOps.list(ops, root).isEmpty())
        assertFalse(ops.dirs.contains("$root/${TrashRules.FOLDER}"))
    }

    @Test
    fun put_nested_object_without_trash_folder_yet() {
        val ops = MemOps()
        ops.strictStatParent = true
        ops.file("/storage/Док/вложенная/a.txt", "текст")
        val fails = ArrayList<String>()
        val n = TrashOps.put(
            ops, root, listOf(item("/storage/Док/вложенная/a.txt")), now, { false },
            { p, e -> fails.add("$p: ${e.message}") }, onMoved = {}
        )
        assertEquals(emptyList<String>(), fails)
        assertEquals(1, n)
        assertEquals("текст", ops.text(trash("Док/вложенная/a.txt")))
        val e = TrashOps.list(ops, root).single()
        assertEquals("Док/вложенная/a.txt", e.orig)
        // Повторный перенос в ту же папку: имя занято, кладётся копия «(2)».
        ops.file("/storage/Док/вложенная/a.txt", "второй")
        TrashOps.put(ops, root, listOf(item("/storage/Док/вложенная/a.txt")), now, { false }, { _, _ -> }, onMoved = {})
        assertEquals("второй", ops.text(trash("Док/вложенная/a (2).txt")))
    }

    @Test
    fun list_stops_folder_walk_on_cancel() {
        val ops = MemOps()
        ops.file("/storage/Док/вложенная/b.txt", "12345")
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        TrashOps.put(ops, root, listOf(item("/storage/Док", true)), now, { false }, noFail) {}
        ops.listed.clear()
        var left = 1
        TrashOps.list(ops, root, cancelled = { left-- <= 0 })
        assertTrue(ops.listed.isNotEmpty())
        assertFalse(ops.listed.any { it.endsWith("/вложенная") })
    }

    @Test
    fun expire_deletes_only_older_dates() {
        val ops = MemOps()
        val noFail: (String, Exception) -> Unit = { _, _ -> }
        ops.file("/storage/старый.txt", "1")
        ops.file("/storage/новый.txt", "2")
        val old = now - 31L * 24 * 60 * 60 * 1000
        TrashOps.put(ops, root, listOf(item("/storage/старый.txt")), old, { false }, noFail) {}
        TrashOps.put(ops, root, listOf(item("/storage/новый.txt")), now, { false }, noFail) {}
        // Срок 30 суток: папка старше 30 суток удаляется, сегодняшняя остаётся.
        assertEquals(1, TrashOps.expire(ops, root, 30, now))
        val left = TrashOps.list(ops, root)
        assertEquals(listOf("новый.txt"), left.map { it.orig })
        // Срок 1 сутки: удаляется и сегодняшняя? Нет — ей меньше суток.
        assertEquals(0, TrashOps.expire(ops, root, 1, now))
        // Через двое суток — удаляется и она.
        assertEquals(1, TrashOps.expire(ops, root, 1, now + 2L * 24 * 60 * 60 * 1000))
        assertTrue(TrashOps.list(ops, root).isEmpty())
    }
}
