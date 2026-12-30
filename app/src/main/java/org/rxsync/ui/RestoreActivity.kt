package org.rxsync.ui

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
import androidx.core.content.edit

/**
 * Восстановление шифрованного архива профиля (меню профиля → «Восстановить из архива…»).
 *
 * Экран проходит шаги по порядку: поиск архивов профиля (`<назначение>/<имя>-Encrypted`)
 * → выбор архива (или ручной путь: назначение профиля, папка на устройстве или на сервере)
 * → ключ (с устройства, иначе пароль) → сводка → папка назначения (устройство или сервер)
 * → восстановление с прогрессом и остановкой.
 */
class RestoreActivity : ThemedActivity(), BrowserHost {

    internal lateinit var profile: Profile

    /** У профиля есть сервер (архив/папка могут быть на нём). */
    internal var hasServer = false

    /** Экран открыт из «Настроек» без профиля — только папка на устройстве. */
    internal var noProfile = false

    internal lateinit var binding: ActivityRestoreBinding

    /** Состояние экрана: найденное, выбор, папка назначения, ход работы, журнал. */
    internal lateinit var state: RestoreState

    /** Сессии доступа к архиву и серверу профиля (закрываются вместе с экраном). */
    internal lateinit var sessions: RestoreSessions

    /** Ход восстановления: строка состояния и полоски этапов текущего файла. */
    internal lateinit var progress: RestoreProgressUi
    /** Запуск и ход восстановления. */
    internal lateinit var run: RestoreRunUi

    /** Экран с полями ввода: при открытой клавиатуре содержимое поднимается над ней. */
    override fun imeInsetEnabled(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRestoreBinding.inflate(layoutInflater)
        setContentView(binding.root)
        state = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory()).get(RestoreState::class.java)
        state.host = this
        progress = RestoreProgressUi(this, binding, state)
        ConfirmDialog.listen(this) { id, action, extra -> onConfirm(id, action, extra) }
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
        // Сессии живут в состоянии экрана: пересоздание (поворот) не обрывает работу с сервером.
        sessions = state.sessions ?: RestoreSessions(applicationContext, profile, hasServer)
            .also { state.sessions = it }
        run = RestoreRunUi(
            activity = this,
            binding = binding,
            state = state,
            sessions = sessions,
            profile = profile,
            progress = progress,
            saveDest = { saveDest() },
            updateStart = { updateStart() },
            buildArchiveRows = { buildArchiveRows() },
            showSource = { show, hint -> showSource(show, hint) },
            appendLog = { line -> appendLog(line) }
        )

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
        binding.restoreStart.setOnClickListener { run.startRestore() }
        binding.restoreStop.setOnClickListener { run.stopRestore() }
        binding.restoreClose.setOnClickListener { finish() }

        showKeyBlock(false)
        binding.restoreSummary.visibility = View.GONE
        showSource(false, null)
        // Из «Настроек» можно прийти сразу с папкой (или с папкой профиля): тогда ищем в ней.
        val extraDir = intent.getStringExtra(EXTRA_DIR)
        val extraLocal = intent.getBooleanExtra(EXTRA_LOCAL, true)
        if (state.running) {
            // Экран пересоздан во время восстановления: показываем ход, поиск не начинаем.
            run.showRunningAfterRecreate()
        } else if (state.finishStatus != null) {
            // Восстановление уже закончилось, а экран пересоздан: возвращаем прежний вид.
            showStateAfterRecreate()
            run.applyFinishedUi()
        } else if (!extraDir.isNullOrBlank()) {
            if (!extraLocal && !hasServer) {
                startScan()
            } else if (state.pendingPick != RestoreState.PICK_NONE) {
                // Запрос доступа уже показан до пересоздания экрана: продолжим в onResume.
                state.pendingExtraDir = extraDir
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
                    run.confirmStopRestore()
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
        if (state.host === this) state.host = null
        // Незавершённый поиск не должен дописывать результат в пересозданный экран.
        state.scanSeq++
        if (isChangingConfigurations) {
            // Экран пересоздаётся (поворот, смена темы): поиск начнётся заново,
            // восстановление и сессии продолжают работу.
            state.scanning = false
            return
        }
        // Экран закрылся не по «Назад» (например, из списка последних): восстановление
        // останавливаем явно — в журнале будет «Остановлено пользователем», а не обрыв.
        if (state.running) run.stopRestore()
        sessions.closeAll()
        state.sessions = null
    }

    /** Архив профиля по умолчанию: на устройстве, если назначение не на сервере. */
    internal fun archiveSideLocal(): Boolean = RestoreRules.archiveSideLocal(profile.direction)

    // ---------- ответы окна обзора папок ----------

    override fun onBrowserPick(id: String, path: String) {
        when (id) {
            ID_BROWSER_SOURCE -> {
                val local = state.browserSourceLocal
                val start = if (local) sourceStartLocal() else sourceStartServer()
                scanFolder(local, if (path.isBlank()) start else path)
            }
            ID_BROWSER_DEST -> {
                val local = state.browserDestLocal
                if (local) {
                    state.destLocal = true
                    state.destDeviceDir = File(path)
                    saveDest()
                    refreshDest()
                    updateStart()
                } else {
                    state.destLocal = false
                    state.destServerPath = path
                    saveDest()
                    refreshDest()
                    updateStart()
                }
            }
        }
    }

    override fun onBrowserSwitch(id: String, path: String) {
        if (id == ID_BROWSER_SOURCE) {
            if (state.browserSourceLocal) openSourceServer(path.ifBlank { "/" })
            else openSourceLocal(path.ifBlank { sourceStartLocal() })
        } else if (id == ID_BROWSER_DEST) {
            if (state.browserDestLocal) openDestServer(path.ifBlank { "/" })
            else openDestLocal(path.ifBlank { null })
        }
    }

    override fun onBrowserClosed(id: String) {}

    override fun onBrowserFingerprint(id: String, fingerprint: String) {}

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

    internal fun appendLog(line: String) {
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
        internal const val ANON_ID = "__device__"
        internal const val REQ_STORAGE = 1
        const val ID_BROWSER_SOURCE = "restore:src"
        const val ID_BROWSER_DEST = "restore:dst"
        internal const val CONFIRM_STORAGE = "restore:storage"
    }
}
