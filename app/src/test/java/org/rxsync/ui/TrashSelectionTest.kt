package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.ops.TrashEntry

/** Отметки объектов в окне «Корзина»: долгое нажатие, снятие, «Выбрать все» и сброс. */
class TrashSelectionTest {

    private fun entry(name: String) = TrashEntry("/root", "01-01-2027", name, name, false, 10)

    @Test
    fun longPressStartsPickingAndMarksRow() {
        val s = TrashSelection()
        val a = entry("a")
        assertFalse(s.picking)
        s.longPress(a)
        assertTrue(s.picking)
        assertEquals(1, s.count)
        assertTrue(s.isPicked(a))
    }

    @Test
    fun toggleRemovesLastMarkAndLeavesPicking() {
        val s = TrashSelection()
        val a = entry("a")
        val b = entry("b")
        s.longPress(a)
        s.toggle(b)
        assertEquals(2, s.count)
        s.toggle(a)
        assertTrue(s.picking)
        s.toggle(b)
        assertFalse(s.picking)
        assertEquals(0, s.count)
    }

    @Test
    fun pickAllAndReset() {
        val s = TrashSelection()
        val items = listOf(entry("a"), entry("b"))
        s.pickAll(items)
        assertEquals(2, s.count)
        assertEquals(items.toSet(), s.list().toSet())
        s.reset()
        assertFalse(s.picking)
        assertEquals(0, s.count)
    }
}
