package org.rxsync.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityTrashBinding
import org.rxsync.app.databinding.ItemTrashBinding
import org.rxsync.data.Access
import org.rxsync.data.AppSettings
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.ops.FileOps
import org.rxsync.ops.OpsDrivers
import org.rxsync.ops.TrashEntry
import org.rxsync.ops.TrashOps
import org.rxsync.ops.TrashRules
import org.rxsync.ops.TrashSite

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
    private var picking = false
    private val picked = HashSet<TrashEntry>()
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
        adapter = TrashAdapter(entries, { picking }, { picked.contains(it) }, { pos -> onRowClick(pos) }, { pos -> onRowLong(pos) })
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
        val days = AppSettings.trashDays(app)
        val now = System.currentTimeMillis()
        val sides = sides()
        uiScope.launch {
            val res = withContext(Dispatchers.IO) {
                val failed = ArrayList<Boolean>()
                val out = ArrayList<Pair<TrashEntry, Boolean>>()
                for (local in sides) {
                    var ops: FileOps? = null
                    try {
                        ops = OpsDrivers.open(app, profile, local)
                        var expired = 0
                        for (root in TrashSite.rootsOf(app, profile, local, ops)) {
                            expired += TrashOps.expire(ops, root, days, now)
                            for (e in TrashOps.list(ops, root)) out.add(e to local)
                        }
                        if (expired > 0) TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_expire, expired))
                    } catch (e: Exception) {
                        failed.add(local)
                    } finally {
                        try {
                            ops?.close()
                        } catch (ignored: Exception) {
                        }
                    }
                }
                out.sortByDescending { TrashRules.dateMillis(it.first.date) ?: 0L }
                out to failed
            }
            if (isFinishing || isDestroyed) return@launch
            entries.clear()
            sideOf.clear()
            for ((e, local) in res.first) {
                entries.add(e)
                sideOf[e] = local
            }
            picking = false
            picked.clear()
            setBusy(false)
            refreshPick()
            val failedSides = res.second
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
        binding.trashPickRestore.isEnabled = v && picked.isNotEmpty()
        binding.trashPickDelete.isEnabled = v && picked.isNotEmpty()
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
        val show = picking && entries.isNotEmpty()
        val v = if (show) View.VISIBLE else View.GONE
        binding.trashPickAll.visibility = v
        binding.trashPickNone.visibility = v
        binding.trashPickActions.visibility = v
        binding.trashPickRestore.text = getString(R.string.trash_restore_picked, picked.size)
        binding.trashPickDelete.text = getString(R.string.trash_remove_picked, picked.size)
        refreshButtons()
        adapter.notifyDataSetChanged()
    }

    private fun onRowClick(pos: Int) {
        if (busy) return
        val e = entries.getOrNull(pos) ?: return
        if (picking) togglePick(e) else askRow(pos)
    }

    private fun onRowLong(pos: Int) {
        if (busy) return
        val e = entries.getOrNull(pos) ?: return
        picking = true
        picked.add(e)
        refreshPick()
    }

    private fun togglePick(e: TrashEntry) {
        if (!picked.remove(e)) picked.add(e)
        // Отметок не осталось — режим отметок выключается.
        if (picked.isEmpty()) picking = false
        refreshPick()
    }

    private fun pickAll() {
        if (busy) return
        picked.clear()
        picked.addAll(entries)
        refreshPick()
    }

    private fun pickNone() {
        if (busy) return
        picked.clear()
        picking = false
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
        val list = picked.toList().map { it to (sideOf[it] ?: false) }
        if (list.isEmpty()) return
        doRestoreMany(list, replace = false)
    }

    private fun askRemovePicked() {
        if (busy || picked.isEmpty()) return
        ConfirmDialog.show(
            this, REMOVE_MANY_CONFIRM,
            title = getString(R.string.ops_delete),
            message = getString(R.string.trash_remove_many_confirm, picked.size),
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
                when (restore(e, local, replace)) {
                    RESTORED -> done++
                    BUSY -> taken.add(e to local)
                    else -> fail++
                }
            }
            if (isFinishing || isDestroyed) return@launch
            setBusy(false)
            picking = false
            picked.clear()
            if (fail == 0) toast(getString(R.string.trash_restore_many_done, done))
            else toast(getString(R.string.trash_restore_many_fail, done, fail))
            if (taken.isNotEmpty() && !replace) busyPending = taken
            load()
        }
    }

    private fun doRemovePicked() {
        if (busy || picked.isEmpty()) return
        val list = picked.toList()
        setBusy(true, getString(R.string.trash_removing, list.first().original))
        uiScope.launch {
            var done = 0
            var fail = 0
            for (e in list) {
                binding.trashStatus.text = getString(R.string.trash_removing, e.original)
                if (act(e) { ops -> TrashOps.remove(ops, e) }) done++ else fail++
            }
            if (isFinishing || isDestroyed) return@launch
            setBusy(false)
            if (fail == 0) toast(getString(R.string.trash_remove_many_done, done))
            else toast(getString(R.string.trash_remove_many_fail, done, fail))
            picking = false
            picked.clear()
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
            when (restore(e, sideOf[e] ?: false, replace = false)) {
                RESTORED -> {
                    setBusy(false)
                    toast(getString(R.string.trash_restored, e.original))
                    load()
                }
                BUSY -> {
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
                    toast(getString(R.string.trash_restore_fail, restoreError.ifEmpty { e.name }))
                }
            }
        }
    }

    private fun doRestore(replace: Boolean) {
        if (busy) return
        val e = rowEntry ?: return
        setBusy(true, getString(R.string.trash_restoring, e.original))
        uiScope.launch {
            if (restore(e, sideOf[e] ?: false, replace) == RESTORED) {
                setBusy(false)
                toast(getString(R.string.trash_restored, e.original))
                load()
            } else {
                setBusy(false)
                toast(getString(R.string.trash_restore_fail, restoreError.ifEmpty { e.name }))
            }
        }
    }

    private fun doRemove() {
        if (busy) return
        val e = rowEntry ?: return
        setBusy(true, getString(R.string.trash_removing, e.original))
        uiScope.launch {
            val ok = act(e) { ops -> TrashOps.remove(ops, e) }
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
            val n = withContext(Dispatchers.IO) {
                var count = 0
                for (local in sides) {
                    var ops: FileOps? = null
                    try {
                        ops = OpsDrivers.open(applicationContext, profile, local)
                        for (root in TrashSite.rootsOf(applicationContext, profile, local, ops)) {
                            count += TrashOps.clear(ops, root)
                        }
                    } catch (e: Exception) {
                    } finally {
                        try {
                            ops?.close()
                        } catch (ignored: Exception) {
                        }
                    }
                }
                count
            }
            if (isFinishing || isDestroyed) return@launch
            toast(getString(R.string.trash_clear_done, n, sizeText))
            load()
        }
    }

    private var restoreError: String = ""

    private suspend fun restore(e: TrashEntry, local: Boolean, replace: Boolean): Int = withContext(Dispatchers.IO) {
        var ops: FileOps? = null
        try {
            ops = OpsDrivers.open(applicationContext, profile, local)
            if (!TrashOps.restore(ops, e, replace)) return@withContext BUSY
            TrashCleanup.log(applicationContext, profile.id, Str.get(R.string.trash_log_restore, e.original))
            RESTORED
        } catch (ex: Exception) {
            restoreError = (ex.message ?: "").trim().ifEmpty { ex.javaClass.simpleName }
            FAILED
        } finally {
            try {
                ops?.close()
            } catch (ignored: Exception) {
            }
        }
    }

    /** Короткое действие в фоне со своим соединением стороны объекта: true — без сбоя. */
    private suspend fun act(e: TrashEntry, block: (FileOps) -> Unit): Boolean = withContext(Dispatchers.IO) {
        var ops: FileOps? = null
        try {
            ops = OpsDrivers.open(applicationContext, profile, sideOf[e] ?: false)
            block(ops)
            true
        } catch (ex: Exception) {
            false
        } finally {
            try {
                ops?.close()
            } catch (ignored: Exception) {
            }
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

        private const val RESTORED = 0
        private const val BUSY = 1
        private const val FAILED = 2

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

internal class TrashAdapter(
    private val items: List<TrashEntry>,
    private val isPicking: () -> Boolean,
    private val isPicked: (TrashEntry) -> Boolean,
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit
) : RecyclerView.Adapter<TrashAdapter.Holder>() {

    class Holder(val b: ItemTrashBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemTrashBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val e = items[position]
        val ctx: Context = holder.itemView.context
        holder.b.trashName.text = e.original
        holder.b.trashDetail.text = ctx.getString(
            R.string.trash_row,
            BrowserFragment.formatSize(ctx, e.size),
            e.date
        )
        val pick = isPicking()
        holder.b.trashCheck.visibility = if (pick) View.VISIBLE else View.GONE
        holder.b.trashCheck.isChecked = pick && isPicked(e)
        holder.itemView.setOnClickListener { onClick(position) }
        holder.itemView.setOnLongClickListener {
            onLongClick(position)
            true
        }
        // Рамка строки — как у карточки профиля: скругление из настройки вида и тень темы.
        ThemePaint.applyShadows(holder.itemView, ctx.resources.displayMetrics.density, true)
    }
}
