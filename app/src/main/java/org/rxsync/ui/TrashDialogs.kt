package org.rxsync.ui

import org.rxsync.app.R
import org.rxsync.ops.TrashEntry

/** Диалоги окна «Корзина»: меню, выбор действия для строки и подтверждения. Идентификаторы
 * диалогов — у окна ([TrashWindow]); здесь только показ с текстами. */
internal object TrashDialogs {

    fun menu(activity: TrashActivity, listId: String) {
        ListDialog.show(
            activity, listId,
            title = activity.getString(R.string.ops_menu_title),
            items = listOf(activity.getString(R.string.ops_refresh), activity.getString(R.string.trash_menu_clear))
        )
    }

    fun row(activity: TrashActivity, listId: String, e: TrashEntry) {
        ListDialog.show(
            activity, listId,
            title = e.original,
            items = listOf(activity.getString(R.string.trash_restore), activity.getString(R.string.ops_delete)),
            cancel = activity.getString(R.string.common_cancel)
        )
    }

    fun removeConfirm(activity: TrashActivity, id: String, name: String) {
        ConfirmDialog.show(
            activity, id,
            title = activity.getString(R.string.ops_delete),
            message = activity.getString(R.string.trash_remove_confirm, name),
            positive = activity.getString(R.string.ops_delete),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    fun removeManyConfirm(activity: TrashActivity, id: String, count: Int) {
        ConfirmDialog.show(
            activity, id,
            title = activity.getString(R.string.ops_delete),
            message = activity.getString(R.string.trash_remove_many_confirm, count),
            positive = activity.getString(R.string.ops_delete),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    fun restoreConflict(activity: TrashActivity, id: String, name: String) {
        ConfirmDialog.show(
            activity, id,
            title = activity.getString(R.string.ops_conflict_title),
            message = activity.getString(R.string.trash_restore_conflict, name),
            positive = activity.getString(R.string.ops_replace),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    fun restoreManyConflict(activity: TrashActivity, id: String, count: Int) {
        ConfirmDialog.show(
            activity, id,
            title = activity.getString(R.string.ops_conflict_title),
            message = activity.getString(R.string.trash_restore_many_conflict, count),
            positive = activity.getString(R.string.ops_replace_all),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    fun clearConfirm(activity: TrashActivity, id: String, count: Int) {
        ConfirmDialog.show(
            activity, id,
            title = activity.getString(R.string.trash_menu_clear),
            message = activity.getString(R.string.trash_clear_confirm, count),
            positive = activity.getString(R.string.trash_menu_clear),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    fun warnBig(activity: TrashActivity, id: String, size: String, days: Int) {
        ConfirmDialog.show(
            activity, id,
            title = activity.getString(R.string.trash_warn_title),
            message = activity.getString(R.string.trash_warn_text, size, days),
            positive = activity.getString(R.string.trash_menu_clear),
            negative = activity.getString(R.string.trash_warn_later)
        )
    }
}
