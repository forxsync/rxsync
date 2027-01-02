package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Direction
import org.rxsync.data.Profile

/** Правила отбора файлов: разбор строк, проверка, аргументы rsync и автоматические исключения. */
class RsyncFiltersTest {

    @Test
    fun lines_trims_and_skips_empty() {
        assertEquals(listOf("cache/", "*.tmp", "+ keep.tmp"), RsyncFilters.lines("  cache/ \n\n*.tmp\r\n + keep.tmp "))
        assertEquals(emptyList<String>(), RsyncFilters.lines("\n  \n"))
    }

    @Test
    fun args_map_include_and_exclude() {
        val list = listOf("cache/", "+ keep.tmp", "*.tmp")
        assertEquals(
            listOf("--exclude=cache/", "--include=keep.tmp", "--exclude=*.tmp"),
            RsyncFilters.args(list)
        )
        assertTrue(RsyncFilters.include("+ keep.tmp"))
        assertFalse(RsyncFilters.include("cache/"))
        assertEquals("keep.tmp", RsyncFilters.mask("+ keep.tmp"))
        assertEquals("*.tmp", RsyncFilters.mask(" *.tmp "))
    }

    @Test
    fun error_reports_bad_rules() {
        assertEquals(RsyncFilters.Error.DASH, RsyncFilters.error("--delete"))
        assertEquals(RsyncFilters.Error.EMPTY, RsyncFilters.error("+"))
        assertEquals(RsyncFilters.Error.EMPTY, RsyncFilters.error("+   "))
        assertEquals(RsyncFilters.Error.CONTROL, RsyncFilters.error("a\tb"))
        assertEquals(RsyncFilters.Error.LONG, RsyncFilters.error("x".repeat(RsyncFilters.MAX_LEN + 1)))
        assertNull(RsyncFilters.error("cache/"))
        assertNull(RsyncFilters.error("/temp/"))
        assertNull(RsyncFilters.error("+ *.keep"))
        assertNull(RsyncFilters.error("x".repeat(RsyncFilters.MAX_LEN)))
    }

    @Test
    fun args_skips_bad_rules() {
        assertEquals(
            listOf("--exclude=cache/"),
            RsyncFilters.args(listOf("cache/", "-v", "  ", "+"))
        )
    }

    @Test
    fun buildArgs_adds_auto_exclusions_and_profile_rules() {
        val p = Profile("p1")
        p.direction = Direction.LOCAL
        p.filters = listOf("cache/", "+ keep.tmp", "*.tmp")
        val args = RsyncArgs.buildArgs("rsync", p, "/a", "/b")
        for (mask in RsyncFilters.AUTO) assertTrue(args.contains("--exclude=$mask"))
        assertTrue(args.contains("--exclude=.rxsync-trash"))
        assertTrue(args.contains("--exclude=*.rxsync-part-*"))
        assertTrue(args.contains("--exclude=*.rxsync-old-*"))
        val iCache = args.indexOf("--exclude=cache/")
        val iKeep = args.indexOf("--include=keep.tmp")
        val iTmp = args.indexOf("--exclude=*.tmp")
        // Правила идут подряд, в порядке списка, после опций профиля.
        assertEquals(iKeep, iCache + 1)
        assertEquals(iTmp, iKeep + 1)
        // Автоматические исключения стоят до правил пользователя.
        assertTrue(args.indexOf("--exclude=*.rxsync-part-*") < iCache)
        // Источник и назначение — в конце.
        assertEquals("/a", args[args.size - 2])
        assertEquals("/b", args.last())
    }

    @Test
    fun option_values_validate_size_and_age() {
        assertTrue(RsyncOptionValues.valid("--max-size", "100M"))
        assertTrue(RsyncOptionValues.valid("--max-size", "1.5g"))
        assertTrue(RsyncOptionValues.valid("--max-size", "500K"))
        assertTrue(RsyncOptionValues.valid("--max-size", "2GiB"))
        assertTrue(RsyncOptionValues.valid("--max-size", "100"))
        assertFalse(RsyncOptionValues.valid("--max-size", ""))
        assertFalse(RsyncOptionValues.valid("--max-size", "abc"))
        assertTrue(RsyncOptionValues.valid("--max-size", "100MB"))
        assertFalse(RsyncOptionValues.valid("--max-size", "100 M"))
        assertTrue(RsyncOptionValues.valid("--min-size", "1K"))
        assertTrue(RsyncOptionValues.valid("--min-size", "10M"))
        assertFalse(RsyncOptionValues.valid("--min-size", "M"))
        assertFalse(RsyncOptionValues.valid("--min-size", ""))
        assertTrue(RsyncOptionValues.valid("--delete", "любое"))
        assertEquals("--max-size=100M", RsyncOptionValues.arg("--max-size", " 100M "))
    }

    @Test
    fun buildArgs_passes_filters_to_remote_and_ssh() {
        val p = Profile("p2")
        p.direction = Direction.TO_SERVER
        p.protocol = org.rxsync.data.Protocol.SSH
        p.filters = listOf("cache/")
        val args = RsyncArgs.buildArgs("rsync", p, "host:/src/", "host:/dst/")
        assertTrue(args.contains("--exclude=cache/"))
        assertFalse(args.contains("--port=873"))
    }
}
