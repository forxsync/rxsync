package org.rxsync.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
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
    private var clearOnOpen = false
    private lateinit var adapter: TrashAdapter
    private val entries = ArrayList<TrashEntry>()
    private val sideOf = HashMap<TrashEntry, Boolean>()
    private var rowEntry: TrashEntry? = null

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
        clearOnOpen = intent.getBooleanExtra(EXTRA_CLEAR, false)
        ConfirmDialog.listen(this) { cid, action, extra -> onConfirm(cid, action, extra) }

        binding.trashTitle.text = getString(R.string.trash_title)
        binding.trashSubtitle.text = intent.getStringExtra(EXTRA_TITLE) ?: profile.name
        adapter = TrashAdapter(entries) { pos -> askRow(pos) }
        binding.trashList.layoutManager = LinearLayoutManager(this)
        binding.trashList.adapter = adapter
        binding.trashClear.setOnClickListener { askClear() }
        binding.trashClose.setOnClickListener { finish() }
        load()
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun load() {
        binding.trashStatus.text = getString(R.string.browser_loading)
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
            adapter.notifyDataSetChanged()
            val failedSides = res.second
            if (failedSides.isNotEmpty() && entries.isEmpty()) {
                binding.trashStatus.text = getString(R.string.browser_error, getString(R.string.browser_ftp_error))
                binding.trashClear.isEnabled = false
            } else if (entries.isEmpty()) {
                binding.trashStatus.text = getString(R.string.trash_empty)
                binding.trashClear.isEnabled = false
            } else {
                val size = getString(
                    R.string.trash_size, entries.size,
                    BrowserFragment.formatSize(this@TrashActivity, TrashOps.totalSize(entries))
                )
                binding.trashStatus.text = if (failedSides.isEmpty()) size else {
                    val names = failedSides.joinToString(", ") {
                        getString(if (it) R.string.main_switch_device else R.string.main_switch_server)
                    }
                    getString(R.string.trash_partial, size, names)
                }
                binding.trashClear.isEnabled = true
            }
            if (clearOnOpen) {
                clearOnOpen = false
                if (entries.isNotEmpty()) askClear()
            }
        }
    }

    private fun askRow(pos: Int) {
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
            ROW_ID -> if (action == ConfirmDialog.ACTION_SELECT) {
                when (extra) {
                    "0" -> startRestore()
                    "1" -> askRemove()
                }
            }
            RESTORE_CONFIRM -> if (action == ConfirmDialog.ACTION_POSITIVE) doRestore(replace = true)
            REMOVE_CONFIRM -> if (action == ConfirmDialog.ACTION_POSITIVE) doRemove()
            CLEAR_CONFIRM -> if (action == ConfirmDialog.ACTION_POSITIVE) doClear()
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

    private fun askClear() {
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
        val e = rowEntry ?: return
        uiScope.launch {
            when (restore(e, replace = false)) {
                RESTORED -> {
                    toast(getString(R.string.trash_restored, e.original))
                    load()
                }
                BUSY -> if (!isFinishing && !isDestroyed) ConfirmDialog.show(
                    this@TrashActivity, RESTORE_CONFIRM,
                    title = getString(R.string.ops_conflict_title),
                    message = getString(R.string.trash_restore_conflict, e.name),
                    positive = getString(R.string.ops_replace),
                    negative = getString(R.string.common_cancel)
                )
                else -> toast(getString(R.string.trash_restore_fail, restoreError.ifEmpty { e.name }))
            }
        }
    }

    private fun doRestore(replace: Boolean) {
        val e = rowEntry ?: return
        uiScope.launch {
            if (restore(e, replace) == RESTORED) {
                toast(getString(R.string.trash_restored, e.original))
                load()
            } else {
                toast(getString(R.string.trash_restore_fail, restoreError.ifEmpty { e.name }))
            }
        }
    }

    private fun doRemove() {
        val e = rowEntry ?: return
        uiScope.launch {
            if (act(e) { ops -> TrashOps.remove(ops, e) }) load()
            else if (!isFinishing && !isDestroyed) toast(getString(R.string.trash_remove_fail, e.name))
        }
    }

    private fun doClear() {
        val total = TrashOps.totalSize(entries)
        val sizeText = BrowserFragment.formatSize(this, total)
        val sides = sides()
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

    private suspend fun restore(e: TrashEntry, replace: Boolean): Int = withContext(Dispatchers.IO) {
        var ops: FileOps? = null
        try {
            ops = OpsDrivers.open(applicationContext, profile, sideOf[e] ?: false)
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
        private const val EXTRA_CLEAR = "clear"

        const val MODE_SERVER = 0
        const val MODE_DEVICE = 1
        const val MODE_BOTH = 2

        private const val ROW_ID = "trash:row"
        private const val RESTORE_CONFIRM = "trash:restore_confirm"
        private const val REMOVE_CONFIRM = "trash:remove_confirm"
        private const val CLEAR_CONFIRM = "trash:clear_confirm"

        private const val RESTORED = 0
        private const val BUSY = 1
        private const val FAILED = 2

        /** Открывает окно корзины: [mode] — какая сторона (сервер, устройство или обе). */
        fun start(
            activity: FragmentActivity,
            profile: Profile,
            mode: Int,
            title: String,
            clear: Boolean = false
        ) {
            activity.startActivity(
                Intent(activity, TrashActivity::class.java)
                    .putExtra(EXTRA_ID, profile.id)
                    .putExtra(EXTRA_MODE, mode)
                    .putExtra(EXTRA_TITLE, title)
                    .putExtra(EXTRA_CLEAR, clear)
            )
        }
    }
}

internal class TrashAdapter(
    private val items: List<TrashEntry>,
    private val onClick: (Int) -> Unit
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
        holder.itemView.setOnClickListener { onClick(position) }
    }
}
