package org.rxsync.ui

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityRestoreBinding
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.SshPaths
import org.rxsync.sync.ArchiveManifest
import org.rxsync.sync.FoundArchive
import org.rxsync.sync.RestoreArchive
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RestoreSessions
import org.rxsync.util.Storage
import org.rxsync.util.appScope
import androidx.core.content.edit

/**
 * Восстановление шифрованного архива профиля (меню профиля → «Восстановить из архива…»).
 *
 * Экран проходит шаги по порядку: поиск архивов профиля (`<назначение>/<имя>-Encrypted`)
 * → выбор архива (или ручной путь: назначение профиля, папка на устройстве или на сервере)
 * → ключ (с устройства, иначе пароль) → сводка → папка назначения (устройство или сервер)
 * → восстановление с прогрессом и остановкой.
 */
class RestoreActivity : ThemedActivity() {

    private lateinit var profile: Profile

    /** У профиля есть сервер (архив/папка могут быть на нём). */
    private var hasServer = false

    /** Экран открыт из «Настроек» без профиля — только папка на устройстве. */
    private var noProfile = false

    private lateinit var binding: ActivityRestoreBinding

    /** Состояние экрана: найденное, выбор, папка назначения, ход работы, журнал. */
    private lateinit var state: RestoreState

    /** Сессии доступа к архиву и серверу профиля (закрываются вместе с экраном). */
    private lateinit var sessions: RestoreSessions

    /** Знаки вращающейся метки хода восстановления. */
    private val spinFrames = arrayOf("|", "/", "—", "\\")
    /** Последний подрезанный для показа текст имени и ширина, под которую он считался. */
    private var fittedName = ""
    private var fittedText = ""
    private var fittedFor = -1f
    /** Вращение метки хода: одна задача на запуск восстановления. */
    private var spinJob: Job? = null

    /** Экран с полями ввода: при открытой клавиатуре содержимое поднимается над ней. */
    override fun imeInsetEnabled(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRestoreBinding.inflate(layoutInflater)
        setContentView(binding.root)
        state = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory()).get(RestoreState::class.java)
        ProfileStore.init(this)

        // Без профиля (из «Настроек» → «Восстановление зашифрованных данных» → папка на
        // устройстве): только устройство, ключ — из пароля архива.
        val id = intent.getStringExtra(EXTRA_PROFILE_ID)
        if (id != null) {
            profile = ProfileStore.get(id) ?: run { finish(); return }
            noProfile = false
        } else {
            profile = Profile(id = ANON_ID, name = "", direction = Direction.LOCAL)
            noProfile = true
        }
        hasServer = !noProfile && profile.direction == Direction.TO_SERVER && profile.host.isNotBlank()
        sessions = RestoreSessions(this, profile, hasServer)


        binding.restoreProfile.text =
            if (noProfile) getString(R.string.settings_restore_local) else Links.title(profile)
        // Пароль не восстанавливается из сохранённого состояния экрана.
        binding.restorePassword.isSaveEnabled = false

        loadDest()
        refreshDest()
        refreshSourceDefault()

        binding.restoreOpen.setOnClickListener { openWithPassword() }
        binding.restoreDestPick.setOnClickListener { pickDest() }
        binding.restoreSourcePick.setOnClickListener { pickSource() }
        binding.restoreStart.setOnClickListener { startRestore() }
        binding.restoreStop.setOnClickListener { stopRestore() }
        binding.restoreClose.setOnClickListener { finish() }

        showKeyBlock(false)
        binding.restoreSummary.visibility = View.GONE
        showSource(false, null)
        // Из «Настроек» можно прийти сразу с папкой (или с папкой профиля): тогда ищем в ней.
        val extraDir = intent.getStringExtra(EXTRA_DIR)
        val extraLocal = intent.getBooleanExtra(EXTRA_LOCAL, true)
        if (!extraDir.isNullOrBlank()) {
            if (!extraLocal && !hasServer) {
                startScan()
            } else if (extraLocal && !ensureStorage(RestoreState.PICK_SOURCE)) {
                // Разрешение спросим — поиск пойдёт после ответа (см. onRequestPermissionsResult).
                state.pendingExtraDir = extraDir
            } else {
                scanFolder(extraLocal, extraDir)
            }
        } else {
            startScan()
        }

        // «Назад»: во время восстановления — вопрос с подтверждением, иначе обычный выход.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (state.running) {
                    confirmStopRestore()
                    return
                }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })
    }

    /** Возврат с экрана разрешений: доступ появился — продолжаем отложенный выбор папки. */
    override fun onResume() {
        super.onResume()
        val what = state.pendingPick
        if (what == RestoreState.PICK_NONE) return
        state.pendingPick = RestoreState.PICK_NONE
        if (hasStorage()) continuePick(what)
    }

    override fun onDestroy() {
        super.onDestroy()
        // Незавершённый поиск не должен дописывать результат в закрытый экран.
        state.scanSeq++
        // Экран закрылся не по «Назад» (например, из списка последних): восстановление
        // останавливаем явно — в журнале будет «Остановлено пользователем», а не обрыв.
        if (state.running) stopRestore()
        sessions.closeAll()
    }

    /** Архив профиля по умолчанию: на устройстве, если назначение не на сервере. */
    private fun archiveSideLocal(): Boolean = RestoreRules.archiveSideLocal(profile.direction)

    // ---------- шаг 1: поиск архивов профиля ----------

    private fun startScan() {
        val cands = RestoreRunner.candidates(profile)
        if (cands.isEmpty()) {
            showNotFound(getString(R.string.restore_not_found))
            return
        }
        state.scanning = true
        binding.restoreScanStatus.text = getString(R.string.restore_scanning)
        val prompt = HostKeyPromptUi.create(this)
        val log = { line: String -> appendLog(line) }
        val gen = ++state.scanSeq
        uiScope.launch {
            val newly = ArrayList<FoundArchive>()
            var err: String? = null
            try {
                withContext(Dispatchers.IO) {
                    for (c in cands) {
                        val s = sessions.forSide(c.local, prompt, log)
                        val idx = s.readIndex(c.archiveDir) ?: continue
                        newly.add(RestoreArchive.makeFound(this@RestoreActivity, profile.id, c.local, c.archiveDir, idx))
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            if (isFinishing || gen != state.scanSeq) {
                state.wipe(newly)
                return@launch
            }
            state.scanning = false
            state.wipe(state.autoFound)
            state.autoFound.clear()
            state.autoFound.addAll(newly)
            state.found.clear()
            state.found.addAll(newly)
            if (err != null) {
                showNotFound(getString(R.string.restore_err_scan, err))
                binding.restoreStatus.text = ""
            } else if (state.found.isEmpty()) {
                showNotFound(getString(R.string.restore_not_found))
            } else {
                binding.restoreScanStatus.text = if (state.found.size == 1) getString(R.string.restore_found_one) else getString(R.string.restore_found_many, state.found.size)
                showSource(true, getString(R.string.restore_pick_other))
                scanningDone()
            }
        }
    }

    /**
     * Архивы в выбранной вручную папке (на устройстве или на сервере). Найденное
     * автопоиском не теряется: если в этой папке архивов нет — возвращается прежний список.
     */
    private fun scanFolder(local: Boolean, folder: String) {
        if (state.scanning || state.running) return
        val f = folder.trim()
        if (f.isEmpty()) return
        resetSelection()
        binding.restoreArchives.removeAllViews()
        setSourceFolder(local, f)
        state.scanning = true
        showSource(false, null)
        binding.restoreScanStatus.text = getString(R.string.restore_scanning_in, f)
        binding.restoreStatus.text = ""
        val prompt = HostKeyPromptUi.create(this)
        val log = { line: String -> appendLog(line) }
        val gen = ++state.scanSeq
        uiScope.launch {
            val newly = ArrayList<FoundArchive>()
            var err: String? = null
            try {
                withContext(Dispatchers.IO) {
                    val s = sessions.forSide(local, prompt, log)
                    for ((dir, idx) in RestoreArchive.archivesIn(s, f)) {
                        newly.add(RestoreArchive.makeFound(this@RestoreActivity, profile.id, local, dir, idx))
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            if (isFinishing || gen != state.scanSeq) {
                state.wipe(newly)
                return@launch
            }
            state.scanning = false
            if (err != null || newly.isEmpty()) {
                val msg = if (err != null) getString(R.string.restore_err_open_folder, err)
                else getString(R.string.restore_no_archives_in, f)
                state.wipe(newly)
                // Прежний список (найденный автоматически) возвращаем на место.
                state.found.clear()
                state.found.addAll(state.autoFound)
                state.selected = null
                showKeyBlock(false)
                binding.restoreSummary.visibility = View.GONE
                // Список снова прежний — и папка в блоке «Откуда восстановить» тоже.
                refreshSourceDefault()
                buildArchiveRows()
                binding.restoreScanStatus.text = msg
                showSource(true, if (state.found.isEmpty()) null else getString(R.string.restore_pick_other))
                updateStart()
                return@launch
            }
            state.found.clear()
            state.found.addAll(newly)
            binding.restoreScanStatus.text = if (state.found.size == 1) getString(R.string.restore_found_one) else getString(R.string.restore_found_many, state.found.size)
            showSource(true, getString(R.string.restore_pick_other))
            scanningDone()
        }
    }

    private fun scanningDone() {
        state.selected = null
        showKeyBlock(false)
        binding.restoreSummary.visibility = View.GONE
        updateStart()
        buildArchiveRows()
        if (state.found.size == 1) select(0)
    }

    /** Автопоиск ничего не нашёл: подсказка и ручной выбор («Откуда восстановить»). */
    private fun showNotFound(text: String) {
        resetSelection()
        state.wipe(state.found)
        state.found.clear()
        binding.restoreArchives.removeAllViews()
        binding.restoreScanStatus.text = text
        showSource(true, null)
        updateStart()
    }

    /** Блок «Откуда восстановить»: заголовок, ссылка на назначение профиля и кнопка «Выбрать папку…». */
    private fun showSource(show: Boolean, hint: String?) {
        val v = if (show) View.VISIBLE else View.GONE
        binding.restoreSourceTitle.visibility = v
        binding.restoreSourcePick.visibility = v
        binding.restoreSourceDefault.visibility = if (show && state.sourceFolder != null) View.VISIBLE else View.GONE
        val hv = if (show && !hint.isNullOrEmpty()) View.VISIBLE else View.GONE
        binding.restoreSourceHint.visibility = hv
        if (hint != null) binding.restoreSourceHint.text = hint
    }

    /** Папка, по которой показан список: назначение профиля (просто текст, не ссылка). */
    private fun refreshSourceDefault() {
        setSourceFolder(archiveSideLocal(), profile.destination.trim())
    }

    /** Папка, из которой взят текущий список архивов (назначение профиля или выбранная вручную). */
    private fun setSourceFolder(local: Boolean, folder: String) {
        state.sourceLocal = local
        state.sourceFolder = folder.ifEmpty { null }
        val f = state.sourceFolder
        binding.restoreSourceDefault.text = when {
            f == null -> ""
            local -> f
            else -> getString(R.string.restore_server_prefix, f)
        }
    }

    /** С какой папки начинать ручной обзор: всегда с назначения профиля. */
    private fun sourceStartLocal(): String =
        RestoreRules.sourceStartLocal(archiveSideLocal(), profile.destination, Storage.startDir(this))

    private fun sourceStartServer(): String =
        RestoreRules.sourceStartServer(archiveSideLocal(), profile.destination)

    private fun buildArchiveRows() {
        binding.restoreArchives.removeAllViews()
        val pal = AppTheme.palette()
        val density = resources.displayMetrics.density
        for ((i, f) in state.found.withIndex()) {
            val row = TextView(this)
            val mark = if (f === state.selected) "●" else "○"
            val info = f.manifest?.let { m ->
                " · ${Fmt.files(this, m.entries.size)} · ${Fmt.bytes(this, m.entries.sumOf { it.size })}"
            } ?: (" · " + getString(R.string.restore_need_pass))
            val where = if (f.local) "" else " " + getString(R.string.restore_where_server)
            row.text = getString(R.string.restore_item_row, mark, f.name, info, where, f.archiveDir)
            row.textSize = 14f
            row.setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
            row.setTextColor(if (f === state.selected) pal.accent else pal.textPrimary)
            row.setOnClickListener {
                if (!state.running) select(i)
            }
            binding.restoreArchives.addView(row)
        }
    }

    private fun select(i: Int) {
        if (i !in state.found.indices) return
        state.selected = state.found[i]
        buildArchiveRows()
        val f = state.found[i]
        val m = f.manifest
        val key = f.dataKey
        if (m != null && key != null) {
            showKeyBlock(false)
            showSummary(m, f.index.time)
            binding.restoreStatus.text = ""
        } else {
            showKeyBlock(true)
            binding.restoreSummary.visibility = View.VISIBLE
            binding.restoreSummary.text = getString(R.string.restore_key_needed)
            binding.restorePassword.setText("")
        }
        updateStart()
    }

    /** Снимает выбор (ключи найденных архивов остаются, пока список не заменён). */
    private fun resetSelection() {
        state.selected = null
        showKeyBlock(false)
        binding.restoreSummary.visibility = View.GONE
        binding.restoreStart.isEnabled = false
    }

    /** Блок пароля: подпись, поле и кнопка «Открыть архив». */
    private fun showKeyBlock(show: Boolean) {
        state.keyPrompt = show
        val v = if (show) View.VISIBLE else View.GONE
        binding.restorePassLabel.visibility = v
        binding.restorePassword.visibility = v
        binding.restoreOpen.visibility = v
    }

    private fun showSummary(m: ArchiveManifest, indexTime: Long) {
        val bytes = m.entries.sumOf { it.size }
        binding.restoreSummary.visibility = View.VISIBLE
        val summary = getString(R.string.restore_summary, Fmt.files(this, m.entries.size), Fmt.bytes(this, bytes))
        binding.restoreSummary.text = if (indexTime > 0) {
            getString(R.string.restore_summary_with_date, summary, getString(R.string.restore_index_date, Fmt.dateTime(indexTime)))
        } else {
            summary
        }
    }

    private fun openWithPassword() {
        val f = state.selected ?: return
        val pwd = binding.restorePassword.text.toString()
        if (pwd.isEmpty()) {
            Toast.makeText(this, getString(R.string.restore_enter_pass), Toast.LENGTH_SHORT).show()
            return
        }
        if (!binding.restoreOpen.isEnabled) return
        binding.restoreOpen.isEnabled = false
        binding.restoreStatus.text = getString(R.string.restore_opening)
        val chars = pwd.toCharArray()
        uiScope.launch {
            // Разбор индекса — в фоновом потоке; окно — в главном.
            val res = withContext(Dispatchers.IO) { RestoreArchive.openWithPassword(f.index.bytes, chars) }
            if (isFinishing) {
                (res as? RestoreArchive.OpenResult.Opened)?.key?.let { TransitCrypto.wipe(it) }
                return@launch
            }
            binding.restoreOpen.isEnabled = true
            when (res) {
                is RestoreArchive.OpenResult.Failed -> binding.restoreStatus.text = res.message
                is RestoreArchive.OpenResult.Opened -> {
                    f.manifest = res.manifest
                    f.dataKey = res.key
                    binding.restorePassword.setText("")
                    showKeyBlock(false)
                    showSummary(res.manifest, f.index.time)
                    binding.restoreStatus.text = ""
                    updateStart()
                }
            }
        }
    }

    // ---------- шаг 2: откуда взять архив вручную ----------

    private fun pickSource() {
        if (archiveSideLocal()) openSourceLocal(sourceStartLocal())
        else if (hasServer) openSourceServer(sourceStartServer())
        else openSourceLocal(sourceStartLocal())
    }

    /** Обзор на устройстве: всегда с назначения профиля (если оно на устройстве) или с корня памяти. */
    private fun openSourceLocal(start: String) {
        if (!ensureStorage(RestoreState.PICK_SOURCE)) return
        BrowserDialog.show(
            activity = this,
            profile = profile,
            local = true,
            title = getString(R.string.restore_source_title),
            startPath = start,
            switchLabel = if (hasServer) getString(R.string.main_switch_server) else null,
            otherPath = if (hasServer) sourceStartServer() else null,
            otherMissingMessage = "",
            onPick = { path ->
                val dir = if (path.isBlank()) start else path
                scanFolder(true, dir)
            },
            onSwitch = {
                openSourceServer(sourceStartServer())
            }
        )
    }

    /** Обзор на сервере: всегда с назначения профиля (если оно на сервере). */
    private fun openSourceServer(start: String) {
        if (!hasServer) return
        BrowserDialog.show(
            activity = this,
            profile = profile,
            local = false,
            title = getString(R.string.restore_source_title_server),
            startPath = start.ifBlank { "/" },
            switchLabel = getString(R.string.main_switch_device),
            otherPath = sourceStartLocal(),
            otherMissingMessage = "",
            onPick = { path ->
                val dir = if (path.isBlank()) start else path
                scanFolder(false, dir)
            },
            onSwitch = {
                openSourceLocal(sourceStartLocal())
            },
            serverRoot = SshPaths.normalize(profile.sshRoot)
        )
    }

    // ---------- шаг 3: куда восстановить ----------

    private fun destPrefs() = getSharedPreferences("rxsync_restore", MODE_PRIVATE)

    /**
     * Папка восстановления: прошлая выбранная (если ещё доступна), иначе умолчание.
     * Умолчание — /Download/Rxsync на устройстве; без доступа к общей памяти — своя папка.
     */
    private fun loadDest() {
        val p = destPrefs()
        val root = Storage.publicRoot(this)
        val defDir = if (Storage.hasAccess(this) && root.isNotEmpty()) File(root, "Download/Rxsync")
        else Storage.appDir(this)
        state.destDeviceDir = defDir
        state.destLocal = true
        val savedSide = p.getString("dest_side_${profile.id}", null)
        val savedLocal = p.getString("dest_device_${profile.id}", null)
        val savedRemote = p.getString("dest_server_${profile.id}", null)
        if (hasServer && savedSide == "server" && !savedRemote.isNullOrBlank()) {
            state.destLocal = false
            state.destServerPath = savedRemote
            return
        }
        if (savedSide == "device" && !savedLocal.isNullOrBlank()) {
            val ok = try {
                val f = File(savedLocal)
                f.isDirectory && f.canRead()
            } catch (e: Exception) {
                false
            }
            if (ok) state.destDeviceDir = File(savedLocal)
        }
    }

    /** Запоминает выбранную папку (устройство или сервер) для следующего раза. */
    private fun saveDest() {
        try {
            destPrefs().edit {
                putString("dest_side_${profile.id}", if (state.destLocal) "device" else "server")
                state.destDeviceDir?.let { putString("dest_device_${profile.id}", it.absolutePath) }
                state.destServerPath?.let { putString("dest_server_${profile.id}", it) }
            }
        } catch (e: Exception) {
            Diag.warn("RestoreActivity", e)
        }
    }

    private fun refreshDest() {
        binding.restoreDest.text = RestoreRules.destLabel(
            destLocal = state.destLocal,
            devicePath = state.destDeviceDir?.absolutePath,
            serverPath = state.destServerPath,
            notSelected = getString(R.string.restore_not_selected),
            serverColon = getString(R.string.restore_server_colon),
            noServerFolder = getString(R.string.restore_no_server_folder)
        )
    }

    private fun updateStart() {
        val f = state.selected
        val open = f != null && f.manifest != null && f.dataKey != null
        binding.restoreStart.isEnabled = RestoreRules.startEnabled(
            running = state.running,
            opened = open,
            keyPrompt = state.keyPrompt,
            destReady = RestoreRules.destReady(state.destLocal, state.destServerPath)
        )
    }

    private fun hasStorage(): Boolean = Storage.hasAccess(this)

    /**
     * Доступ к папкам в общей памяти; false — показан запрос (или окно перехода в настройки),
     * продолжим в onRequestPermissionsResult или onResume.
     */
    private fun ensureStorage(what: Int): Boolean {
        if (hasStorage()) return true
        state.pendingPick = what
        if (Storage.needsAllFiles()) {
            StoragePrompt.open(this) {
                state.pendingPick = RestoreState.PICK_NONE
                state.pendingExtraDir = null
                Toast.makeText(this, getString(R.string.restore_need_storage), Toast.LENGTH_LONG).show()
            }
        } else {
            Storage.requestLegacy(this, REQ_STORAGE)
        }
        return false
    }

    /** Продолжение отложенного выбора папки после того, как доступ получен. */
    private fun continuePick(what: Int) {
        val extra = state.pendingExtraDir
        state.pendingExtraDir = null
        if (extra != null) {
            scanFolder(true, extra)
            return
        }
        if (what == RestoreState.PICK_DEST) openDestLocal(state.destDeviceDir?.absolutePath)
        else if (what == RestoreState.PICK_SOURCE) openSourceLocal(sourceStartLocal())
    }

    private fun pickDest() {
        if (state.destLocal) openDestLocal(state.destDeviceDir?.absolutePath) else openDestServer(state.destServerPath ?: "/")
    }

    private fun openDestLocal(start: String?) {
        if (!ensureStorage(RestoreState.PICK_DEST)) return
        val st = start?.ifBlank { null } ?: Storage.startDir(this)
        BrowserDialog.show(
            activity = this,
            profile = profile,
            local = true,
            title = getString(R.string.restore_dest_title),
            startPath = st,
            switchLabel = if (hasServer) getString(R.string.main_switch_server) else null,
            otherPath = if (hasServer) (state.destServerPath?.ifBlank { null } ?: "/") else null,
            otherMissingMessage = "",
            onPick = { path ->
                state.destLocal = true
                state.destDeviceDir = File(path)
                saveDest()
                refreshDest()
                updateStart()
            },
            onSwitch = { path -> openDestServer(path.ifBlank { "/" }) }
        )
    }

    private fun openDestServer(start: String) {
        if (!hasServer) return
        BrowserDialog.show(
            activity = this,
            profile = profile,
            local = false,
            title = getString(R.string.restore_dest_title_server),
            startPath = start.ifBlank { "/" },
            switchLabel = getString(R.string.main_switch_device),
            otherPath = state.destDeviceDir?.absolutePath ?: Storage.startDir(this),
            otherMissingMessage = "",
            onPick = { path ->
                state.destLocal = false
                state.destServerPath = path
                saveDest()
                refreshDest()
                updateStart()
            },
            onSwitch = { path ->
                state.destLocal = true
                openDestLocal(path)
            },
            serverRoot = SshPaths.normalize(profile.sshRoot)
        )
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE) return
        val what = state.pendingPick
        state.pendingPick = RestoreState.PICK_NONE
        if (grantResults.isEmpty() || grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            state.pendingExtraDir = null
            Toast.makeText(this, getString(R.string.restore_need_storage), Toast.LENGTH_LONG).show()
            return
        }
        continuePick(what)
    }

    // ---------- шаг 4: восстановление ----------

    private fun startRestore() {
        if (state.running) return
        val f = state.selected ?: return
        val m = f.manifest
        val key = f.dataKey
        when (RestoreRules.startBlock(
            opened = m != null && key != null,
            destLocal = state.destLocal,
            serverPath = state.destServerPath,
            deviceDirSet = state.destDeviceDir != null
        )) {
            RestoreRules.Block.PASS_FIRST -> {
                // Архив выбран, но закрыт паролем: сначала «Открыть архив», потом восстановление.
                Toast.makeText(
                    this, getString(R.string.restore_enter_pass_first), Toast.LENGTH_LONG
                ).show()
                return
            }
            RestoreRules.Block.SERVER_FOLDER -> {
                Toast.makeText(this, getString(R.string.restore_pick_server_folder), Toast.LENGTH_SHORT).show()
                return
            }
            RestoreRules.Block.NO_DEVICE_DIR -> return
            RestoreRules.Block.NONE -> Unit
        }
        // Страховка для компилятора: в ветке NONE архив уже открыт.
        if (m == null || key == null) return
        saveDest()
        // После нажатия «Остановить» сессии остаются с отметкой остановки — снимаем её.
        sessions.resetCancel()
        state.running = true
        state.progressShown = false
        state.progressText = ""
        state.progressName = ""
        state.progressDownload = -1
        state.progressDecrypt = 0
        spinJob?.cancel()
        spinJob = uiScope.launch {
            while (state.running) {
                if (state.progressShown) renderProgress()
                state.spinFrame = RestoreRules.nextSpin(state.spinFrame, spinFrames.size)
                delay(250)
            }
        }
        binding.restoreStart.isEnabled = false
        binding.restoreStop.isEnabled = true
        binding.restoreStop.visibility = View.VISIBLE
        binding.restoreClose.visibility = View.GONE
        binding.restoreStatus.text = getString(R.string.restore_starting)
        val skip = binding.restoreSkip.isChecked
        val archiveDir = f.archiveDir
        val destIsLocal = state.destLocal
        val destDir = if (destIsLocal) state.destDeviceDir else null
        val destPath = if (destIsLocal) null else state.destServerPath
        val logFile = File(filesDir, "restore_${profile.id}.txt")
        val logArchive = getString(R.string.restore_log_archive, archiveDir)
        val logDest = if (destIsLocal) getString(R.string.restore_log_dest_local, destDir?.absolutePath ?: "")
            else getString(R.string.restore_log_dest_server, destPath ?: "")
        val prompt = HostKeyPromptUi.create(this)
        val listener = object : RestoreRunner.Listener {
            override fun onProgress(p: RestoreRunner.Progress) {
                state.progressPercent = p.percent
                state.progressText = p.text
                state.progressName = p.name
                state.progressDownload = p.download
                state.progressDecrypt = p.decrypt
                state.progressShown = true
                uiScope.launch { if (state.running) renderProgress() }
            }
        }
        appScope.launch {
            var res: RestoreRunner.Result? = null
            var err: String? = null
            try {
                val w = BufferedWriter(OutputStreamWriter(FileOutputStream(logFile, false), "UTF-8"))
                try {
                    val log = { line: String ->
                        appendLog(line)
                        try {
                            w.write(line)
                            w.write("\n")
                            w.flush()
                        } catch (e: Exception) {
                            Diag.warn("RestoreActivity", e)
                        }
                    }
                    log(logArchive)
                    log(logDest)
                    val src = sessions.forSide(f.local, prompt, log)
                    val up = if (destIsLocal) null else sessions.forSide(false, prompt, log)
                    res = RestoreRunner.restore(
                        this@RestoreActivity, src, archiveDir, m, key,
                        destIsLocal, destDir, destPath, up, skip, listener, log
                    )
                } finally {
                    try {
                        w.close()
                    } catch (e: Exception) {
                        Diag.warn("RestoreActivity", e)
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            val r = res
            val ee = err
            withContext(Dispatchers.Main) { finishRestore(ee, r) }
        }
    }

    /** Выход с экрана во время восстановления: только после явного подтверждения. */
    private fun confirmStopRestore() {
        if (isFinishing || isDestroyed) return
        ThemedDialog.Builder(this)
            .setTitle(R.string.restore_stop_confirm_title)
            .setMessage(R.string.restore_stop_confirm_text)
            .setPositiveButton(R.string.restore_stop) { _, _ -> stopRestore() }
            .setNegativeButton(R.string.restore_stop_confirm_keep, null)
            .show()
    }

    private fun stopRestore() {
        if (!state.running) return
        sessions.cancelAll()
        state.progressShown = false
        binding.restoreStatus.text = getString(R.string.restore_stopping)
        binding.restoreStop.isEnabled = false
    }

    /** Строка хода: «| 37% · Файл 29 из 35: имя» — метка вращается, пока идёт работа. */
    private fun renderProgress() {
        val mark = RestoreRules.spinMark(state.spinFrame)
        // Строка статуса всегда двухстрочная: процент и «Файл N из M» в первой, имя файла —
        // во второй. Иначе короткое имя влезает в первую строку, и блок ниже скачет.
        val head = StatusText.head(mark, state.progressPercent, state.progressText)
        binding.restoreStatus.text = if (state.progressName.isEmpty()) head
            else StatusText.full(head, state.progressName, fitStatusName(state.progressName))
        // Две полоски хода текущего файла: скачивание объекта с сервера и расшифровка.
        val dl = state.progressDownload.coerceIn(-1, 100)
        showStage(binding.restoreDlLabel, binding.restoreDlBar, dl >= 0, getString(R.string.restore_stage_download), dl)
        val dec = state.progressDecrypt.coerceIn(-1, 100)
        showStage(binding.restoreDecLabel, binding.restoreDecBar, dec >= 0, getString(R.string.restore_stage_decrypt), dec)
    }

    /** Имя файла по ширине строки статуса; длинное подрезается посередине «...». */
    private fun fitStatusName(name: String): String {
        val max = binding.restoreStatus.width - binding.restoreStatus.totalPaddingLeft - binding.restoreStatus.totalPaddingRight
        if (max <= 0 || name.isEmpty()) return name
        val width = max.toFloat()
        if (name == fittedName && width == fittedFor) return fittedText
        val paint = binding.restoreStatus.paint
        var out = name
        if (paint.measureText(name) > width) {
            val dots = "..."
            val room = width - paint.measureText(dots)
            // Ищем, сколько знаков имени помещается: половина с начала, половина с конца.
            var lo = 0
            var hi = name.length
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (keptWidth(paint, name, mid) <= room) lo = mid else hi = mid - 1
            }
            val head = (lo + 1) / 2
            val tail = lo / 2
            out = name.substring(0, head) + dots + name.substring(name.length - tail)
        }
        fittedName = name
        fittedFor = width
        fittedText = out
        return out
    }

    /** Ширина имени [text], если оставить [kept] знаков: поровну с начала и с конца. */
    private fun keptWidth(paint: android.graphics.Paint, text: String, kept: Int): Float {
        val head = (kept + 1) / 2
        val tail = kept / 2
        return paint.measureText(text, 0, head) + paint.measureText(text, text.length - tail, text.length)
    }

    /** Подпись с процентом и полоска этапа; при [show] = false оба вида скрыты. */
    private fun showStage(label: TextView, bar: ProgressBar, show: Boolean, title: String, percent: Int) {
        if (!show) {
            if (label.visibility != View.GONE) label.visibility = View.GONE
            if (bar.visibility != View.GONE) bar.visibility = View.GONE
            return
        }
        val text = "$title · $percent%"
        if (label.visibility != View.VISIBLE) label.visibility = View.VISIBLE
        if (label.text.toString() != text) label.text = text
        if (bar.visibility != View.VISIBLE) bar.visibility = View.VISIBLE
        if (bar.progress != percent) bar.progress = percent
    }

    /** Скрыть полоски этапов (до начала и после окончания восстановления). */
    private fun hideStages() {
        val gone = View.GONE
        if (binding.restoreDlLabel.visibility != gone) binding.restoreDlLabel.visibility = gone
        if (binding.restoreDlBar.visibility != gone) binding.restoreDlBar.visibility = gone
        if (binding.restoreDecLabel.visibility != gone) binding.restoreDecLabel.visibility = gone
        if (binding.restoreDecBar.visibility != gone) binding.restoreDecBar.visibility = gone
    }

    private fun finishRestore(err: String?, res: RestoreRunner.Result?) {
        state.running = false
        state.progressShown = false
        hideStages()
        binding.restoreStop.visibility = View.GONE
        binding.restoreStop.isEnabled = true
        binding.restoreClose.visibility = View.VISIBLE
        updateStart()
        if (err != null) {
            binding.restoreStatus.text = getString(R.string.restore_error, err)
            return
        }
        val r = res ?: return
        val parts = ArrayList<String>()
        if (state.destLocal) {
            parts.add(getString(R.string.restore_done_local, Fmt.files(this, r.restored), Fmt.bytes(this, r.bytes)))
            if (r.skipped > 0) parts.add(getString(R.string.restore_done_skipped, r.skipped))
        } else {
            parts.add(getString(R.string.restore_done_server, Fmt.files(this, r.restored), Fmt.bytes(this, r.bytes)))
            if (!r.stopped) parts.add(getString(R.string.restore_done_sent, r.sent))
        }
        if (r.missing > 0) parts.add(getString(R.string.restore_done_missing, r.missing))
        if (r.failed > 0) parts.add(getString(R.string.restore_done_failed, r.failed))
        if (r.stopped) parts.add(getString(R.string.restore_done_stopped))
        val text = parts.joinToString(", ") + "."
        val where = if (state.destLocal) {
            getString(R.string.restore_done_where_local, state.destDeviceDir?.absolutePath ?: "")
        } else {
            getString(R.string.restore_done_where_server, state.destServerPath ?: "")
        }
        binding.restoreStatus.text = getString(R.string.restore_status_two_lines, text, where)
        if (!r.stopped) Toast.makeText(this, getString(R.string.restore_done_toast), Toast.LENGTH_SHORT).show()
        // Остановка: состояние можно повторить — «Восстановить» снова доступна.
    }

    private fun appendLog(line: String) {
        synchronized(state.logText) {
            if (state.logText.length > 64 * 1024) state.logText.setLength(0)
            state.logText.append(line).append('\n')
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "profile_id"
        /** Папка, в которой искать архив (из «Настроек»); без неё — автопоиск по профилю. */
        const val EXTRA_DIR = "dir"
        const val EXTRA_LOCAL = "local"
        private const val ANON_ID = "__device__"
        private const val REQ_STORAGE = 1
    }
}
