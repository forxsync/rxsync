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
    fun want_batch_reads_text_values() {
        assertTrue(ExternalRun.wantBatch("true"))
        assertTrue(ExternalRun.wantBatch("1"))
        assertTrue(ExternalRun.wantBatch(" YES "))
        assertFalse(ExternalRun.wantBatch("false"))
        assertFalse(ExternalRun.wantBatch("0"))
        assertFalse(ExternalRun.wantBatch(null))
    }
}
