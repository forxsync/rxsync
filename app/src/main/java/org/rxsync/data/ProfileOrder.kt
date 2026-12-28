package org.rxsync.data

/**
 * Порядок карточек профилей на главном экране — без Android, чтобы перестановку
 * можно было проверить юнит-тестом на JVM.
 */
object ProfileOrder {

    /** Одиночный сдвиг: карточка с позиции [from] встаёт на позицию [to]. */
    data class Shift(val from: Int, val to: Int)

    /**
     * Перестановка карточки с позиции [from] на позицию [to] с учётом связи:
     * связанный профиль всегда идёт сразу под ведущим и перетаскивается вместе с ним.
     * Возвращает новый порядок или null, если ничего не сдвинулось.
     */
    fun move(items: List<Profile>, from: Int, to: Int): List<Profile>? {
        if (from !in items.indices || to !in items.indices) return null
        // Блок: ведущий + его связанный (если стоят рядом), иначе одна карточка.
        var lo = from
        var hi = from
        val p = items[from]
        if (p.linkLeaderId.isNotEmpty() && from > 0 && items[from - 1].id == p.linkLeaderId) lo = from - 1
        val leaderId = items[lo].id
        if (lo + 1 <= items.lastIndex && items[lo + 1].linkLeaderId == leaderId) hi = lo + 1
        if (to in lo..hi) return null
        val block = items.subList(lo, hi + 1).toList()
        val rest = items.filterIndexed { i, _ -> i < lo || i > hi }.toMutableList()
        val insert = (if (to > hi) to - block.size + 1 else to).coerceIn(0, rest.size)
        rest.addAll(insert, block)
        // Связанный профиль всегда сразу под ведущим: если карточка встала между ними
        // (например, одиночный профиль перетащили на связанного), она выносится за пару.
        val fixed = Links.normalizeOrder(rest)
        if (fixed.map { it.id } == items.map { it.id }) return null
        return fixed
    }

    /**
     * Последовательность одиночных сдвигов, превращающая порядок [before] в порядок
     * [after] (по id): каждый шаг — перемещение одной карточки, пригодное для
     * notifyItemMoved. Пустой список — наборы карточек разные или порядок совпал.
     */
    fun shifts(before: List<Profile>, after: List<Profile>): List<Shift> {
        if (before.size != after.size) return emptyList()
        val cur = before.map { it.id }.toMutableList()
        val out = ArrayList<Shift>()
        for (i in after.indices) {
            val want = after[i].id
            if (cur[i] == want) continue
            val j = cur.indexOf(want)
            if (j < 0) return emptyList()
            cur.removeAt(j)
            cur.add(i, want)
            out.add(Shift(j, i))
        }
        return out
    }
}
