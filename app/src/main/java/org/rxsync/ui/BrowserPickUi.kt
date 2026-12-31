package org.rxsync.ui

import android.view.View

/**
 * Отметки объектов в окне обзора: долгое нажатие включает отметки, короткое нажатие
 * при отметках отмечает или снимает отметку, кнопки над списком отмечают все показанные
 * объекты или сбрасывают выбор.
 */
internal object BrowserPickUi {

    /** Долгое нажатие на строке: включает отметки и отмечает объект. */
    fun longPress(f: BrowserFragment, row: BrowserDialog.Row) {
        if (row.kind != BrowserDialog.KIND_DIR && row.kind != BrowserDialog.KIND_FILE) return
        val w = f.win ?: return
        w.picking = true
        w.picked.add(row.name)
        f.renderRows()
        refresh(f)
    }

    /** Короткое нажатие при отметках: отметить или снять отметку. */
    fun toggle(f: BrowserFragment, row: BrowserDialog.Row) {
        val w = f.win ?: return
        if (!w.picked.remove(row.name)) w.picked.add(row.name)
        // Отметок не осталось — режим отметок выключается.
        if (w.picked.isEmpty()) w.picking = false
        f.renderRows()
        refresh(f)
    }

    /** Отметить все показанные объекты (кроме «..» и «＋ Новая папка»). */
    fun all(f: BrowserFragment) {
        val w = f.win ?: return
        for (r in f.rows) {
            if (r.kind == BrowserDialog.KIND_DIR || r.kind == BrowserDialog.KIND_FILE) w.picked.add(r.name)
        }
        f.renderRows()
        refresh(f)
    }

    /** Сбросить выбор и выйти из отметок. */
    fun none(f: BrowserFragment) {
        val w = f.win ?: return
        w.picked.clear()
        w.picking = false
        f.renderRows()
        refresh(f)
    }

    /**
     * Показать или скрыть кнопки «Выбрать все» и «Сбросить выбор» над списком
     * и обновить доступность кнопки «Выбрать»: при отметках она недоступна —
     * отметки ведут к файловым операциям, а не к выбору папки.
     */
    fun refresh(f: BrowserFragment) {
        val b = f.binding ?: return
        val w = f.win ?: return
        val v = if (w.picking) View.VISIBLE else View.GONE
        b.browserPickAll.visibility = v
        b.browserPickNone.visibility = v
        b.browserChoose.isEnabled = !w.busy && !w.picking
    }
}
