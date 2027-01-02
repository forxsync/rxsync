package org.rxsync.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.app.ActivityCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.rxsync.app.databinding.ActivityMainBinding
import org.rxsync.data.AppSettings
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.sync.ExternalRun
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.RunBus
import org.rxsync.sync.RunTileService
import org.rxsync.sync.ScheduleAlarm
import org.rxsync.sync.SyncOutcome
import org.rxsync.sync.recordOutcome
import org.rxsync.util.Storage
import org.rxsync.util.appScope
import org.rxsync.app.R

class MainActivity : ThemedActivity(), BrowserHost {

    internal lateinit var binding: ActivityMainBinding
    internal lateinit var adapter: ProfileAdapter

    internal lateinit var state: MainState
    internal lateinit var profileMenu: MainProfileMenu

    internal var savedAnimator: RecyclerView.ItemAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        state = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory()).get(MainState::class.java)
        ConfirmDialog.listen(this) { id, action, extra -> onConfirm(id, action, extra) }
        state.host = this
        ProfileStore.init(this)
        Secrets.migrateLegacy(this)
        ScheduleAlarm.reload(this)
        profileMenu = MainProfileMenu(
            activity = this,
            state = state,
            refresh = { refresh() }
        )

        val list = binding.profiles
        list.layoutManager = LinearLayoutManager(this)
        adapter = ProfileAdapter(
            onClick = { p ->
                startActivity(
                    Intent(this, EditProfileActivity::class.java)
                        .putExtra(EditProfileActivity.EXTRA_ID, p.id)
                )
            },
            onRun = { p -> MainRunUi.startSync(this, p) },
            onStop = { p ->
                RsyncRunner.stop(p.id)
                val stopping = getString(R.string.status_stopping)
                state.lines[p.id] = stopping
                adapter.setProgress(p.id, stopping)
            },
            onFolders = { p, isSource -> openFolder(p, isSource, null) },
            onLong = { p -> profileMenu.show(p) }
        )
        list.adapter = adapter
        list.itemAnimator = ProfileItemAnimator()
        attachReorder(list)
        if (state.editMode) {
            // Режим правки порядка пережил пересоздание экрана.
            adapter.editMode = true
            applyEditUi()
        }

        val header = binding.viewMainHeader
        header.headerCancel.setOnClickListener { exitEditMode(false) }
        header.headerDone.setOnClickListener { exitEditMode(true) }
        header.batchStart.setOnClickListener { MainBatchUi.startBatch(this) }
        header.batchStop.setOnClickListener { MainBatchUi.stopBatch(this) }
        header.mainMenu.setOnClickListener { showMainMenu() }
        header.addProfile.setOnClickListener {
            // Первый свободный номер: после удаления профилей имена не повторяются.
            val used = ProfileStore.all().map { it.name }.toHashSet()
            val n = ProfileCards.nextFreeNumber(used) { getString(R.string.main_profile_name, it) }
            ProfileStore.save(Profile(id = ProfileStore.newId(), name = getString(R.string.main_profile_name, n)))
            refresh()
        }

        // «Назад»: в правке порядка карточек — отмена правки, иначе обычный выход.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (state.editMode) {
                    exitEditMode(false)
                    return
                }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
        // Экран пересоздан во время работы: карточки идущих из экрана профилей снова «идут»,
        // с последней строкой хода (а не с «Запуск…»).
        for (id in state.running) adapter.setRunning(id, true)
        for ((id, line) in state.lines) adapter.setProgress(id, line)
        // Пока экран открыт, карточка показывает и фоновую синхронизацию (расписание, служба).
        RunBus.addListener(runBusListener)
        for ((id, line) in RunBus.snapshot()) adapter.setProgress(id, line)
        resumePending()
        handleExternalRun()
        // Ярлыки и плитка быстрого запуска следуют за списком профилей.
        appScope.launch(Dispatchers.IO) {
            Shortcuts.sync(applicationContext)
            RunTileService.requestUpdate(applicationContext)
        }
        // При первом запуске — один вопрос за раз: сначала уведомления (Android 13+), затем фон.
        if (!promptNotifications()) maybePromptBackground()
    }

    override fun onPause() {
        super.onPause()
        // В фоне карточки не обновляются: экран не на виду.
        RunBus.removeListener(runBusListener)
    }

    override fun onDestroy() {
        if (state.host === this) state.host = null
        super.onDestroy()
    }

    internal val runBusListener = object : RunBus.Listener {
        override fun onRunProgress(profileId: String, line: String?) {
            uiScope.launch {
                if (line != null) {
                    adapter.setProgress(profileId, line)
                } else {
                    adapter.setRunning(profileId, false)
                    refresh()
                }
            }
        }
    }

    /** Android 13 и новее: при первом запуске просим разрешение на уведомления — без него не будет
     * ни хода синхронизации, ни её итога в шторке. true — окно показано. */
    internal fun promptNotifications(): Boolean {
        if (state.notifPromptChecked) return false
        state.notifPromptChecked = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        if (AppSettings.notifPromptShown(this)) return false
        AppSettings.setNotifPromptShown(this, true)
        ConfirmDialog.show(
            this,
            CONFIRM_NOTIF_PERM,
            title = getString(R.string.notif_perm_title),
            message = getString(R.string.notif_perm_msg),
            positive = getString(R.string.notif_perm_allow),
            negative = getString(R.string.notif_perm_later)
        )
        return true
    }

    /** После установки — один раз: если приложению не разрешена работа в фоне (экономия батареи не
     * отключена), предлагаем сразу перейти в системное окно и разрешить. */
    internal fun maybePromptBackground() {
        if (state.bgPromptChecked) return
        state.bgPromptChecked = true
        if (AppSettings.bgPromptShown(this)) return
        if (BackgroundWork.allowed(this)) {
            AppSettings.setBgPromptShown(this, true)
            return
        }
        AppSettings.setBgPromptShown(this, true)
        ConfirmDialog.show(
            this,
            CONFIRM_BACKGROUND,
            title = getString(R.string.settings_bg_title),
            message = getString(R.string.main_bg_message),
            positive = getString(R.string.settings_bg_allow),
            negative = getString(R.string.main_bg_later)
        )
    }

    /** Запуск извне: экран открыт по Intent действия [ExternalRun.ACTION] (Tasker и подобные)
     * или [ExternalRun.SHORTCUT_ACTION] (ярлыки). Запрос выполняется один раз, затем Intent
     * очищается. Внешний запуск принимается только при галке «Разрешить внешний запуск». */
    internal fun handleExternalRun() {
        val i = intent ?: return
        val action = i.action
        val shortcut = action == ExternalRun.SHORTCUT_ACTION
        if (!shortcut && action != ExternalRun.ACTION) return
        val tokenOk = shortcut && i.getStringExtra(ExternalRun.EXTRA_SHORTCUT_TOKEN) == AppSettings.shortcutToken(this)
        if (!ExternalRun.accept(action, AppSettings.externalRun(this), tokenOk)) {
            setIntent(Intent(this, MainActivity::class.java))
            if (!shortcut) Toast.makeText(this, R.string.ext_off, Toast.LENGTH_LONG).show()
            return
        }
        val extras = i.extras
        val batch = when (val v = extras?.get(ExternalRun.EXTRA_BATCH)) {
            null -> false
            is Boolean -> v
            is Number -> v.toInt() != 0
            else -> ExternalRun.wantBatch(v.toString())
        }
        val key = extras?.getString(ExternalRun.EXTRA_PROFILE)
        setIntent(Intent(this, MainActivity::class.java))
        if (batch) {
            Shortcuts.reportUsed(applicationContext, Shortcuts.ALL_ID)
            MainBatchUi.startBatch(this)
            return
        }
        val p = ExternalRun.pick(ProfileStore.all(), key, false).firstOrNull()
        if (p == null) {
            Toast.makeText(this, R.string.ext_not_found, Toast.LENGTH_LONG).show()
            return
        }
        Shortcuts.reportUsed(applicationContext, Shortcuts.profileId(p.id))
        MainRunUi.startSync(this, p)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    internal fun refresh() {
        val items = ProfileStore.all()
        val fixed = adapter.submit(items)
        // Порядок в хранилище с прежних версий мог нарушать правило «ведомый сразу под ведущим».
        if (fixed) ProfileStore.reorder(adapter.orderIds())
        binding.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    internal fun onUi(block: (MainActivity) -> Unit) {
        state.ui(block)
    }

    internal fun applyOutcome(profile: Profile, outcome: SyncOutcome) {
        // Итог пишется в актуальную версию профиля: пока шла синхронизация, его могли править.
        recordOutcome(profile.id, outcome)
    }

    internal fun openFolder(profile: Profile, isSource: Boolean, startOverride: String?) =
        MainFolderUi.openFolder(this, profile, isSource, startOverride)

    override fun onBrowserPick(id: String, path: String) {
        val (profile, isSource) = MainFolderUi.mainBrowser(id) ?: return
        if (isSource) {
            if (!profile.sources.contains(path)) {
                profile.sources = profile.sources + path
            }
        } else {
            profile.destination = path
        }
        ProfileStore.save(profile)
        refresh()
    }

    override fun onBrowserSwitch(id: String, path: String) {
        val (profile, isSource) = MainFolderUi.mainBrowser(id) ?: return
        MainFolderUi.showFolderDialog(this, profile, !isSource, path)
    }

    override fun onBrowserClosed(id: String) {}

    override fun onBrowserFingerprint(id: String, fingerprint: String) {}

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            resumePending()
        } else {
            clearPendingStorage(R.string.main_no_storage)
        }
    }

    companion object {
        internal const val REQ_STORAGE = 1
        internal const val REQ_NOTIFICATIONS = 3
        internal const val CONFIRM_NOTIF_PERM = "main:notif_perm"
        internal const val CONFIRM_BACKGROUND = "main:background"
        internal const val CONFIRM_MAIN_MENU = "main:menu"
        internal const val CONFIRM_STORAGE = "main:storage"
        internal const val CONFIRM_DELETE_GUARD = "main:delete_guard"
    }
}
