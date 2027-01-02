package org.rxsync.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import kotlinx.coroutines.launch
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityTrashBinding
import org.rxsync.data.Access
import org.rxsync.data.AppSettings
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.ops.TrashEntry
import org.rxsync.ops.TrashOps
import org.rxsync.ops.TrashRules

/** Окно «Корзина»: объекты, удалённые с этой стороны, — исходный путь, размер, дата; восстановление,
 * удаление и очистка корзины. Просроченное убирается при открытии окна. */
class TrashActivity : ThemedActivity() {

    private lateinit var binding: ActivityTrashBinding
    private lateinit var profile: Profile
    private var mode = MODE_SERVER
    private lateinit var adapter: TrashAdapter
    private val entries = ArrayList<TrashEntry>()
    private val sideOf = HashMap<TrashEntry, Boolean>()
    private var rowEntry: TrashEntry? = null
    private val selection = TrashSelection()
    private var busyPending: List<Pair<TrashEntry, Boolean>> = emptyList()
    private var busy = false

    /** Стороны, корзины которых показывает окно: true — устройство, false — сервер. */
    private fun sides(): List<Boolean> = when (mode) {
        MODE_DEVICE -> listOf(true)
        MODE_BOTH -> {
            val server = profile.direction != Direction.LOCAL && profile.access != Access.RSYNC
            if (server) listOf(true, false) else listOf(true)
        }
        else -> listOf(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTrashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ProfileStore.init(this)
        val id = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        profile = ProfileStore.get(id) ?: run { finish(); return }
        mode = intent.getIntExtra(EXTRA_MODE, MODE_SERVER)
        ConfirmDialog.listen(this) { cid, action, extra -> onConfirm(cid, action, extra) }

        binding.trashTitle.text = getString(R.string.trash_title)
        binding.trashSubtitle.text = intent.getStringExtra(EXTRA_TITLE) ?: profile.name
        adapter = TrashAdapter(entries, { selection.picking }, { selection.isPicked(it) }, { pos -> onRowClick(pos) }, { pos -> onRowLong(pos) })
        binding.trashList.layoutManager = LinearLayoutManager(this)
        binding.trashList.adapter = adapter
        binding.trashOpsMenu.setOnClickListener { showMenu() }
        binding.trashClose.setOnClickListener { finish() }
        binding.trashPickAll.setOnClickListener { pickAll() }
        binding.trashPickNone.setOnClickListener { pickNone() }
        binding.trashPickRestore.setOnClickListener { askRestorePicked() }
        binding.trashPickDelete.setOnClickListener { askRemovePicked() }
        load()
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun load() {
        setBusy(true, getString(R.string.browser_loading))
        val app = applicationContext
        val sides = sides()
        uiScope.launch {
            val res = TrashWork.load(app, profile, sides)
            if (isFinishing || isDestroyed) return@launch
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
                binding.trashStatus.text = getString(R.string.browser_error, getString(R.string.browser_ftp_error))
            } else if (entries.isEmpty()) {
                binding.trashStatus.text = getString(R.string.trash_empty)
            } else {
                val total = TrashOps.totalSize(entries)
                val size = getString(
                    R.string.trash_size, entries.size,
                    BrowserFragment.formatSize(this@TrashActivity, total)
                )
                binding.trashStatus.text = if (failedSides.isEmpty()) size else {
                    val names = failedSides.joinToString(", ") {
                        getString(if (it) R.string.main_switch_device else R.string.main_switch_server)
                    }
                    getString(R.string.trash_partial, size, names)
                }
                warnIfBig(total)
            }
            // Окно замены при восстановлении отмеченных — после обновления списка, когда ход закончен.
            if (busyPending.isNotEmpty()) {
                val n = busyPending.size
                ConfirmDialog.show(
                    this@TrashActivity, RESTORE_MANY_CONFIRM,
                    title = getString(R.string.ops_conflict_title),
                    message = getString(R.string.trash_restore_many_conflict, n),
                    positive = getString(R.string.ops_replace_all),
                    negative = getString(R.string.common_cancel)
                )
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
        ListDialog.show(
            this, MENU_ID,
            title = getString(R.string.ops_menu_title),
            items = listOf(getString(R.string.ops_refresh), getString(R.string.trash_menu_clear))
        )
    }

    /** Предупреждение «Корзина больше 1 ГБ» — один раз на профиль: размер здесь уже посчитан. */
    private fun warnIfBig(total: Long) {
        if (total <= TrashRules.WARN_SIZE) return
        val app = applicationContext
        if (AppSettings.trashSizeWarned(app, profile.id)) return
        AppSettings.setTrashSizeWarned(app, profile.id)
        val size = BrowserFragment.formatSize(this, total)
        TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_warn, size))
        ConfirmDialog.show(
            this, WARN_ID,
            title = getString(R.string.trash_warn_title),
            message = getString(R.string.trash_warn_text, size, AppSettings.trashDays(app)),
            positive = getString(R.string.trash_menu_clear),
            negative = getString(R.string.trash_warn_later)
        )
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun refreshPick() {
        val show = selection.picking && entries.isNotEmpty()
        val v = if (show) View.VISIBLE else View.GONE
        binding.trashPickAll.visibility = v
        binding.trashPickNone.visibility = v
        binding.trashPickActions.visibility = v
        binding.trashPickRestore.text = getString(R.string.trash_restore_picked, selection.count)
        binding.trashPickDelete.text = getString(R.string.trash_remove_picked, selection.count)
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
        ListDialog.show(
            this, ROW_ID,
            title = e.original,
            items = listOf(getString(R.string.trash_restore), getString(R.string.ops_delete)),
            cancel = getString(R.string.common_cancel)
        )
    }

    private fun onConfirm(id: String, action: String, extra: String?) {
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
        ConfirmDialog.show(
            this, REMOVE_CONFIRM,
            title = getString(R.string.ops_delete),
            message = getString(R.string.trash_remove_confirm, e.name),
            positive = getString(R.string.ops_delete),
            negative = getString(R.string.common_cancel)
        )
    }

    private fun askRestorePicked() {
        if (busy) return
        val list = selection.list().map { it to (sideOf[it] ?: false) }
        if (list.isEmpty()) return
        doRestoreMany(list, replace = false)
    }

    private fun askRemovePicked() {
        if (busy || selection.count == 0) return
        ConfirmDialog.show(
            this, REMOVE_MANY_CONFIRM,
            title = getString(R.string.ops_delete),
            message = getString(R.string.trash_remove_many_confirm, selection.count),
            positive = getString(R.string.ops_delete),
            negative = getString(R.string.common_cancel)
        )
    }

    /** Восстановление отмеченных: занятые места запоминаются и предлагаются к замене одним окном. */
    private fun doRestoreMany(list: List<Pair<TrashEntry, Boolean>>, replace: Boolean) {
        if (busy || list.isEmpty()) return
        setBusy(true, getString(R.string.trash_restoring, list.first().first.original))
        uiScope.launch {
            var done = 0
            var fail = 0
            val taken = ArrayList<Pair<TrashEntry, Boolean>>()
            for ((e, local) in list) {
                binding.trashStatus.text = getString(R.string.trash_restoring, e.original)
                when (TrashWork.restore(applicationContext, profile, e, local, replace).first) {
                    TrashWork.RESTORED -> done++
                    TrashWork.BUSY -> taken.add(e to local)
                    else -> fail++
                }
            }
            if (isFinishing || isDestroyed) return@launch
            setBusy(false)
            selection.reset()
            if (fail == 0) toast(getString(R.string.trash_restore_many_done, done))
            else toast(getString(R.string.trash_restore_many_fail, done, fail))
            if (taken.isNotEmpty() && !replace) busyPending = taken
            load()
        }
    }

    private fun doRemovePicked() {
        if (busy || selection.count == 0) return
        val list = selection.list()
        setBusy(true, getString(R.string.trash_removing, list.first().original))
        uiScope.launch {
            var done = 0
            var fail = 0
            for (e in list) {
                binding.trashStatus.text = getString(R.string.trash_removing, e.original)
                if (TrashWork.remove(applicationContext, profile, e, sideOf[e] ?: false)) done++ else fail++
            }
            if (isFinishing || isDestroyed) return@launch
            setBusy(false)
            if (fail == 0) toast(getString(R.string.trash_remove_many_done, done))
            else toast(getString(R.string.trash_remove_many_fail, done, fail))
            selection.reset()
            load()
        }
    }

    private fun askClear() {
        if (busy) return
        if (entries.isEmpty()) {
            toast(getString(R.string.trash_clear_nothing))
            return
        }
        ConfirmDialog.show(
            this, CLEAR_CONFIRM,
            title = getString(R.string.trash_menu_clear),
            message = getString(R.string.trash_clear_confirm, entries.size),
            positive = getString(R.string.trash_menu_clear),
            negative = getString(R.string.common_cancel)
        )
    }

    private fun startRestore() {
        if (busy) return
        val e = rowEntry ?: return
        setBusy(true, getString(R.string.trash_restoring, e.original))
        uiScope.launch {
            val (status, error) = TrashWork.restore(applicationContext, profile, e, sideOf[e] ?: false, replace = false)
            when (status) {
                TrashWork.RESTORED -> {
                    setBusy(false)
                    toast(getString(R.string.trash_restored, e.original))
                    load()
                }
                TrashWork.BUSY -> {
                    setBusy(false)
                    if (!isFinishing && !isDestroyed) ConfirmDialog.show(
                        this@TrashActivity, RESTORE_CONFIRM,
                        title = getString(R.string.ops_conflict_title),
                        message = getString(R.string.trash_restore_conflict, e.name),
                        positive = getString(R.string.ops_replace),
                        negative = getString(R.string.common_cancel)
                    )
                }
                else -> {
                    setBusy(false)
                    toast(getString(R.string.trash_restore_fail, error.ifEmpty { e.name }))
                }
            }
        }
    }

    private fun doRestore(replace: Boolean) {
        if (busy) return
        val e = rowEntry ?: return
        setBusy(true, getString(R.string.trash_restoring, e.original))
        uiScope.launch {
            val (status, error) = TrashWork.restore(applicationContext, profile, e, sideOf[e] ?: false, replace)
            if (status == TrashWork.RESTORED) {
                setBusy(false)
                toast(getString(R.string.trash_restored, e.original))
                load()
            } else {
                setBusy(false)
                toast(getString(R.string.trash_restore_fail, error.ifEmpty { e.name }))
            }
        }
    }

    private fun doRemove() {
        if (busy) return
        val e = rowEntry ?: return
        setBusy(true, getString(R.string.trash_removing, e.original))
        uiScope.launch {
            val ok = TrashWork.remove(applicationContext, profile, e, sideOf[e] ?: false)
            setBusy(false)
            if (ok) load()
            else if (!isFinishing && !isDestroyed) toast(getString(R.string.trash_remove_fail, e.name))
        }
    }

    private fun doClear() {
        if (busy) return
        val total = TrashOps.totalSize(entries)
        val sizeText = BrowserFragment.formatSize(this, total)
        val sides = sides()
        setBusy(true, getString(R.string.trash_clearing))
        uiScope.launch {
            val n = TrashWork.clear(applicationContext, profile, sides)
            if (isFinishing || isDestroyed) return@launch
            toast(getString(R.string.trash_clear_done, n, sizeText))
            load()
        }
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_TITLE = "title"

        const val MODE_SERVER = 0
        const val MODE_DEVICE = 1
        const val MODE_BOTH = 2

        private const val MENU_ID = "trash:menu"
        private const val ROW_ID = "trash:row"
        private const val RESTORE_CONFIRM = "trash:restore_confirm"
        private const val RESTORE_MANY_CONFIRM = "trash:restore_many_confirm"
        private const val REMOVE_CONFIRM = "trash:remove_confirm"
        private const val REMOVE_MANY_CONFIRM = "trash:remove_many_confirm"
        private const val CLEAR_CONFIRM = "trash:clear_confirm"
        private const val WARN_ID = "trash:size_warn"

        /** Открывает окно корзины: [mode] — какая сторона (сервер, устройство или обе). */
        fun start(
            activity: FragmentActivity,
            profile: Profile,
            mode: Int,
            title: String
        ) {
            activity.startActivity(
                Intent(activity, TrashActivity::class.java)
                    .putExtra(EXTRA_ID, profile.id)
                    .putExtra(EXTRA_MODE, mode)
                    .putExtra(EXTRA_TITLE, title)
            )
        }
    }
}
