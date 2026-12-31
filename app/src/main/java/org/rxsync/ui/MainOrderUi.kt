package org.rxsync.ui

import android.widget.Toast
import androidx.recyclerview.widget.ItemTouchHelper
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import org.rxsync.app.R
import org.rxsync.data.ProfileStore

/** Главный экран: правка порядка карточек профилей. */

// ---------- порядок карточек ----------

/** Долгое нажатие в режиме правки поднимает карточку; порядок сохраняется сразу. */
internal fun MainActivity.attachReorder(list: RecyclerView) {
    val cb = object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun isLongPressDragEnabled(): Boolean = state.editMode
        override fun isItemViewSwipeEnabled(): Boolean = false
        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = vh.adapterPosition
            val to = target.adapterPosition
            if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
            val moved = adapter.move(from, to)
            if (moved) ProfileStore.reorder(adapter.orderIds())
            return moved
        }
        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
    }
    ItemTouchHelper(cb).attachToRecyclerView(list)
}

internal fun MainActivity.enterEditMode() {
    val all = ProfileStore.all()
    when (MainRules.editCheck(state.batchActive, state.running.size, all.size)) {
        MainRules.EditCheck.WAIT -> {
            Toast.makeText(this, R.string.main_edit_wait, Toast.LENGTH_SHORT).show()
            return
        }
        MainRules.EditCheck.NEED_TWO -> {
            Toast.makeText(this, R.string.main_edit_need_two, Toast.LENGTH_SHORT).show()
            return
        }
        MainRules.EditCheck.OK -> Unit
    }
    state.orderBeforeEdit = all.map { it.id }
    state.editMode = true
    // В правке порядка карточки только перетаскиваются: анимации смены мест не нужны.
    savedAnimator = binding.profiles.itemAnimator
    binding.profiles.itemAnimator = null
    adapter.editMode = true
    applyEditUi()
    Toast.makeText(this, R.string.main_edit_hint, Toast.LENGTH_SHORT).show()
}

/** Выход из правки: [save] true — оставить новый порядок, false — вернуть прежний. */
internal fun MainActivity.exitEditMode(save: Boolean) {
    if (!state.editMode) return
    if (!save) ProfileStore.reorder(state.orderBeforeEdit)
    state.editMode = false
    binding.profiles.itemAnimator = savedAnimator
    savedAnimator = null
    adapter.editMode = false
    applyEditUi()
    refresh()
}

internal fun MainActivity.applyEditUi() {
    val editVis = if (state.editMode) View.VISIBLE else View.GONE
    val normVis = if (state.editMode) View.GONE else View.VISIBLE
    val header = binding.viewMainHeader
    header.batchStart.visibility = normVis
    header.batchStop.visibility = normVis
    header.mainMenu.visibility = normVis
    header.addProfile.visibility = normVis
    header.headerCancel.visibility = editVis
    header.headerDone.visibility = editVis
}

