package org.rxsync.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import kotlinx.coroutines.launch
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityTrashBinding
import org.rxsync.data.Access
import org.rxsync.data.AppSettings
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.ops.TrashEntry
import org.rxsync.ops.TrashOps
import org.rxsync.ops.TrashRules

/** Окно «Корзина»: список объектов сторон, отметки, восстановление, удаление и очистка. Работа с
 * корзиной — в [TrashWork] и [TrashActions], здесь только виды и диалоги окна. */
internal class TrashWindow(
    private val activity: TrashActivity,
    private val binding: ActivityTrashBinding
) {
    private lateinit var profile: Profile
    private var mode = TrashActivity.MODE_SERVER
    private lateinit var adapter: TrashAdapter
    private val entries = ArrayList<TrashEntry>()
    private val sideOf = HashMap<TrashEntry, Boolean>()
    private var rowEntry: TrashEntry? = null
    private val selection = TrashSelection()
    private var busyPending: List<Pair<TrashEntry, Boolean>> = emptyList()
    private var busy = false

    private val app: Context get() = activity.applicationContext

    /** Показ окна: подписи, список, кнопки и первая загрузка. */
    fun open(profile: Profile, mode: Int, title: String) {
        this.profile = profile
        this.mode = mode
        binding.trashTitle.text = activity.getString(R.string.trash_title)
        binding.trashSubtitle.text = title
        adapter = TrashAdapter(
            entries,
            { selection.picking },
            { selection.isPicked(it) },
            { pos -> onRowClick(pos) },
            { pos -> onRowLong(pos) }
        )
        binding.trashList.layoutManager = LinearLayoutManager(activity)
        binding.trashList.adapter = adapter
        binding.trashOpsMenu.setOnClickListener { showMenu() }
        binding.trashClose.setOnClickListener { activity.finish() }
        binding.trashPickAll.setOnClickListener { pickAll() }
        binding.trashPickNone.setOnClickListener { pickNone() }
        binding.trashPickRestore.setOnClickListener { askRestorePicked() }
        binding.trashPickDelete.setOnClickListener { askRemovePicked() }
        load()
    }

    /** Стороны, корзины которых показывает окно: true — устройство, false — сервер. */
    private fun sides(): List<Boolean> = when (mode) {
        TrashActivity.MODE_DEVICE -> listOf(true)
        TrashActivity.MODE_BOTH -> {
            val server = profile.direction != Direction.LOCAL && profile.access != Access.RSYNC
            if (server) listOf(true, false) else listOf(true)
        }
        else -> listOf(false)
    }

    private fun toast(text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun load() {
        setBusy(true, activity.getString(R.string.browser_loading))
        val sides = sides()
        activity.uiScope.launch {
            val res = TrashWork.load(app, profile, sides)
            if (activity.isFinishing || activity.isDestroyed) return@launch
            entries.clear()
            sideOf.clear()
            for ((e, local) in res.items) {
                entries.add(e)
                sideOf[e] = local
            }
            selection.reset()
            setBusy(false)
            refreshPick()
            val failedSides = res.failed
            if (failedSides.isNotEmpty() && entries.isEmpty()) {
                binding.trashStatus.text = activity.getString(
                    R.string.browser_error, activity.getString(R.string.browser_ftp_error)
                )
            } else if (entries.isEmpty()) {
                binding.trashStatus.text = activity.getString(R.string.trash_empty)
            } else {
                val total = TrashOps.totalSize(entries)
                val size = activity.getString(
                    R.string.trash_size, entries.size,
                    BrowserFragment.formatSize(activity, total)
                )
                binding.trashStatus.text = if (failedSides.isEmpty()) size else {
                    val names = failedSides.joinToString(", ") {
                        activity.getString(if (it) R.string.main_switch_device else R.string.main_switch_server)
                    }
                    activity.getString(R.string.trash_partial, size, names)
                }
                warnIfBig(total)
            }
            // Окно замены при восстановлении отмеченных — после обновления списка, когда ход закончен.
            if (busyPending.isNotEmpty()) {
                TrashDialogs.restoreManyConflict(activity, RESTORE_MANY_CONFIRM, busyPending.size)
            }
        }
    }

    /** Ход действия: строка состояния сверху, кнопки недоступны до конца. */
    private fun setBusy(on: Boolean, status: String? = null) {
        busy = on
        if (status != null) binding.trashStatus.text = status
        refreshButtons()
    }

    private fun refreshButtons() {
        val v = !busy
        binding.trashOpsMenu.isEnabled = v
        binding.trashPickAll.isEnabled = v
        binding.trashPickNone.isEnabled = v
        binding.trashPickRestore.isEnabled = v && selection.count > 0
        binding.trashPickDelete.isEnabled = v && selection.count > 0
    }

    private fun showMenu() {
        if (busy) return
        TrashDialogs.menu(activity, MENU_ID)
    }

    /** Предупреждение «Корзина больше 1 ГБ» — один раз на профиль: размер здесь уже посчитан. */
    private fun warnIfBig(total: Long) {
        if (total <= TrashRules.WARN_SIZE) return
        if (AppSettings.trashSizeWarned(app, profile.id)) return
        AppSettings.setTrashSizeWarned(app, profile.id)
        val size = BrowserFragment.formatSize(activity, total)
        TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_warn, size))
        TrashDialogs.warnBig(activity, WARN_ID, size, AppSettings.trashDays(app))
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun refreshPick() {
        val show = selection.picking && entries.isNotEmpty()
        val v = if (show) View.VISIBLE else View.GONE
        binding.trashPickAll.visibility = v
        binding.trashPickNone.visibility = v
        binding.trashPickActions.visibility = v
        binding.trashPickRestore.text = activity.getString(R.string.trash_restore_picked, selection.count)
        binding.trashPickDelete.text = activity.getString(R.string.trash_remove_picked, selection.count)
        refreshButtons()
        adapter.notifyDataSetChanged()
    }

    private fun onRowClick(pos: Int) {
        if (busy) return
        val e = entries.getOrNull(pos) ?: return
        if (selection.picking) selection.toggle(e) else askRow(pos)
        refreshPick()
    }

    private fun onRowLong(pos: Int) {
        if (busy) return
        val e = entries.getOrNull(pos) ?: return
        selection.longPress(e)
        refreshPick()
    }

    private fun pickAll() {
        if (busy) return
        selection.pickAll(entries)
        refreshPick()
    }

    private fun pickNone() {
        if (busy) return
        selection.reset()
        refreshPick()
    }

    private fun askRow(pos: Int) {
        if (busy) return
        val e = entries.getOrNull(pos) ?: return
        rowEntry = e
        TrashDialogs.row(activity, ROW_ID, e)
    }

    /** Итог выбора в диалогах окна: передан из [ConfirmDialog.listen] в [TrashActivity]. */
    fun onConfirm(id: String, action: String, extra: String?) {
        when (id) {
            MENU_ID -> if (action == ConfirmDialog.ACTION_SELECT) {
                when (extra) {
                    "0" -> load()
                    "1" -> askClear()
                }
            }
            ROW_ID -> if (action == ConfirmDialog.ACTION_SELECT) {
                when (extra) {
                    "0" -> startRestore()
                    "1" -> askRemove()
                }
            }
            RESTORE_CONFIRM -> if (action == ConfirmDialog.ACTION_POSITIVE) doRestore(replace = true)
            RESTORE_MANY_CONFIRM -> if (action == ConfirmDialog.ACTION_POSITIVE) {
                val list = busyPending
                busyPending = emptyList()
                if (list.isNotEmpty()) doRestoreMany(list, replace = true)
            }
            REMOVE_CONFIRM -> if (action == ConfirmDialog.ACTION_POSITIVE) doRemove()
            REMOVE_MANY_CONFIRM -> if (action == ConfirmDialog.ACTION_POSITIVE) doRemovePicked()
            CLEAR_CONFIRM -> if (action == ConfirmDialog.ACTION_POSITIVE) doClear()
            WARN_ID -> if (action == ConfirmDialog.ACTION_POSITIVE) askClear()
        }
    }

    private fun askRemove() {
        val e = rowEntry ?: return
        TrashDialogs.removeConfirm(activity, REMOVE_CONFIRM, e.name)
    }

    private fun askRestorePicked() {
        if (busy) return
        val list = selection.list().map { it to (sideOf[it] ?: false) }
        if (list.isEmpty()) return
        doRestoreMany(list, replace = false)
    }

    private fun askRemovePicked() {
        if (busy || selection.count == 0) return
        TrashDialogs.removeManyConfirm(activity, REMOVE_MANY_CONFIRM, selection.count)
    }

    /** Восстановление отмеченных: занятые места запоминаются и предлагаются к замене одним окном. */
    private fun doRestoreMany(list: List<Pair<TrashEntry, Boolean>>, replace: Boolean) {
        if (busy || list.isEmpty()) return
        setBusy(true, activity.getString(R.string.trash_restoring, list.first().first.original))
        activity.uiScope.launch {
            val res = TrashActions.restoreMany(app, profile, list, replace) { e ->
                binding.trashStatus.text = activity.getString(R.string.trash_restoring, e.original)
            }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            setBusy(false)
            selection.reset()
            if (res.fail == 0) toast(activity.getString(R.string.trash_restore_many_done, res.done))
            else toast(activity.getString(R.string.trash_restore_many_fail, res.done, res.fail))
            if (res.taken.isNotEmpty() && !replace) busyPending = res.taken
            load()
        }
    }

    private fun doRemovePicked() {
        if (busy || selection.count == 0) return
        val list = selection.list()
        setBusy(true, activity.getString(R.string.trash_removing, list.first().original))
        activity.uiScope.launch {
            val res = TrashActions.removeMany(app, profile, list, sideOf) { e ->
                binding.trashStatus.text = activity.getString(R.string.trash_removing, e.original)
            }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            setBusy(false)
            if (res.fail == 0) toast(activity.getString(R.string.trash_remove_many_done, res.done))
            else toast(activity.getString(R.string.trash_remove_many_fail, res.done, res.fail))
            selection.reset()
            load()
        }
    }

    private fun askClear() {
        if (busy) return
        if (entries.isEmpty()) {
            toast(activity.getString(R.string.trash_clear_nothing))
            return
        }
        TrashDialogs.clearConfirm(activity, CLEAR_CONFIRM, entries.size)
    }

    private fun startRestore() {
        if (busy) return
        val e = rowEntry ?: return
        setBusy(true, activity.getString(R.string.trash_restoring, e.original))
        activity.uiScope.launch {
            val (status, error) = TrashWork.restore(app, profile, e, sideOf[e] ?: false, replace = false)
            when (status) {
                TrashWork.RESTORED -> {
                    setBusy(false)
                    toast(activity.getString(R.string.trash_restored, e.original))
                    load()
                }
                TrashWork.BUSY -> {
                    setBusy(false)
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        TrashDialogs.restoreConflict(activity, RESTORE_CONFIRM, e.name)
                    }
                }
                else -> {
                    setBusy(false)
                    toast(activity.getString(R.string.trash_restore_fail, error.ifEmpty { e.name }))
                }
            }
        }
    }

    private fun doRestore(replace: Boolean) {
        if (busy) return
        val e = rowEntry ?: return
        setBusy(true, activity.getString(R.string.trash_restoring, e.original))
        activity.uiScope.launch {
            val (status, error) = TrashWork.restore(app, profile, e, sideOf[e] ?: false, replace)
            if (status == TrashWork.RESTORED) {
                setBusy(false)
                toast(activity.getString(R.string.trash_restored, e.original))
                load()
            } else {
                setBusy(false)
                toast(activity.getString(R.string.trash_restore_fail, error.ifEmpty { e.name }))
            }
        }
    }

    private fun doRemove() {
        if (busy) return
        val e = rowEntry ?: return
        setBusy(true, activity.getString(R.string.trash_removing, e.original))
        activity.uiScope.launch {
            val ok = TrashWork.remove(app, profile, e, sideOf[e] ?: false)
            setBusy(false)
            if (ok) load()
            else if (!activity.isFinishing && !activity.isDestroyed) {
                toast(activity.getString(R.string.trash_remove_fail, e.name))
            }
        }
    }

    private fun doClear() {
        if (busy) return
        val total = TrashOps.totalSize(entries)
        val sizeText = BrowserFragment.formatSize(activity, total)
        val sides = sides()
        setBusy(true, activity.getString(R.string.trash_clearing))
        activity.uiScope.launch {
            val res = TrashActions.clear(app, profile, sides)
            if (activity.isFinishing || activity.isDestroyed) return@launch
            val done = activity.getString(R.string.trash_clear_done, res.count, sizeText)
            if (res.failed.isEmpty()) {
                toast(done)
            } else {
                val names = res.failed.joinToString(", ") {
                    activity.getString(if (it) R.string.main_switch_device else R.string.main_switch_server)
                }
                toast(activity.getString(R.string.trash_partial, done, names))
            }
            load()
        }
    }

    companion object {
        private const val MENU_ID = "trash:menu"
        private const val ROW_ID = "trash:row"
        private const val RESTORE_CONFIRM = "trash:restore_confirm"
        private const val RESTORE_MANY_CONFIRM = "trash:restore_many_confirm"
        private const val REMOVE_CONFIRM = "trash:remove_confirm"
        private const val REMOVE_MANY_CONFIRM = "trash:remove_many_confirm"
        private const val CLEAR_CONFIRM = "trash:clear_confirm"
        private const val WARN_ID = "trash:size_warn"
    }
}
