package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Profile

/** Отбор профилей для внешнего запуска: по коду, по имени и все активные. */
class ExternalRunTest {

    private val a = Profile(id = "id-1", name = "Docs")
    private val b = Profile(id = "id-2", name = "Photos")
    private val off = Profile(id = "id-3", name = "Off", active = false)
    private val follower = Profile(id = "id-4", name = "Follower", linkLeaderId = "id-1")
    private val all = listOf(a, b, off, follower)

    @Test
    fun batch_takes_active_without_followers() {
        assertEquals(listOf(a, b), ExternalRun.pick(all, null, batch = true))
        assertEquals(listOf(a, b), ExternalRun.pick(all, "ignored", batch = true))
    }

    @Test
    fun single_profile_by_id_and_name() {
        assertEquals(listOf(a), ExternalRun.pick(all, "id-1", batch = false))
        assertEquals(listOf(b), ExternalRun.pick(all, "Photos", batch = false))
        assertEquals(listOf(a), ExternalRun.pick(all, "  id-1  ", batch = false))
        assertEquals(emptyList<Profile>(), ExternalRun.pick(all, "Missing", batch = false))
        assertEquals(emptyList<Profile>(), ExternalRun.pick(all, null, batch = false))
        assertEquals(emptyList<Profile>(), ExternalRun.pick(all, "Off", batch = false))
    }

    @Test
    fun accept_checks_action_and_gate() {
        // Внешний запуск — только по галке; ярлык — только по признаку, галка не нужна.
        assertTrue(ExternalRun.accept(ExternalRun.ACTION, enabled = true, tokenOk = false))
        assertFalse(ExternalRun.accept(ExternalRun.ACTION, enabled = false, tokenOk = true))
        assertTrue(ExternalRun.accept(ExternalRun.SHORTCUT_ACTION, enabled = false, tokenOk = true))
        assertFalse(ExternalRun.accept(ExternalRun.SHORTCUT_ACTION, enabled = true, tokenOk = false))
        assertFalse(ExternalRun.accept(null, enabled = true, tokenOk = true))
        assertFalse(ExternalRun.accept("org.rxsync.app.action.OTHER", enabled = true, tokenOk = true))
    }

    @Test
    fun guard_cancels_on_failed_check_and_over_threshold() {
        assertEquals(ExternalRun.Guard.FAILED, ExternalRun.guard(ok = false, deleted = 0, limit = 50))
        assertEquals(ExternalRun.Guard.FAILED, ExternalRun.guard(ok = false, deleted = 999, limit = 50))
        assertEquals(ExternalRun.Guard.OVER, ExternalRun.guard(ok = true, deleted = 51, limit = 50))
        assertEquals(ExternalRun.Guard.RUN, ExternalRun.guard(ok = true, deleted = 50, limit = 50))
        assertEquals(ExternalRun.Guard.RUN, ExternalRun.guard(ok = true, deleted = 0, limit = 50))
        // Порог 0 — не проверяется.
        assertEquals(ExternalRun.Guard.RUN, ExternalRun.guard(ok = true, deleted = 1000, limit = 0))
    }

    @Test
    fun want_batch_reads_text_values() {
        assertTrue(ExternalRun.wantBatch("true"))
        assertTrue(ExternalRun.wantBatch("1"))
        assertTrue(ExternalRun.wantBatch(" YES "))
        assertFalse(ExternalRun.wantBatch("false"))
        assertFalse(ExternalRun.wantBatch("0"))
        assertFalse(ExternalRun.wantBatch(null))
    }
}
