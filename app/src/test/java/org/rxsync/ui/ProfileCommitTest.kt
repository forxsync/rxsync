package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Direction
import org.rxsync.data.Network
import org.rxsync.data.Profile
import org.rxsync.data.ProfileSlot

/** Запись формы профиля: какие слоты сохраняются и что попадает в профиль. */
class ProfileCommitTest {

    private fun slot(host: String = "nas.local") = ProfileSlot(host = host)

    @Test
    fun savedSlots_keeps_existing_touched_and_current() {
        val old = slot("old")
        val touched = slot("touched")
        val viewed = slot("viewed")
        val cur = slot("cur")
        val session = linkedMapOf(
            "lan:daemon" to old,          // сохранённый ранее — остаётся
            "inet:ssh" to touched,        // изменён в сессии — остаётся
            "lan:ssh" to viewed,          // только просмотрен — не сохраняется
            "cur" to cur                  // текущий — сохраняется
        )
        val out = ProfileCommit.savedSlots(
            session, "cur", cur, setOf("lan:daemon"), setOf("inet:ssh")
        )
        assertEquals(listOf("lan:daemon", "inet:ssh", "cur"), out.keys.toList())
        // Текущий слот записан последним и именно переданный экземпляр.
        assertEquals(cur, out["cur"])
    }

    @Test
    fun savedSlots_current_new_slot_is_added() {
        val cur = slot("new")
        val out = ProfileCommit.savedSlots(emptyMap(), "lan:local", cur, emptySet(), emptySet())
        assertEquals(listOf("lan:local"), out.keys.toList())
        assertEquals(cur, out["lan:local"])
    }

    @Test
    fun savedSlots_current_replaces_session_value() {
        val before = slot("before")
        val cur = slot("after")
        val out = ProfileCommit.savedSlots(mapOf("cur" to before), "cur", cur, emptySet(), emptySet())
        assertEquals(cur, out["cur"])
        assertEquals(1, out.size)
    }

    private fun form(
        cur: ProfileSlot = slot(),
        follower: Boolean = false,
        encrypt: Boolean = true,
        options: List<String> = listOf("--delete"),
        filters: List<String> = listOf("cache/", "+ keep.tmp")
    ) = ProfileCommit.Form(
        slots = linkedMapOf("cur" to cur),
        cur = cur,
        name = "  NAS  ".trim(),
        direction = Direction.TO_SERVER,
        network = Network.INTERNET,
        follower = follower,
        options = options,
        filters = filters,
        encrypt = encrypt,
        deletePlain = encrypt,
        schedEnabled = true,
        runAfterLeader = false,
        schedOwn = true,
        schedRows = "[]"
    )

    @Test
    fun apply_copies_fields() {
        val cur = slot("nas.local").apply {
            port = 8730
            destination = "/backup"
            sources = listOf("/sdcard/A")
            sshRsyncPath = ""
        }
        val p = Profile(id = "p1", name = "old")
        ProfileCommit.apply(p, form(cur = cur))
        assertEquals("NAS", p.name)
        assertEquals(Direction.TO_SERVER, p.direction)
        assertEquals(Network.INTERNET, p.network)
        assertEquals("nas.local", p.host)
        assertEquals(8730, p.port)
        assertEquals("/backup", p.destination)
        assertEquals(listOf("/sdcard/A"), p.sources)
        // Пустой путь к rsync на сервере заменяется на «rsync».
        assertEquals("rsync", p.sshRsyncPath)
        assertEquals(listOf("--delete"), p.options)
        assertTrue(p.optionsSet)
        assertEquals(listOf("cache/", "+ keep.tmp"), p.filters)
        assertTrue(p.encrypt)
        assertTrue(p.deletePlain)
        assertTrue(p.schedEnabled)
        assertFalse(p.runAfterLeader)
        assertTrue(p.schedOwn)
        assertEquals("[]", p.schedRows)
        assertEquals(listOf("cur"), p.slots.keys.toList())
    }

    @Test
    fun apply_follower_has_no_sources() {
        val cur = slot().apply { sources = listOf("/sdcard/A") }
        val p = Profile(id = "f1", name = "f", linkLeaderId = "L")
        ProfileCommit.apply(p, form(cur = cur, follower = true))
        // Источник связанного профиля — назначение ведущего, свои источники не хранятся.
        assertEquals(emptyList<String>(), p.sources)
    }

    @Test
    fun apply_encrypt_off_clears_deletePlain() {
        val p = Profile(id = "p2")
        ProfileCommit.apply(p, form(encrypt = false).copy(deletePlain = false, options = emptyList()))
        assertFalse(p.encrypt)
        assertFalse(p.deletePlain)
        assertEquals(emptyList<String>(), p.options)
    }
}
