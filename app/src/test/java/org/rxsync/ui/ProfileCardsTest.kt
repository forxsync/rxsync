package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Direction
import org.rxsync.data.Profile

/** Правила карточек: стороны папок, батч, номер профиля, вид плашки итога. */
class ProfileCardsTest {

    private fun p(
        id: String,
        active: Boolean = true,
        leader: String = "",
        lastRun: Long = 0,
        lastStatus: String = "",
        lastOk: Boolean = false,
        lastStopped: Boolean = false,
        lastOkRun: Long = 0
    ) = Profile(
        id = id, name = id, active = active, linkLeaderId = leader,
        lastRun = lastRun, lastStatus = lastStatus, lastOk = lastOk,
        lastStopped = lastStopped, lastOkRun = lastOkRun
    )

    @Test
    fun sideLocal_directions() {
        // «Только на устройстве» — обе стороны локальные.
        assertTrue(ProfileCards.sideLocal(Direction.LOCAL, true))
        assertTrue(ProfileCards.sideLocal(Direction.LOCAL, false))
        // «С устройства на сервер»: источник на устройстве, назначение на сервере.
        assertTrue(ProfileCards.sideLocal(Direction.TO_SERVER, true))
        assertFalse(ProfileCards.sideLocal(Direction.TO_SERVER, false))
        // «С сервера на устройство»: источник на сервере, назначение на устройстве.
        assertFalse(ProfileCards.sideLocal(Direction.FROM_SERVER, true))
        assertTrue(ProfileCards.sideLocal(Direction.FROM_SERVER, false))
    }

    @Test
    fun batchItems_only_active_valid_standalone() {
        val list = listOf(
            p("A"),
            p("B", active = false),
            p("C", leader = "A"),
            p("D"),
            p("E")
        )
        val items = ProfileCards.batchItems(list) { it.id != "E" }
        assertEquals(listOf("A", "D"), items.map { it.id })
    }

    @Test
    fun batchItems_empty_when_nothing_fits() {
        val list = listOf(p("A", active = false), p("B", leader = "A"))
        assertEquals(emptyList<Profile>(), ProfileCards.batchItems(list) { true })
        assertEquals(emptyList<Profile>(), ProfileCards.batchItems(emptyList()) { true })
    }

    @Test
    fun nextFreeNumber_first_free() {
        assertEquals(1, ProfileCards.nextFreeNumber(emptySet()) { "Профиль $it" })
        assertEquals(1, ProfileCards.nextFreeNumber(setOf("Другой")) { "Профиль $it" })
        assertEquals(2, ProfileCards.nextFreeNumber(setOf("Профиль 1")) { "Профиль $it" })
        assertEquals(4, ProfileCards.nextFreeNumber(setOf("Профиль 1", "Профиль 2", "Профиль 3")) { "Профиль $it" })
        // Пропуск в нумерации заполняется: «Профиль 2» свободен.
        assertEquals(2, ProfileCards.nextFreeNumber(setOf("Профиль 1", "Профиль 3")) { "Профиль $it" })
    }

    @Test
    fun plateKind_never() {
        assertEquals(ProfileCards.Plate.NEVER, ProfileCards.plateKind(p("A"), 1000L))
        // Есть строка статуса, но запуска не было — это не «никогда».
        assertEquals(ProfileCards.Plate.ERROR, ProfileCards.plateKind(p("A", lastStatus = "Ошибка"), 1000L))
    }

    @Test
    fun plateKind_stopped_and_error() {
        val now = 10_000_000L
        assertEquals(ProfileCards.Plate.STOPPED, ProfileCards.plateKind(p("A", lastRun = 5, lastStopped = true), now))
        assertEquals(ProfileCards.Plate.ERROR, ProfileCards.plateKind(p("A", lastRun = 5), now))
        // Успешный запуск, затем остановленный — показываем остановку.
        assertEquals(
            ProfileCards.Plate.STOPPED,
            ProfileCards.plateKind(p("A", lastRun = 5, lastOk = true, lastStopped = true), now)
        )
    }

    @Test
    fun plateKind_ok_and_outdated() {
        val now = 30L * ProfileCards.DAY_MS
        // Успешно и свежо.
        assertEquals(
            ProfileCards.Plate.OK,
            ProfileCards.plateKind(p("A", lastRun = 5, lastOk = true, lastOkRun = now - ProfileCards.DAY_MS), now)
        )
        // Ровно неделя — ещё не «давно».
        assertEquals(
            ProfileCards.Plate.OK,
            ProfileCards.plateKind(p("A", lastRun = 5, lastOk = true, lastOkRun = now - ProfileCards.OUTDATED_MS), now)
        )
        // Больше недели — «давно».
        assertEquals(
            ProfileCards.Plate.OUTDATED,
            ProfileCards.plateKind(p("A", lastRun = 5, lastOk = true, lastOkRun = now - ProfileCards.OUTDATED_MS - 1), now)
        )
        // Успешно, но время последнего успеха не записано — просто успешно.
        assertEquals(
            ProfileCards.Plate.OK,
            ProfileCards.plateKind(p("A", lastRun = 5, lastOk = true, lastOkRun = 0), now)
        )
    }

    @Test
    fun outdatedDays_counts_full_days() {
        val now = 10L * ProfileCards.DAY_MS + 123
        val prof = p("A", lastRun = 5, lastOk = true, lastOkRun = now - 3 * ProfileCards.DAY_MS - 500)
        assertEquals(3, ProfileCards.outdatedDays(prof, now))
        assertEquals(0, ProfileCards.outdatedDays(p("A", lastOkRun = now), now))
    }
}
