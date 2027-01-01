package org.rxsync.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityArchiveViewBinding
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Access
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.sync.ArchiveManifest
import org.rxsync.sync.ArchiveTree
import org.rxsync.sync.FoundArchive
import org.rxsync.sync.RestoreArchive
import org.rxsync.sync.RestoreSessions

/** Окно «Просмотр архива»: дерево файлов по индексу без скачивания, поиск по имени, отметки и
 * выборочное восстановление на устройство или на сервер этого же профиля. */
class ArchiveViewActivity : ThemedActivity(), BrowserHost {

    internal lateinit var profile: Profile
    internal var noProfile = false
    internal var hasServer = false

    /** На сервер этого профиля можно восстановить (не «Rsync (демон)»). */
    internal var canServer = false

    internal lateinit var binding: ActivityArchiveViewBinding
    internal lateinit var state: ArchiveViewState
    internal lateinit var sessions: RestoreSessions

    internal val rows = ArrayList<ArchiveRow>()
    internal var adapter: ArchiveAdapter? = null

    override fun imeInsetEnabled(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityArchiveViewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        state = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory()).get(ArchiveViewState::class.java)
        state.host = this
        ConfirmDialog.listen(this) { id, action, extra -> onConfirm(id, action, extra) }
        ProfileStore.init(this)
        val pid = intent.getStringExtra(EXTRA_PROFILE_ID)
        if (pid != null) {
            profile = ProfileStore.get(pid) ?: run { finish(); return }
        } else {
            profile = Profile(id = RestoreActivity.ANON_ID, name = "", direction = Direction.LOCAL)
            noProfile = true
        }
        hasServer = !noProfile && profile.direction == Direction.TO_SERVER && profile.host.isNotBlank()
        canServer = hasServer && profile.access != Access.RSYNC
        sessions = state.sessions ?: RestoreSessions(applicationContext, profile, hasServer)
            .also { state.sessions = it }

        binding.archiveTitle.text = getString(R.string.archive_title)
        InfoTipUi.attach(
            this,
            listOf(InfoTipUi.Tip(R.id.archive_title, R.string.tip_archive_view_title, R.string.tip_archive_view_text))
        )
        binding.archiveSubtitle.text = if (noProfile) archiveName() else Links.title(profile)
        // Пароль не восстанавливается из сохранённого состояния экрана.
        binding.archivePassword.isSaveEnabled = false

        adapter = ArchiveAdapter(
            this,
            { state.found?.local == false },
            { !noProfile && profile.network == org.rxsync.data.Network.INTERNET },
            rows
        ) { state.picking }
        binding.archiveList.adapter = adapter
        binding.archiveList.setOnItemClickListener { _, _, position, _ ->
            rows.getOrNull(position)?.let { onRowClick(it) }
        }
        binding.archiveList.setOnItemLongClickListener { _, _, position, _ ->
            val r = rows.getOrNull(position) ?: return@setOnItemLongClickListener false
            onRowLong(r)
        }

        binding.archiveOpen.setOnClickListener { openWithPassword() }
        binding.archiveOpsMenu.setOnClickListener { showMenu() }
        binding.archiveSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty().trim()
                if (q == state.query) return
                state.query = q
                renderAll()
            }
        })
        binding.archivePickAll.setOnClickListener { markAll() }
        binding.archivePickNone.setOnClickListener { markNone() }
        binding.archiveRestoreDevice.setOnClickListener { askDevice() }
        binding.archiveRestoreServer.setOnClickListener { askServer() }
        binding.archiveStop.setOnClickListener { stopRestore() }
        binding.archiveClose.setOnClickListener { finish() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    state.running -> confirmStopRestore()
                    state.query.isNotEmpty() -> binding.archiveSearch.setText("")
                    state.path.isNotEmpty() -> goUp()
                    state.picking -> markNone()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
        if (state.found == null) loadIndex(false) else renderAll()
    }

    override fun onResume() {
        super.onResume()
        val what = state.pendingPick
        if (what == ArchiveViewState.PICK_NONE) return
        state.pendingPick = ArchiveViewState.PICK_NONE
        if (hasStorage() && what == ArchiveViewState.PICK_DEVICE) openDest(true, savedDevice() ?: defaultDevice())
    }

    override fun onDestroy() {
        super.onDestroy()
        if (state.host === this) state.host = null
        // Незавершённое чтение индекса не должно дописывать результат в пересозданный экран.
        state.seq++
        if (isChangingConfigurations) return
        // Экран закрылся не по «Назад»: восстановление останавливаем явно.
        if (state.running) stopRestore()
        sessions.closeAll()
        state.sessions = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE) return
        val what = state.pendingPick
        state.pendingPick = ArchiveViewState.PICK_NONE
        if (grantResults.isEmpty() || grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, getString(R.string.restore_need_storage), Toast.LENGTH_LONG).show()
            return
        }
        if (what == ArchiveViewState.PICK_DEVICE) openDest(true, savedDevice() ?: defaultDevice())
    }

    override fun onBrowserPick(id: String, path: String) {
        if (id != ID_BROWSER_DEST) return
        val local = state.browserDestLocal
        saveDest(local, path)
        if (local) startRestore(true, null, File(path)) else startRestore(false, path, null)
    }

    override fun onBrowserSwitch(id: String, path: String) {
        if (id != ID_BROWSER_DEST) return
        val toLocal = !state.browserDestLocal
        openDest(toLocal, path.ifBlank { if (toLocal) defaultDevice() else "/" })
    }

    override fun onBrowserClosed(id: String) {}

    override fun onBrowserFingerprint(id: String, fingerprint: String) {}

    internal fun onConfirm(id: String, action: String, extra: String?) {
        if (id == CONFIRM_STORAGE) {
            if (action == ConfirmDialog.ACTION_POSITIVE) {
                StoragePrompt.openAllFiles(this)
            } else {
                state.pendingPick = ArchiveViewState.PICK_NONE
                Toast.makeText(this, getString(R.string.restore_need_storage), Toast.LENGTH_LONG).show()
            }
            return
        }
        if (id == CONFIRM_STOP_RESTORE && action == ConfirmDialog.ACTION_POSITIVE) {
            stopRestore()
            return
        }
        if (id == MENU_ID && action == ConfirmDialog.ACTION_SELECT) {
            if ((extra?.toIntOrNull() ?: -1) == 0) loadIndex(true)
        }
    }

    /** Меню «⋮»: пока только «Обновить» (перечитать индекс архива). */
    private fun showMenu() {
        if (state.running) return
        ListDialog.show(this, MENU_ID, title = getString(R.string.ops_menu_title), items = listOf(getString(R.string.ops_refresh)))
    }

    private fun archiveName(): String =
        intent.getStringExtra(EXTRA_ARCHIVE_DIR).orEmpty().trimEnd('/').substringAfterLast('/')
            .removeSuffix("-Encrypted").ifEmpty { getString(R.string.archive_title) }

    /** Читает индекс архива. [keepKey] — обновление: прежний ключ остаётся, отметки сохраняются. */
    internal fun loadIndex(keepKey: Boolean) {
        val dir = intent.getStringExtra(EXTRA_ARCHIVE_DIR).orEmpty().trimEnd('/')
        val local = intent.getBooleanExtra(EXTRA_LOCAL, true)
        state.loading = true
        state.status = getString(R.string.archive_open_index)
        state.finishStatus = null
        renderAll()
        if (dir.isEmpty()) {
            state.loading = false
            state.status = getString(R.string.archive_no_index_plain)
            renderAll()
            return
        }
        val prev = if (keepKey) state.found else null
        val prevKey = prev?.dataKey
        val prompt = HostKeyPromptUi.create()
        val log = { _: String -> }
        val pid = if (noProfile) RestoreActivity.ANON_ID else profile.id
        val gen = ++state.seq
        uiScope.launch {
            var err: String? = null
            var got: FoundArchive? = null
            try {
                withContext(Dispatchers.IO) {
                    val s = sessions.forSide(local, prompt, log)
                    val idx = s.readIndex(dir)
                    if (idx != null) {
                        // Ключ уже в памяти (архив открыт паролем) — новый индекс читается им.
                        val text = if (prevKey != null) TransitCrypto.openIndex(idx.bytes, prevKey) else null
                        val m = if (text != null) ArchiveManifest.fromJson(text) else null
                        if (m != null) {
                            val f = FoundArchive(local, dir, idx)
                            f.manifest = m
                            f.dataKey = prevKey
                            got = f
                        } else {
                            got = RestoreArchive.makeFound(applicationContext, pid, local, dir, idx)
                        }
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            if (isFinishing || gen != state.seq) return@launch
            state.loading = false
            val f = got
            if (f == null) {
                state.status = if (err != null) getString(R.string.archive_no_index, err)
                else getString(R.string.archive_no_index_plain)
                renderAll()
                return@launch
            }
            if (prev != null && prev !== f && prev.dataKey === prevKey) prev.dataKey = null
            if (f.manifest != null && f.dataKey != null) {
                state.status = ""
                onOpened(f)
            } else {
                // Индекс есть, но ключа этого устройства к нему нет: нужен пароль архива.
                state.found = f
                state.status = getString(R.string.restore_key_needed)
            }
            renderAll()
        }
    }

    internal fun onOpened(f: FoundArchive) {
        val entries = f.manifest?.entries ?: emptyList()
        state.found = f
        state.tree = ArchiveTree.build(entries)
        state.status = ""
        // Пути, которых больше нет в индексе, из отметок убираются.
        if (state.selected.isNotEmpty()) {
            val have = entries.map { it.path }.toSet()
            state.selected.retainAll(have)
            if (state.selected.isEmpty()) state.picking = false
        }
        // Текущей папки может уже не быть — тогда корень архива.
        if (state.path.isNotEmpty() && ArchiveTree.find(state.tree!!, state.path) == null) state.path = ""
    }

    internal fun openWithPassword() {
        val f = state.found ?: return
        val pwd = binding.archivePassword.text.toString()
        if (pwd.isEmpty()) {
            Toast.makeText(this, getString(R.string.restore_enter_pass), Toast.LENGTH_SHORT).show()
            return
        }
        if (!binding.archiveOpen.isEnabled) return
        binding.archiveOpen.isEnabled = false
        state.status = getString(R.string.restore_opening)
        renderAll()
        val chars = pwd.toCharArray()
        uiScope.launch {
            val res = withContext(Dispatchers.IO) { RestoreArchive.openWithPassword(f.index.bytes, chars) }
            if (isFinishing) {
                (res as? RestoreArchive.OpenResult.Opened)?.key?.let { TransitCrypto.wipe(it) }
                return@launch
            }
            when (res) {
                is RestoreArchive.OpenResult.Failed -> {
                    state.status = res.message
                    renderAll()
                }
                is RestoreArchive.OpenResult.Opened -> {
                    f.manifest = res.manifest
                    f.dataKey = res.key
                    binding.archivePassword.setText("")
                    onOpened(f)
                    renderAll()
                }
            }
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_ARCHIVE_DIR = "archive_dir"
        const val EXTRA_LOCAL = "local"
        const val ID_BROWSER_DEST = "archive:dst"
        internal const val CONFIRM_STORAGE = "archive:storage"
        internal const val CONFIRM_STOP_RESTORE = "archive:stop"
        internal const val MENU_ID = "archive:menu"
        internal const val REQ_STORAGE = 3

        /** Открывает окно просмотра архива. [profileId] = null — архив без профиля (только пароль). */
        fun open(ctx: Context, profileId: String?, local: Boolean, archiveDir: String) {
            val i = Intent(ctx, ArchiveViewActivity::class.java)
            if (profileId != null) i.putExtra(EXTRA_PROFILE_ID, profileId)
            i.putExtra(EXTRA_ARCHIVE_DIR, archiveDir)
            i.putExtra(EXTRA_LOCAL, local)
            ctx.startActivity(i)
        }
    }
}
