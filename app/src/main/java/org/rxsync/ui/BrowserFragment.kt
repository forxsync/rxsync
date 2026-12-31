package org.rxsync.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.edit
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import org.rxsync.app.R
import org.rxsync.app.databinding.DialogBrowserBinding
import org.rxsync.data.Profile
import org.rxsync.ops.OpsNames

/** Окно выбора папки: на устройстве или на сервере по FTP/FTPS/SFTP. */
object BrowserDialog {

    internal const val KIND_PARENT = 0
    internal const val KIND_NEW_DIR = 1
    internal const val KIND_DIR = 2
    internal const val KIND_FILE = 3

    internal class Row(
        val kind: Int,
        val name: String,
        val size: Long,
        var text: CharSequence = "",
        var checked: Boolean = false
    )

    internal fun tagOf(id: String): String = "rx_browser_$id"

    /** Открывает окно обзора. Экран должен реализовать [BrowserHost]; ответ придёт с тем же [id],
     * что указан здесь. */
    fun show(
        activity: Activity,
        id: String,
        profile: Profile,
        local: Boolean,
        title: String,
        startPath: String,
        switchLabel: String?,
        otherPath: String?,
        otherMissingMessage: String,
        serverRoot: String = "/",
        archiveView: Boolean = false
    ) {
        val act = activity as? FragmentActivity ?: return
        val vm = ViewModelProvider(act, ViewModelProvider.NewInstanceFactory())
            .get(BrowserWindows::class.java)
        // Прежнее окно с тем же номером (осталось после поворота или не успело закрыться) — убираем.
        vm.windows.remove(id)?.close()
        vm.windows[id] = BrowserWindow(
            id, profile, local, title, switchLabel, otherPath, otherMissingMessage, serverRoot, startPath, archiveView
        )
        BrowserFragment.newInstance(id).show(act.supportFragmentManager, tagOf(id))
    }
}

/** Окно обзора папок (см. [BrowserDialog]). Состояние берёт из [BrowserWindow] по номеру окна: при
 * повороте экрана окно создаётся заново и показывает ту же папку. */
class BrowserFragment : DialogFragment() {

    internal var binding: DialogBrowserBinding? = null
    internal var adapter: BrowserAdapter? = null
    internal var prefs: SharedPreferences? = null
    internal val rows = ArrayList<BrowserDialog.Row>()
    internal var win: BrowserWindow? = null
    internal lateinit var host: BrowserHost

    private var viewGone = false

    internal val windowId: String get() = arguments?.getString(ARG_ID) ?: ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        host = requireActivity() as BrowserHost
        win = ViewModelProvider(requireActivity(), ViewModelProvider.NewInstanceFactory())
            .get(BrowserWindows::class.java).windows[windowId]
        // Ответы окон, которые открывает само окно обзора: «Новая папка», меню действий,
        // подтверждение удаления и переименование.
        ConfirmDialog.listen(parentFragmentManager, this, BROWSER_RESULT) { id, action, extra ->
            when (id) {
                CONFIRM_NEW_FOLDER -> newFolder(action, extra)
                BrowserOpsUi.MENU_ID -> if (action == ConfirmDialog.ACTION_SELECT) {
                    BrowserOpsUi.menuChosen(this, extra?.toIntOrNull() ?: -1)
                }
                BrowserOpsUi.DELETE_ID -> when (action) {
                    ConfirmDialog.ACTION_POSITIVE -> BrowserOpsUi.trashConfirmed(this)
                    ConfirmDialog.ACTION_NEUTRAL -> BrowserOpsUi.deleteForever(this)
                }
                BrowserOpsUi.DELETE_WARN_ID -> if (action == ConfirmDialog.ACTION_POSITIVE) {
                    BrowserOpsUi.warnConfirmed(this, extra)
                }
                BrowserOpsUi.DELETE_FAIL_ID -> if (action == ConfirmDialog.ACTION_POSITIVE) {
                    BrowserOpsUi.deleteFailedNow(this)
                }
                BrowserOpsUi.TRASH_WARN_ID -> if (action == ConfirmDialog.ACTION_POSITIVE) {
                    BrowserOpsUi.openTrashClear(this)
                }
                BrowserOpsUi.RENAME_ID -> if (action == ConfirmDialog.ACTION_POSITIVE) {
                    BrowserOpsUi.renameEntered(this, extra.orEmpty().trim())
                }
                BrowserOpsUi.SHARE_ID -> if (action == ConfirmDialog.ACTION_POSITIVE) {
                    BrowserOpsUi.shareEntered(this, extra.orEmpty())
                }
            }
        }
    }

    private fun newFolder(action: String, extra: String?) {
        if (action != ConfirmDialog.ACTION_POSITIVE) return
        val name = extra.orEmpty().trim()
        if (!OpsNames.valid(name)) {
            // Недопустимое имя папки (пустое, «.», «..», с косой чертой) — спрашиваем заново.
            activity?.let { Toast.makeText(it, it.getString(R.string.browser_invalid_name), Toast.LENGTH_SHORT).show() }
            BrowserFolderOps.createFolder(this)
            return
        }
        BrowserFolderOps.doCreateFolder(this, name)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val act = requireActivity()
        val w = win ?: return Dialog(act)
        prefs = act.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val b = DialogBrowserBinding.inflate(layoutInflater)
        binding = b

        fillDialog(act as FragmentActivity, b, w)

        val dlg = ThemedDialog.Builder(act)
            .setView(b.root)
            .setCancelable(true)
            .create()
        return dlg
    }

    override fun onStart() {
        super.onStart()
        val w = win
        if (w == null) {
            dismissAllowingStateLoss()
            return
        }
        w.onUi = { refreshUi() }
        refreshUi()
        if (!w.started) {
            w.started = true
            BrowserLoader.startPath(this)
            // Просроченное в корзине этой стороны убирается при открытии обзора (без фоновой службы).
            activity?.applicationContext?.let { TrashCleanup.expireSide(it, w.profile, w.local) }
        }
    }

    override fun onDestroyView() {
        viewGone = true
        win?.onUi = null
        binding = null
        adapter = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        val act = activity
        val keep = act != null && act.isChangingConfigurations && !act.isFinishing
        if (!keep) {
            val id = windowId
            val w = win
            win = null
            w?.close()
            // Окно закрыто не поворотом: убираем его состояние и сообщаем экрану.
            // Если с тем же номером уже открыто новое окно (переключение стороны),
            // его не трогаем и закрытием не считаем.
            val vm = (act as? FragmentActivity)?.let {
                ViewModelProvider(it, ViewModelProvider.NewInstanceFactory()).get(BrowserWindows::class.java)
            }
            if (vm != null && vm.windows[id] === w) {
                vm.windows.remove(id)
                host.onBrowserClosed(id)
            }
        }
        super.onDestroy()
    }

    internal fun refreshUi() {
        val b = binding ?: return
        val w = win ?: return
        b.browserPath.text = w.pathText
        b.browserStatus.text = w.statusText
        w.pendingToast?.let { msg ->
            w.pendingToast = null
            activity?.let { Toast.makeText(it, msg, Toast.LENGTH_LONG).show() }
        }
        if (w.reload) {
            w.reload = false
            BrowserLoader.load(this, w.pathText)
        }
        BrowserPickUi.refresh(this)
        renderRows()
        w.opsResult?.let { sum ->
            w.opsResult = null
            BrowserOpsResult.show(this, sum, w.opsKind == BrowserOpsRun.KIND_TRASH)
        }
        w.trashFail?.let { list ->
            w.trashFail = null
            BrowserOpsUi.askDeleteFailed(this, list)
        }
        if (w.trashWarn > 0L) {
            val size = w.trashWarn
            w.trashWarn = 0L
            BrowserOpsUi.warnTrashSize(this, size)
        }
    }

    companion object {
        private const val ARG_ID = "id"
        internal const val CONFIRM_NO_FOLDER = "browser:no_folder"
        internal const val CONFIRM_NEW_FOLDER = "browser:new_folder"

        /** Ключ ответа окон, которые открывает само окно обзора. У экрана на общий ключ один
         * слушатель, поэтому у окон обзора он свой. */
        internal const val BROWSER_RESULT = "rx_confirm_browser"
        private const val PREFS_NAME = "rxsync_browser"
        internal const val PREF_SHOW_FILES = "show_files"
        internal const val PREF_HIDE_HIDDEN = "hide_hidden"

        fun newInstance(id: String): BrowserFragment = BrowserFragment().apply {
            arguments = Bundle().apply { putString(ARG_ID, id) }
        }

        fun formatSize(ctx: Context, bytes: Long): String = when {
            bytes >= 1L shl 30 -> ctx.getString(R.string.size_gb, bytes / (1024.0 * 1024 * 1024))
            bytes >= 1L shl 20 -> ctx.getString(R.string.size_mb, bytes / (1024.0 * 1024))
            bytes >= 1024 -> ctx.getString(R.string.size_kb, bytes / 1024.0)
            else -> ctx.getString(R.string.size_bytes, bytes)
        }
    }
}
