package org.rxsync.ui

import android.widget.Toast
import android.view.View
import org.rxsync.app.R

/** Восстановление: ответы окон сообщений и подтверждений, вид экрана после пересоздания. */

// ---------- шаг 4: восстановление ----------

/** Ответы окон сообщений и подтверждений. */
internal fun RestoreActivity.onConfirm(id: String, action: String, extra: String?) {
    if (id == RestoreActivity.CONFIRM_STORAGE) {
        if (action == ConfirmDialog.ACTION_POSITIVE) {
            StoragePrompt.openAllFiles(this)
        } else {
            state.pendingPick = RestoreState.PICK_NONE
            state.pendingExtraDir = null
            Toast.makeText(this, getString(R.string.restore_need_storage), Toast.LENGTH_LONG).show()
        }
        return
    }
    if (id == RestoreRunUi.CONFIRM_STOP_RESTORE && action == ConfirmDialog.ACTION_POSITIVE) run.stopRestore()
}

/** Экран пересоздан: прежний список архивов и выбранный архив (без нового поиска). */
internal fun RestoreActivity.showStateAfterRecreate() {
    buildArchiveRows()
    val n = state.found.size
    if (n > 0) {
        binding.restoreScanStatus.text =
            if (n == 1) getString(R.string.restore_found_one) else getString(R.string.restore_found_many, n)
        showSource(true, getString(R.string.restore_pick_other))
    } else if (state.sourceFolder != null) {
        binding.restoreScanStatus.text = getString(R.string.restore_scanning_in, state.sourceFolder)
    }
    val sel = state.selected ?: return
    val m = sel.manifest
    if (m != null && sel.dataKey != null) {
        showKeyBlock(false)
        showSummary(m, sel.index.time)
    } else {
        showKeyBlock(true)
        binding.restoreSummary.visibility = View.VISIBLE
        binding.restoreSummary.text = getString(R.string.restore_key_needed)
    }
}
