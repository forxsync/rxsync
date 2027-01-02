package org.rxsync.ui

import org.rxsync.ops.TrashEntry

/** Отметки объектов в окне «Корзина»: долгое нажатие включает выбор и отмечает строку, короткое
 * отмечает или снимает её; без отметок режим выбора выключается. */
internal class TrashSelection {

    var picking: Boolean = false
        private set

    private val picked = HashSet<TrashEntry>()

    val count: Int get() = picked.size

    fun isPicked(e: TrashEntry): Boolean = picked.contains(e)

    fun longPress(e: TrashEntry) {
        picking = true
        picked.add(e)
    }

    fun toggle(e: TrashEntry) {
        if (!picked.remove(e)) picked.add(e)
        if (picked.isEmpty()) picking = false
    }

    fun pickAll(items: List<TrashEntry>) {
        picked.clear()
        picked.addAll(items)
    }

    fun reset() {
        picked.clear()
        picking = false
    }

    fun list(): List<TrashEntry> = picked.toList()
}
