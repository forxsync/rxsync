package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Предохранитель массового удаления и отбор файлов по фильтрам. */
class DeleteGuardTest {

    @Test
    fun needed_only_for_plain_delete_enabled() {
        assertTrue(DeleteGuard.needed(encrypt = false, hasDelete = true, enabled = true))
        assertFalse(DeleteGuard.needed(encrypt = true, hasDelete = true, enabled = true))
        assertFalse(DeleteGuard.needed(encrypt = false, hasDelete = false, enabled = true))
        assertFalse(DeleteGuard.needed(encrypt = false, hasDelete = true, enabled = false))
    }

    @Test
    fun hasDelete_reads_profile_options() {
        assertFalse(DeleteGuard.hasDelete(emptyList(), optionsSet = false))
        assertTrue(DeleteGuard.hasDelete(listOf("-v", "--delete"), optionsSet = true))
        assertTrue(DeleteGuard.hasDelete(listOf("--delete-excluded"), optionsSet = true))
        assertTrue(DeleteGuard.hasDelete(listOf(" --delete-delay "), optionsSet = true))
        assertFalse(DeleteGuard.hasDelete(listOf("-v", "-r"), optionsSet = true))
    }

    @Test
    fun over_checks_threshold() {
        assertFalse(DeleteGuard.over(50, 50))
        assertTrue(DeleteGuard.over(51, 50))
        assertFalse(DeleteGuard.over(1000, 0))
        assertFalse(DeleteGuard.over(0, 50))
    }

    @Test
    fun filters_match_paths() {
        assertTrue(RsyncFilters.matches("cache/a.bin", "cache/"))
        assertTrue(RsyncFilters.matches("x/y/cache/a.bin", "cache/"))
        assertTrue(RsyncFilters.matches("a.tmp", "*.tmp"))
        assertTrue(RsyncFilters.matches("dir/a.tmp", "*.tmp"))
        assertFalse(RsyncFilters.matches("a.tmp2", "*.tmp"))
        assertTrue(RsyncFilters.matches("temp/a", "/temp/"))
        assertFalse(RsyncFilters.matches("sub/temp/a", "/temp/"))
        assertTrue(RsyncFilters.matches("sub/temp/a", "temp/"))
        assertFalse(RsyncFilters.matches("sub/temp/a", "sub/temp/") && !RsyncFilters.matches("x/sub/temp/a", "sub/temp/"))
        assertTrue(RsyncFilters.matches("x/sub/temp/a", "sub/temp/"))
        assertTrue(RsyncFilters.matches("a/y/z.log", "y/*.log"))
        assertFalse(RsyncFilters.matches("x/y.log", "y/*.log"))
        assertFalse(RsyncFilters.matches("a/y/z/q.log", "y/*.log"))
        assertTrue(RsyncFilters.matches("a/b/c.txt", "**/c.txt"))
    }

    @Test
    fun filters_service_names_always_excluded() {
        assertFalse(RsyncFilters.pick(".rxsync-trash/2026/a", 10, emptyList(), emptyList()))
        assertFalse(RsyncFilters.pick("dir/.f.txt.rxsync-part-0a1b2c", 10, emptyList(), emptyList()))
        assertFalse(RsyncFilters.pick("dir/.rxsync-old-0a1b2c", 10, emptyList(), emptyList()))
        assertTrue(RsyncFilters.pick("dir/.f.txt.rxsync-part", 10, emptyList(), emptyList()))
    }

    @Test
    fun filters_rules_order_and_include() {
        val rules = listOf("*.tmp", "+ keep.tmp", "cache/")
        // Первое совпавшее правило главное: *.tmp стоит раньше включения — keep.tmp исключён.
        assertFalse(RsyncFilters.pick("a.tmp", 10, rules, emptyList()))
        assertFalse(RsyncFilters.pick("keep.tmp", 10, rules, emptyList()))
        val rules2 = listOf("+ keep.tmp", "*.tmp")
        assertTrue(RsyncFilters.pick("keep.tmp", 10, rules2, emptyList()))
        assertFalse(RsyncFilters.pick("a.tmp", 10, rules2, emptyList()))
        assertFalse(RsyncFilters.pick("cache/a", 10, rules, emptyList()))
        assertTrue(RsyncFilters.pick("other/a", 10, rules, emptyList()))
    }

    @Test
    fun filters_size_limits() {
        val opts = listOf("--max-size=100K", "--min-size=1K")
        // 100K = 102400 байт, 1K = 1024 байта
        assertTrue(RsyncFilters.pick("a", 102400, emptyList(), opts))
        assertFalse(RsyncFilters.pick("a", 102401, emptyList(), opts))
        assertTrue(RsyncFilters.pick("a", 1024, emptyList(), opts))
        assertFalse(RsyncFilters.pick("a", 1023, emptyList(), opts))
        assertTrue(RsyncFilters.pick("a", 500, emptyList(), emptyList()))
        assertEquals(102400L, RsyncFilters.Limits.bytes("100K"))
        assertEquals(1024L * 1024 * 1024, RsyncFilters.Limits.bytes("1G"))
        assertEquals(-1L, RsyncFilters.Limits.bytes("мусор"))
    }
}
