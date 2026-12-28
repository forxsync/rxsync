package org.rxsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Порядок карточек: перетаскивание с учётом связки и последовательность сдвигов для списка. */
class ProfileOrderTest {

    private fun p(id: String, leader: String = "") = Profile(id = id, name = id, linkLeaderId = leader)

    private fun ids(list: List<Profile>?) = list?.map { it.id }

    @Test
    fun move_single_profile_down() {
        val items = listOf(p("a"), p("b"), p("c"))
        assertEquals(listOf("b", "c", "a"), ids(ProfileOrder.move(items, 0, 2)))
        assertEquals(listOf("b", "a", "c"), ids(ProfileOrder.move(items, 0, 1)))
        assertEquals(listOf("a", "c", "b"), ids(ProfileOrder.move(items, 2, 1)))
    }

    @Test
    fun move_same_position_or_out_of_range_is_null() {
        val items = listOf(p("a"), p("b"), p("c"))
        assertNull(ProfileOrder.move(items, 1, 1))
        assertNull(ProfileOrder.move(items, -1, 0))
        assertNull(ProfileOrder.move(items, 0, 3))
        assertNull(ProfileOrder.move(emptyList(), 0, 0))
    }

    @Test
    fun move_leader_moves_follower_with_it() {
        // Пара «ведущий → связанный» перетаскивается целиком: [L, F, X] → [X, L, F] → [L, F, X].
        val items = listOf(p("L"), p("F", "L"), p("X"))
        assertEquals(listOf("X", "L", "F"), ids(ProfileOrder.move(items, 0, 2)))
        // Одиночная карточка X перед пары.
        assertEquals(listOf("X", "L", "F"), ids(ProfileOrder.move(items, 2, 0)))
    }

    @Test
    fun move_into_own_block_changes_nothing() {
        val items = listOf(p("L"), p("F", "L"), p("X"))
        // Позиции внутри блока (ведущий и его связанный) перестановок не дают.
        assertNull(ProfileOrder.move(items, 0, 1))
        assertNull(ProfileOrder.move(items, 1, 0))
    }

    @Test
    fun move_follower_alone_moves_pair() {
        // Тянуть за связанного — то же, что тянуть за ведущего: блок [L, F] переносится вместе.
        val items = listOf(p("L"), p("F", "L"), p("X"))
        assertEquals(listOf("X", "L", "F"), ids(ProfileOrder.move(items, 1, 2)))
    }

    @Test
    fun move_single_between_leader_and_follower_keeps_pair_together() {
        // X встал между L и F — normalizeOrder выносит X за пару; порядок совпал с исходным.
        val withX = listOf(p("L"), p("F", "L"), p("X"))
        assertNull(ProfileOrder.move(withX, 2, 1))
        // X перед парой: перетаскивание X на место связанного ставит X за пару, пара вместе.
        val before = listOf(p("X"), p("L"), p("F", "L"))
        assertEquals(listOf("L", "F", "X"), ids(ProfileOrder.move(before, 0, 1)))
    }

    @Test
    fun shifts_single_movel() {
        val before = listOf(p("a"), p("b"), p("c"))
        val after = listOf(p("c"), p("a"), p("b"))
        assertEquals(listOf(ProfileOrder.Shift(2, 0)), ProfileOrder.shifts(before, after))
    }

    @Test
    fun shifts_same_order_or_other_sets() {
        val items = listOf(p("a"), p("b"))
        assertEquals(emptyList<ProfileOrder.Shift>(), ProfileOrder.shifts(items, items))
        assertEquals(
            emptyList<ProfileOrder.Shift>(),
            ProfileOrder.shifts(items, listOf(p("a"), p("c")))
        )
        assertEquals(
            emptyList<ProfileOrder.Shift>(),
            ProfileOrder.shifts(items, listOf(p("a"), p("b"), p("c")))
        )
    }

    @Test
    fun shifts_sequence_reaches_target_order() {
        val before = listOf(p("a"), p("b"), p("c"), p("d"))
        val after = listOf(p("d"), p("b"), p("a"), p("c"))
        val cur = before.map { it.id }.toMutableList()
        for (s in ProfileOrder.shifts(before, after)) {
            val moved = cur.removeAt(s.from)
            cur.add(s.to, moved)
        }
        assertEquals(after.map { it.id }, cur)
    }

    @Test
    fun normalizeOrder_puts_follower_right_under_leader() {
        val list = listOf(p("X"), p("F", "L"), p("L"))
        assertEquals(listOf("X", "L", "F"), ids(Links.normalizeOrder(list)))
        // Порядок уже верный — тот же список.
        val good = listOf(p("L"), p("F", "L"), p("X"))
        assertEquals(good, Links.normalizeOrder(good))
        // Связанный без ведущего в списке остаётся на месте.
        val orphan = listOf(p("F", "L"), p("X"))
        assertEquals(listOf("F", "X"), ids(Links.normalizeOrder(orphan)))
    }
}
