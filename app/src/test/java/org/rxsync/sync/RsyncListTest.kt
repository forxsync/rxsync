package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.rxsync.data.Profile

/** Обзор по rsync-демону: разбор вывода списка и пути. */
class RsyncListTest {

    @Test
    fun modules_from_daemon_listing() {
        val lines = listOf(
            "share          \t",
            "ro\tчтение и резервные копии",
            "rw-auth\t",
            ""
        )
        assertEquals(listOf("share", "ro", "rw-auth"), RsyncList.parseModules(lines))
    }

    @Test
    fun dir_skips_dot_entries_and_splits_dirs_files() {
        val lines = listOf(
            "drwx------ 3,440 2026/12/30 12:11:04 .",
            "-rw------- 3 2026/12/30 12:11:04 a.txt",
            "drwx------ 3,440 2026/12/30 12:11:04 sub",
            "-rw------- 1,234 2026/12/30 12:11:04 b.bin"
        )
        val (dirs, files) = RsyncList.parseDir(lines)
        assertEquals(listOf("sub"), dirs)
        assertEquals(listOf("a.txt" to 3L, "b.bin" to 1234L), files)
    }

    @Test
    fun dir_keeps_cyrillic_names_with_8_bit_output() {
        // С -8 rsync печатает имена как есть: кириллица приходит обычным UTF-8.
        val lines = listOf(
            "-rw------- 1,234 2026/12/30 12:11:04 Диктофон_запись.m4a",
            "drwx------ 3,440 2026/12/30 12:11:04 Резервные копии"
        )
        val (dirs, files) = RsyncList.parseDir(lines)
        assertEquals(listOf("Резервные копии"), dirs)
        assertEquals(listOf("Диктофон_запись.m4a" to 1234L), files)
    }

    @Test
    fun args_root_and_module_path() {
        val p = Profile(id = "p1", host = "192.0.2.10", port = 873, rsyncUser = "u")
        assertEquals(
            listOf("/bin/rsync", "--list-only", "-8", "--port=873", "--contimeout=10", "u@192.0.2.10::"),
            RsyncList.args("/bin/rsync", p, "/")
        )
        assertEquals(
            listOf("/bin/rsync", "--list-only", "-8", "--port=1873", "--contimeout=10", "u@192.0.2.10::mod/sub/"),
            RsyncList.args("/bin/rsync", p.copy(port = 1873), "/mod/sub")
        )
        // Модуль без вложенной папки — тоже со слешем: иначе демон отдаёт одну строку о папке.
        assertEquals(
            listOf("/bin/rsync", "--list-only", "-8", "--port=873", "--contimeout=10", "u@192.0.2.10::mod/"),
            RsyncList.args("/bin/rsync", p, "/mod")
        )
    }

    @Test
    fun args_ipv6_and_anonymous() {
        val p = Profile(id = "p1", host = "[::1]", port = 873, rsyncUser = "")
        val args = RsyncList.args("/bin/rsync", p, "/ro")
        assertEquals("[::1]::ro/", args.last())
        assertEquals("873", args[3].substringAfter("="))
    }

    @Test
    fun paths_parent_and_join() {
        assertEquals("/mod", RsyncList.parentOf("/mod/sub"))
        assertEquals("/", RsyncList.parentOf("/mod"))
        assertEquals("/", RsyncList.parentOf("/"))
        assertEquals("/mod", RsyncList.join("/", "mod"))
        assertEquals("/mod/sub", RsyncList.join("/mod", "sub"))
        assertEquals("/mod/sub", RsyncList.join("/mod/", "sub"))
    }

    @Test
    fun mkdir_args_and_readonly_refusal() {
        val p = Profile(id = "p1", host = "192.0.2.10", port = 873, rsyncUser = "u")
        assertEquals(
            listOf("/bin/rsync", "-r", "--contimeout=10", "--port=873", "/tmp/empty/", "u@192.0.2.10::mod/sub/new"),
            RsyncList.mkdirArgs("/bin/rsync", p, "/mod/sub/new", "/tmp/empty")
        )
        // Демон отвечает «ERROR: module is read only» (без @) — это отказ из-за режима только для чтения.
        val err = RsyncList.error(
            listOf("ERROR: module is read only", "rsync error: syntax or usage error (code 1)"),
            1
        )
        assertEquals("module is read only", err)
        assertTrue(RsyncList.readOnly(err))
        assertFalse(RsyncList.readOnly("Unknown module 'nope'"))
        assertFalse(RsyncList.readOnly(null))
    }

    @Test
    fun error_from_daemon_and_exit_code() {
        assertEquals(
            "Unknown module 'nope'",
            RsyncList.error(listOf("@ERROR: Unknown module 'nope'"), 5)
        )
        assertNull(RsyncList.error(listOf("-rw------- 3 2026/12/30 12:11:04 a.txt"), 0))
        assertEquals(
            "rsync: failed to connect to 10.0.0.1: Connection refused",
            RsyncList.error(listOf("rsync: failed to connect to 10.0.0.1: Connection refused"), 10)
        )
        assertEquals("exit 10", RsyncList.error(emptyList(), 10))
    }
}
