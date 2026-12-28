package org.rxsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Переключение экранов редактора профиля: вид слота, выбор настроек, список неактивных. */
class ProfileSlotsTest {

    private fun slot(host: String, dest: String = "/backup", sources: List<String> = listOf("/sdcard/Documents")) =
        ProfileSlot(host = host, rsyncUser = "user", access = Access.FTP, protocol = Protocol.DAEMON,
            sources = sources, destination = dest)

    @Test
    fun networkOfSlotKey() {
        assertEquals(Network.LAN, ProfileSlots.network("to_server/lan"))
        assertEquals(Network.INTERNET, ProfileSlots.network("from_server/internet"))
        assertEquals(Profile.SLOT_LOCAL, ProfileSlots.network(Profile.SLOT_LOCAL))
    }

    @Test
    fun savedSlotIsShownAsIs() {
        val saved = slot("nas")
        val old = slot("other")
        val target = ProfileSlots.targetFor("from_server/lan", "to_server/lan", old, saved)
        assertTrue("сохранённый слот должен вернуться как есть", target === saved)
    }

    @Test
    fun localWithoutSavedGivesDefaults() {
        val old = slot("nas")
        val target = ProfileSlots.targetFor(Profile.SLOT_LOCAL, "to_server/lan", old, null)
        assertEquals("", target.host)
        assertEquals(873, target.port)
        assertTrue(target.sources.isEmpty())
        assertEquals("", target.destination)
    }

    @Test
    fun sameNetworkKeepsConnectionButClearsPaths() {
        val old = slot("nas", dest = "/backup", sources = listOf("/sdcard/Documents"))
        val target = ProfileSlots.targetFor("from_server/lan", "to_server/lan", old, null)
        assertEquals("подключение при смене направления то же", "nas", target.host)
        assertEquals("user", target.rsyncUser)
        assertEquals(Access.FTP, target.access)
        assertTrue("пути у другого экрана свои", target.sources.isEmpty())
        assertEquals("", target.destination)
    }

    @Test
    fun otherNetworkGivesDefaults() {
        val old = slot("nas")
        val target = ProfileSlots.targetFor("to_server/internet", "to_server/lan", old, null)
        assertEquals("", target.host)
        assertEquals("для интернета — SFTP", Access.SFTP, target.access)
        assertEquals("для интернета — rsync через SSH", Protocol.SSH, target.protocol)
    }

    @Test
    fun fromServerInternetWithSameLanConnectionKeepsIt() {
        val old = slot("nas")
        val target = ProfileSlots.targetFor("from_server/internet", "to_server/internet", old, null)
        assertEquals("сеть та же — подключение остаётся", "nas", target.host)
        assertEquals("", target.destination)
    }

    @Test
    fun localOldSlotDoesNotCopyConnection() {
        val old = slot("nas").copy(ftpUser = "ftp")
        val target = ProfileSlots.targetFor("to_server/lan", Profile.SLOT_LOCAL, old, null)
        assertEquals("после «Только на устройстве» — умолчания", "", target.host)
        assertEquals(Access.FTPS, target.access)
    }

    @Test
    fun inactiveKeysAreMergedWithoutCurrentAndSorted() {
        val keys = ProfileSlots.inactiveKeys(
            currentKey = "to_server/lan",
            saved = setOf("to_server/lan", "from_server/lan"),
            session = setOf("to_server/internet", "from_server/lan"),
            touched = setOf("local")
        )
        assertEquals(listOf("from_server/lan", "local", "to_server/internet"), keys)
    }
}
