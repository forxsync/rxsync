package org.rxsync.ui

import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.data.Access
import org.rxsync.data.AppSettings
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.net.SmbPaths
import org.rxsync.data.ProfileStore
import org.rxsync.ops.OpsClip
import org.rxsync.ops.OpsClipboard
import org.rxsync.ops.OpsItem
import org.rxsync.ops.OpsNames
import org.rxsync.ops.OpsPath
import org.rxsync.ops.OpsSummary

/** Меню действий в окне обзора: копировать, вырезать, вставить, удалить, переименовать, обновить.
 *  */
internal object BrowserOpsUi {

    internal const val MENU_ID = "browser:ops_menu"
    internal const val DELETE_ID = "browser:ops_delete"
    internal const val DELETE_WARN_ID = "browser:ops_delete_warn"
    internal const val DELETE_FAIL_ID = "browser:ops_delete_fail"
    internal const val TRASH_WARN_ID = "browser:trash_size_warn"
    internal const val RENAME_ID = "browser:ops_rename"
    internal const val SHARE_ID = "browser:smb_share"

    /** Меню действий: какие пункты показаны и какие действия за ними (по номеру пункта). */
    fun menu(f: BrowserFragment) {
        val act = f.activity as? FragmentActivity ?: return
        val w = f.win ?: return
        val items = ArrayList<String>()
        val actions = ArrayList<String>()
        // Корень SMB — список общих папок: файловых действий там нет, можно только ввести шару вручную.
        val smbRoot = !w.local && w.profile.access == Access.SMB && SmbPaths.isRoot(w.pathText)
        if (smbRoot) {
            items.add(act.getString(R.string.browser_smb_manual)); actions.add("smb_share")
            items.add(act.getString(R.string.ops_refresh)); actions.add("refresh")
            w.opsMenu = actions
            ListDialog.show(act, MENU_ID, title = act.getString(R.string.ops_menu_title), items = items, resultKey = BrowserFragment.BROWSER_RESULT)
            return
        }
        if (w.picked.isNotEmpty()) {
            items.add(act.getString(R.string.ops_copy)); actions.add("copy")
            items.add(act.getString(R.string.ops_cut)); actions.add("cut")
            if (w.picked.size == 1) {
                items.add(act.getString(R.string.ops_rename)); actions.add("rename")
            }
            items.add(act.getString(R.string.ops_delete)); actions.add("delete")
        }
        // Буфер один на приложение: вставить можно в любом профиле и на любой стороне.
        if (OpsClipboard.get() != null) {
            items.add(act.getString(R.string.ops_paste)); actions.add("paste")
            items.add(act.getString(R.string.ops_clip_clear)); actions.add("clear_clip")
        }
        items.add(act.getString(R.string.ops_refresh)); actions.add("refresh")
        // По rsync-демону файловых операций и корзины нет.
        if (w.local || w.profile.access != Access.RSYNC) {
            items.add(act.getString(R.string.browser_menu_trash)); actions.add("trash")
        }
        w.opsMenu = actions
        ListDialog.show(
            act, MENU_ID,
            title = act.getString(R.string.ops_menu_title),
            items = items,
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }

    fun menuChosen(f: BrowserFragment, index: Int) {
        val w = f.win ?: return
        when (w.opsMenu.getOrNull(index)) {
            "copy" -> copy(f, cut = false)
            "cut" -> copy(f, cut = true)
            "paste" -> paste(f)
            "clear_clip" -> clearClip(f)
            "rename" -> askRename(f)
            "delete" -> askDelete(f)
            "refresh" -> BrowserLoader.load(f, w.pathText)
            "trash" -> openTrash(f)
            "smb_share" -> askShare(f)
        }
    }

    /** Ввод имени общей папки SMB вручную: список шар отдаёт не каждый сервер. */
    private fun askShare(f: BrowserFragment) {
        val act = f.activity as? FragmentActivity ?: return
        InputDialog.show(
            act, SHARE_ID,
            title = act.getString(R.string.browser_smb_manual),
            hint = act.getString(R.string.browser_smb_share_hint),
            emptyMessage = act.getString(R.string.ops_invalid_name),
            positive = act.getString(R.string.common_open),
            negative = act.getString(R.string.common_cancel),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }

    /** Введено имя общей папки: открыть «/имя». */
    fun shareEntered(f: BrowserFragment, name: String) {
        val n = name.trim().trim('/')
        if (n.isEmpty() || n.contains('/') || n.contains('\\')) {
            val act = f.activity ?: return
            Toast.makeText(act, act.getString(R.string.ops_invalid_name), Toast.LENGTH_SHORT).show()
            return
        }
        BrowserLoader.load(f, SmbPaths.ROOT + n)
    }

    /** Отмеченные объекты: папки, затем файлы — в том же порядке, что в списке. */
    fun items(f: BrowserFragment): List<OpsItem> {
        val w = f.win ?: return emptyList()
        val out = ArrayList<OpsItem>()
        for (name in w.dirs) {
            if (w.picked.contains(name)) out.add(OpsItem(OpsPath.join(w.pathText, name), name, true, 0L))
        }
        for ((name, size) in w.files) {
            if (w.picked.contains(name)) out.add(OpsItem(OpsPath.join(w.pathText, name), name, false, size))
        }
        return out
    }

    private fun copy(f: BrowserFragment, cut: Boolean) {
        val w = f.win ?: return
        val list = items(f)
        if (list.isEmpty()) return
        val mode = if (cut) OpsClip.Mode.CUT else OpsClip.Mode.COPY
        OpsClipboard.put(OpsClip(mode, w.profile.id, w.local, w.pathText, list))
        BrowserPickUi.none(f)
        val act = f.activity ?: return
        val msg = act.getString(if (cut) R.string.ops_cut_done else R.string.ops_copied, list.size)
        Toast.makeText(act, msg, Toast.LENGTH_SHORT).show()
    }

    private fun paste(f: BrowserFragment) {
        val w = f.win ?: return
        val act = f.activity ?: return
        val clip = OpsClipboard.get() ?: return
        val srcProfile = if (clip.local) w.profile else ProfileStore.get(clip.profileId)
        if (srcProfile == null) {
            // Профиль-источник удалён: пути буфера больше не к чему привязать.
            OpsClipboard.clear()
            Toast.makeText(act, act.getString(R.string.ops_clip_gone), Toast.LENGTH_SHORT).show()
            return
        }
        if (!clip.local && srcProfile.access == Access.RSYNC) {
            // По rsync-демону действий с файлами нет: буфер остаётся, вставить его можно в другой профиль.
            Toast.makeText(act, act.getString(R.string.ops_clip_rsync), Toast.LENGTH_SHORT).show()
            return
        }
        val cut = clip.mode == OpsClip.Mode.CUT
        val kind = if (cut) BrowserOpsRun.KIND_MOVE else BrowserOpsRun.KIND_COPY
        BrowserOpsRun.start(f, kind, srcProfile, clip.local, w.local, clip.items, w.pathText, clearClip = cut)
    }

    private fun clearClip(f: BrowserFragment) {
        val act = f.activity ?: return
        OpsClipboard.clear()
        Toast.makeText(act, act.getString(R.string.ops_clip_cleared), Toast.LENGTH_SHORT).show()
    }

    private fun askDelete(f: BrowserFragment) {
        val act = f.activity as? FragmentActivity ?: return
        val list = items(f)
        if (list.isEmpty()) return
        ConfirmDialog.show(
            act, DELETE_ID,
            title = act.getString(R.string.ops_delete),
            message = act.getString(R.string.ops_delete_confirm, list.size),
            positive = act.getString(R.string.trash_btn),
            neutral = act.getString(R.string.ops_delete_forever),
            negative = act.getString(R.string.common_cancel),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }

    /** «В корзину»: перенести отмеченные объекты в корзину стороны окна. */
    fun trashConfirmed(f: BrowserFragment) {
        val w = f.win ?: return
        val list = items(f)
        if (list.isEmpty()) return
        BrowserOpsRun.start(f, BrowserOpsRun.KIND_TRASH, w.profile, w.local, w.local, list, "")
    }

    /** «Удалить навсегда»: второе подтверждение (если его не отключили галкой). */
    fun deleteForever(f: BrowserFragment) {
        val act = f.activity as? FragmentActivity ?: return
        val list = items(f)
        if (list.isEmpty()) return
        if (AppSettings.trashDeleteWarnOff(act.applicationContext)) {
            deleteConfirmed(f)
            return
        }
        ConfirmDialog.show(
            act, DELETE_WARN_ID,
            title = act.getString(R.string.ops_delete_forever),
            message = act.getString(R.string.trash_warn_message),
            positive = act.getString(R.string.ops_delete_forever),
            negative = act.getString(R.string.common_cancel),
            checkbox = act.getString(R.string.trash_warn_check),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }

    /** Второе подтверждение получено; [extra] — состояние галки «Больше не показывать». */
    fun warnConfirmed(f: BrowserFragment, extra: String?) {
        val act = f.activity ?: return
        if (extra == "1") AppSettings.setTrashDeleteWarnOff(act.applicationContext, true)
        deleteConfirmed(f)
    }

    /** Удаление без корзины: удалить отмеченные объекты на стороне окна. */
    fun deleteConfirmed(f: BrowserFragment) {
        val w = f.win ?: return
        val list = items(f)
        if (list.isEmpty()) return
        BrowserOpsRun.start(f, BrowserOpsRun.KIND_DELETE, w.profile, w.local, w.local, list, "")
    }

    /** Объекты не удалось перенести в корзину: предложить удалить их навсегда. */
    fun askDeleteFailed(f: BrowserFragment, list: List<OpsItem>) {
        val act = f.activity as? FragmentActivity ?: return
        if (list.isEmpty()) return
        f.win?.opsFailed = list
        val reason = f.win?.trashReason.orEmpty()
        val text = act.getString(R.string.trash_move_fail_msg) +
            if (reason.isBlank()) "" else "\n" + act.getString(R.string.trash_move_fail_reason, reason)
        ConfirmDialog.show(
            act, DELETE_FAIL_ID,
            title = act.getString(R.string.trash_move_fail_title),
            message = text,
            positive = act.getString(R.string.ops_delete_forever),
            negative = act.getString(R.string.common_cancel),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }

    /** Удалить навсегда те объекты, которые не удалось перенести в корзину. */
    fun deleteFailedNow(f: BrowserFragment) {
        val w = f.win ?: return
        val list = w.opsFailed ?: return
        w.opsFailed = null
        if (list.isEmpty()) return
        BrowserOpsRun.start(f, BrowserOpsRun.KIND_DELETE, w.profile, w.local, w.local, list, "")
    }

    /** Корзина больше 1 ГБ: одно предупреждение с кнопками «Очистить корзину» и «Не сейчас». */
    fun warnTrashSize(f: BrowserFragment, size: Long) {
        val act = f.activity as? FragmentActivity ?: return
        ConfirmDialog.show(
            act, TRASH_WARN_ID,
            title = act.getString(R.string.trash_warn_title),
            message = act.getString(
                R.string.trash_warn_text,
                BrowserFragment.formatSize(act, size),
                AppSettings.trashDays(act.applicationContext)
            ),
            positive = act.getString(R.string.trash_menu_clear),
            negative = act.getString(R.string.trash_warn_later),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }

    /** Окно «Корзина» для стороны окна обзора. */
    private fun openTrash(f: BrowserFragment) {
        val w = f.win ?: return
        val act = f.activity ?: return
        val mode = if (w.local) TrashActivity.MODE_DEVICE else TrashActivity.MODE_SERVER
        TrashActivity.start(act, w.profile, mode, Links.title(w.profile))
    }

    /** «Очистить корзину» из предупреждения о размере: окно «Корзина» сразу спрашивает об очистке. */
    fun openTrashClear(f: BrowserFragment) {
        val w = f.win ?: return
        val act = f.activity ?: return
        val mode = if (w.local) TrashActivity.MODE_DEVICE else TrashActivity.MODE_SERVER
        TrashActivity.start(act, w.profile, mode, Links.title(w.profile), clear = true)
    }

    private fun askRename(f: BrowserFragment) {
        val act = f.activity as? FragmentActivity ?: return
        val name = f.win?.picked?.firstOrNull() ?: return
        InputDialog.show(
            act, RENAME_ID,
            title = act.getString(R.string.ops_rename),
            hint = act.getString(R.string.ops_rename_hint),
            initial = name,
            emptyMessage = act.getString(R.string.ops_invalid_name),
            positive = act.getString(R.string.ops_rename),
            negative = act.getString(R.string.common_cancel),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }

    /** Введено новое имя отмеченного объекта: проверить имя и переименовать. */
    fun renameEntered(f: BrowserFragment, name: String) {
        val act = f.activity ?: return
        val w = f.win ?: return
        val from = w.picked.firstOrNull() ?: return
        if (!OpsNames.valid(name)) {
            Toast.makeText(act, act.getString(R.string.ops_invalid_name), Toast.LENGTH_SHORT).show()
            askRename(f)
            return
        }
        val list = items(f).filter { it.name == from }
        if (list.isEmpty()) return
        BrowserOpsRun.start(f, BrowserOpsRun.KIND_RENAME, w.profile, w.local, w.local, list, "", newName = name)
    }
}
