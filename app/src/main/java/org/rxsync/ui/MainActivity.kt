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
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.databinding.ActivityMainBinding
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.data.AppSettings
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.sync.LinkedRun
import org.rxsync.sync.NetRule
import org.rxsync.sync.ProfileData
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.RunBus
import org.rxsync.sync.ScheduleAlarm
import org.rxsync.sync.SyncOutcome
import org.rxsync.sync.recordOutcome
import org.rxsync.util.Storage
import org.rxsync.util.appScope
import java.util.concurrent.ConcurrentHashMap
import org.rxsync.app.R

class MainActivity : ThemedActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: ProfileAdapter
    /** Профили, которые сейчас идут из этого экрана (для карточки и кнопки «Стоп»). */
    private val running: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Профиль и сторона, ожидающие доступа к памяти для обзора папок. */
    private var pendingFolder: Pair<String, Boolean>? = null
    /** Профиль, ожидающий доступа к памяти для запуска. */
    private var pendingStart: String? = null
    /** Батч, ожидающий доступа к памяти. */
    private var pendingBatch = false

    /** Режим правки порядка карточек (⋮ → «Изменить порядок карточек»). */
    private var editMode = false
    /** Порядок карточек на момент входа в правку — для «Отмена». */
    private var orderBeforeEdit: List<String> = emptyList()
    /** Аниматор списка до входа в правку порядка: в правке он выключен, чтобы карточки не мерцали. */
    private var savedAnimator: RecyclerView.ItemAnimator? = null

    /** Батч: профили запускаются по очереди в одном потоке. */
    private var batchActive = false
    @Volatile
    private var batchCancelled = false
    @Volatile
    private var batchCurrentId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ProfileStore.init(this)
        Secrets.migrateLegacy(this)
        ScheduleAlarm.reload(this)

        val list = binding.profiles
        list.layoutManager = LinearLayoutManager(this)
        adapter = ProfileAdapter(
            onClick = { p ->
                startActivity(
                    Intent(this, EditProfileActivity::class.java)
                        .putExtra(EditProfileActivity.EXTRA_ID, p.id)
                )
            },
            onRun = { p -> startSync(p) },
            onStop = { p ->
                RsyncRunner.stop(p.id)
                adapter.setProgress(p.id, getString(R.string.status_stopping))
            },
            onFolders = { p, isSource -> openFolder(p, isSource, null) },
            onLong = { p -> showProfileMenu(p) }
        )
        list.adapter = adapter
        attachReorder(list)

        val header = binding.viewMainHeader
        header.headerCancel.setOnClickListener { exitEditMode(false) }
        header.headerDone.setOnClickListener { exitEditMode(true) }
        header.batchStart.setOnClickListener { startBatch() }
        header.batchStop.setOnClickListener { stopBatch() }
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
                if (editMode) {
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
        // Пока экран открыт, карточка показывает и фоновую синхронизацию (расписание, служба).
        RunBus.addListener(runBusListener)
        for ((id, line) in RunBus.snapshot()) adapter.setProgress(id, line)
        resumePending()
        // При первом запуске — один вопрос за раз: сначала уведомления (Android 13+), затем фон.
        if (!promptNotifications()) maybePromptBackground()
    }

    override fun onPause() {
        super.onPause()
        // В фоне карточки не обновляются: экран не на виду.
        RunBus.removeListener(runBusListener)
    }

    /**
     * Ход фонового запуска: строка прогресса на карточке; когда запуск закончился —
     * карточка возвращается к итогу (он уже записан в профиль).
     */
    private val runBusListener = object : RunBus.Listener {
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

    /** Спрашивали ли уже разрешение на уведомления в этом запуске экрана. */
    private var notifPromptChecked = false

    /**
     * Android 13 и новее: при первом запуске просим разрешение на уведомления — без него
     * не будет ни хода синхронизации, ни её итога в шторке. true — окно показано.
     */
    private fun promptNotifications(): Boolean {
        if (notifPromptChecked) return false
        notifPromptChecked = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        if (AppSettings.notifPromptShown(this)) return false
        AppSettings.setNotifPromptShown(this, true)
        ThemedDialog.Builder(this)
            .setTitle(R.string.notif_perm_title)
            .setMessage(R.string.notif_perm_msg)
            .setPositiveButton(R.string.notif_perm_allow) { _, _ ->
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQ_NOTIFICATIONS
                )
                maybePromptBackground()
            }
            .setNegativeButton(R.string.notif_perm_later) { _, _ -> maybePromptBackground() }
            .show()
        return true
    }

    /**
     * После установки — один раз: если приложению не разрешена работа в фоне (экономия
     * батареи не отключена), предлагаем сразу перейти в системное окно и разрешить.
     * Иначе синхронизация по расписанию может не сработать.
     */
    private var bgPromptChecked = false

    private fun maybePromptBackground() {
        if (bgPromptChecked) return
        bgPromptChecked = true
        if (AppSettings.bgPromptShown(this)) return
        if (BackgroundWork.allowed(this)) {
            AppSettings.setBgPromptShown(this, true)
            return
        }
        AppSettings.setBgPromptShown(this, true)
        ThemedDialog.Builder(this)
            .setTitle(R.string.settings_bg_title)
            .setMessage(R.string.main_bg_message)
            .setPositiveButton(R.string.settings_bg_allow) { _, _ -> BackgroundWork.openAllowScreen(this) }
            .setNegativeButton(R.string.main_bg_later, null)
            .show()
    }

    private fun refresh() {
        val items = ProfileStore.all()
        val fixed = adapter.submit(items)
        // Порядок в хранилище с прежних версий мог нарушать правило «ведомый сразу под ведущим».
        if (fixed) ProfileStore.reorder(adapter.orderIds())
        binding.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showMainMenu() {
        val ids = MainRules.mainMenu(ProfileStore.all().size).map {
            when (it) {
                MainRules.Menu.REORDER -> R.string.main_menu_reorder
                MainRules.Menu.SETTINGS -> R.string.main_menu_settings
                MainRules.Menu.ABOUT -> R.string.main_menu_about
            }
        }
        val items = ids.map { getString(it) }
        ThemedDialog.Builder(this)
            .setItems(items.toTypedArray()) { _, which ->
                val id = ids[which]
                if (id == R.string.main_menu_reorder) enterEditMode()
                else if (id == R.string.main_menu_settings) startActivity(Intent(this, SettingsActivity::class.java))
                else startActivity(Intent(this, AboutActivity::class.java))
            }
            .show()
    }

    // ---------- порядок карточек ----------

    /** Долгое нажатие в режиме правки поднимает карточку; порядок сохраняется сразу. */
    private fun attachReorder(list: RecyclerView) {
        val cb = object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled(): Boolean = editMode
            override fun isItemViewSwipeEnabled(): Boolean = false
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val from = vh.adapterPosition
                val to = target.adapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                val moved = adapter.move(from, to)
                if (moved) ProfileStore.reorder(adapter.orderIds())
                return moved
            }
            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
        }
        ItemTouchHelper(cb).attachToRecyclerView(list)
    }

    private fun enterEditMode() {
        val all = ProfileStore.all()
        when (MainRules.editCheck(batchActive, running.size, all.size)) {
            MainRules.EditCheck.WAIT -> {
                Toast.makeText(this, R.string.main_edit_wait, Toast.LENGTH_SHORT).show()
                return
            }
            MainRules.EditCheck.NEED_TWO -> {
                Toast.makeText(this, R.string.main_edit_need_two, Toast.LENGTH_SHORT).show()
                return
            }
            MainRules.EditCheck.OK -> Unit
        }
        orderBeforeEdit = all.map { it.id }
        editMode = true
        // В правке порядка карточки только перетаскиваются: анимации смены мест не нужны.
        savedAnimator = binding.profiles.itemAnimator
        binding.profiles.itemAnimator = null
        adapter.editMode = true
        applyEditUi()
        Toast.makeText(this, R.string.main_edit_hint, Toast.LENGTH_SHORT).show()
    }

    /** Выход из правки: [save] true — оставить новый порядок, false — вернуть прежний. */
    private fun exitEditMode(save: Boolean) {
        if (!editMode) return
        if (!save) ProfileStore.reorder(orderBeforeEdit)
        editMode = false
        binding.profiles.itemAnimator = savedAnimator
        savedAnimator = null
        adapter.editMode = false
        applyEditUi()
        refresh()
    }

    private fun applyEditUi() {
        val editVis = if (editMode) View.VISIBLE else View.GONE
        val normVis = if (editMode) View.GONE else View.VISIBLE
        val header = binding.viewMainHeader
        header.batchStart.visibility = normVis
        header.batchStop.visibility = normVis
        header.mainMenu.visibility = normVis
        header.addProfile.visibility = normVis
        header.headerCancel.visibility = editVis
        header.headerDone.visibility = editVis
    }

    // ---------- запуск синхронизации ----------

    /**
     * Слушатель хода. [notifyProfile] и [notifyTitle] — для уведомления в шторке:
     * у пары ход ведомого обновляет одно уведомление с заголовком «ведущий → ведомый».
     */
    private fun listenerFor(
        profile: Profile,
        notifyProfile: Profile = profile,
        notifyTitle: String = profile.name
    ) = object : RsyncRunner.Listener {
        override fun onProgress(percent: Int, speed: String, eta: String, bytes: Long) {
            val parts = ArrayList<String>()
            parts.add("$percent%")
            if (speed.isNotEmpty()) parts.add(speed)
            if (bytes >= 0) parts.add("~" + Fmt.bytes(this@MainActivity, bytes))
            if (eta.isNotEmpty()) parts.add("~$eta")
            val line = getString(R.string.main_syncing, parts.joinToString(" • "))
            // progress сообщает фоновый поток синхронизации — переносим в главный.
            appScope.launch(Dispatchers.Main) {
                onUi { adapter.setProgress(profile.id, line) }
                Notifier.progress(this@MainActivity, notifyProfile, line, notifyTitle)
            }
        }
    }

    /**
     * Обновление экрана из фоновой задачи. Область экрана отменяется в [onDestroy],
     * поэтому в закрытый экран обновление не попадёт.
     */
    private fun onUi(block: () -> Unit) {
        uiScope.launch { block() }
    }

    private fun applyOutcome(profile: Profile, outcome: SyncOutcome) {
        // Итог пишется в актуальную версию профиля: пока шла синхронизация, его могли править.
        recordOutcome(profile.id, outcome)
    }

    private fun startSync(profile: Profile) {
        if (!profile.active) {
            Toast.makeText(this, R.string.main_activate_first, Toast.LENGTH_SHORT).show()
            return
        }
        NetRule.denyReason(this)?.let { reason ->
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
            return
        }
        if (!hasStorage()) {
            pendingStart = profile.id
            requestStorage()
            return
        }
        if (!running.add(profile.id)) return
        // Профиль мог уже идти по расписанию или в батче — второй запуск не начинаем.
        if (!RsyncRunner.claim(profile.id)) {
            running.remove(profile.id)
            Toast.makeText(this, R.string.main_running, Toast.LENGTH_SHORT).show()
            return
        }
        adapter.setRunning(profile.id, true)
        adapter.setProgress(profile.id, getString(R.string.main_starting))
        appScope.launch {
            try {
                val prompt = HostKeyPromptUi.create(this@MainActivity)
                val outcome = RsyncRunner.run(this@MainActivity, profile, listenerFor(profile), prompt)
                applyOutcome(profile, outcome)
                // После успешного ведущего — связанный профиль.
                val follower = Links.followerOf(profile.id)
                val runFollower = follower != null && LinkedRun.shouldRunAfter(this@MainActivity, outcome, follower) &&
                    RsyncRunner.validate(this@MainActivity, follower) == null && RsyncRunner.claim(follower.id)
                RsyncRunner.release(profile.id)
                onUi {
                    running.remove(profile.id)
                    adapter.setRunning(profile.id, false)
                    refresh()
                }
                if (runFollower && follower != null) {
                    // Пара показывает в шторке одно уведомление: ход ведущего в нём остаётся,
                    // а итог выводится один раз — общий, после ведомого.
                    val pairTitle = Notifier.pairTitle(this@MainActivity, profile, follower)
                    running.add(follower.id)
                    onUi {
                        adapter.setRunning(follower.id, true)
                        adapter.setProgress(follower.id, getString(R.string.main_starting))
                    }
                    try {
                        val fOutcome = RsyncRunner.run(
                            this@MainActivity, follower, listenerFor(follower, profile, pairTitle), prompt
                        )
                        applyOutcome(follower, fOutcome)
                        withContext(Dispatchers.Main) {
                            Notifier.pairResult(this@MainActivity, profile, follower, outcome, fOutcome)
                        }
                        onUi { refresh() }
                    } finally {
                        RsyncRunner.release(follower.id)
                        onUi {
                            running.remove(follower.id)
                            adapter.setRunning(follower.id, false)
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        Notifier.result(this@MainActivity, profile, outcome)
                    }
                }
            } catch (e: Exception) {
                RsyncRunner.release(profile.id)
                running.remove(profile.id)
                onUi {
                    adapter.setRunning(profile.id, false)
                    refresh()
                }
            }
        }
    }

    /** Батч: по очереди запускает все настроенные профили. */
    private fun startBatch() {
        if (!hasStorage()) {
            pendingBatch = true
            requestStorage()
            return
        }
        if (batchActive || running.isNotEmpty()) {
            Toast.makeText(this, R.string.main_running, Toast.LENGTH_SHORT).show()
            return
        }
        NetRule.denyReason(this)?.let { reason ->
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
            return
        }
        // Связанные профили в батче отдельно не участвуют: пара запускается как целое.
        val items = ProfileCards.batchItems(ProfileStore.all()) { RsyncRunner.validate(this, it) == null }
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.main_no_profiles, Toast.LENGTH_SHORT).show()
            return
        }
        batchActive = true
        batchCancelled = false
        appScope.launch {
            for (p in items) {
                if (batchCancelled) break
                val current = ProfileStore.get(p.id) ?: continue
                if (!current.active || RsyncRunner.validate(this@MainActivity, current) != null) continue
                // Профиль уже идёт (например, по расписанию) — пропускаем.
                if (!RsyncRunner.claim(current.id)) continue
                batchCurrentId = current.id
                running.add(current.id)
                onUi {
                    adapter.setRunning(current.id, true)
                    adapter.setProgress(current.id, getString(R.string.main_starting))
                }
                try {
                    val prompt = HostKeyPromptUi.create(this@MainActivity)
                    val outcome = RsyncRunner.run(this@MainActivity, current, listenerFor(current), prompt)
                    applyOutcome(current, outcome)
                    val follower = if (!batchCancelled) Links.followerOf(current.id) else null
                    val runFollower = follower != null && LinkedRun.shouldRunAfter(this@MainActivity, outcome, follower) &&
                        follower.active && RsyncRunner.validate(this@MainActivity, follower) == null &&
                        RsyncRunner.claim(follower.id)
                    RsyncRunner.release(current.id)
                    onUi {
                        running.remove(current.id)
                        adapter.setRunning(current.id, false)
                        refresh()
                    }
                    if (runFollower && follower != null) {
                        // У пары одно уведомление на всю пару: итог выводится после ведомого.
                        val pairTitle = Notifier.pairTitle(this@MainActivity, current, follower)
                        batchCurrentId = follower.id
                        running.add(follower.id)
                        onUi {
                            adapter.setRunning(follower.id, true)
                            adapter.setProgress(follower.id, getString(R.string.main_starting))
                        }
                        try {
                            val fOutcome = RsyncRunner.run(
                                this@MainActivity, follower, listenerFor(follower, current, pairTitle), prompt
                            )
                            applyOutcome(follower, fOutcome)
                            withContext(Dispatchers.Main) {
                                Notifier.pairResult(this@MainActivity, current, follower, outcome, fOutcome)
                            }
                            onUi { refresh() }
                        } finally {
                            RsyncRunner.release(follower.id)
                            onUi {
                                running.remove(follower.id)
                                adapter.setRunning(follower.id, false)
                            }
                        }
                        batchCurrentId = null
                    } else {
                        withContext(Dispatchers.Main) {
                            Notifier.result(this@MainActivity, current, outcome)
                        }
                    }
                } finally {
                    RsyncRunner.release(current.id)
                    batchCurrentId = null
                }
            }
            batchActive = false
            batchCancelled = false
            batchCurrentId = null
        }
    }

    private fun stopBatch() {
        batchCancelled = true
        batchCurrentId?.let { RsyncRunner.stop(it) }
        for (id in running.toList()) RsyncRunner.stop(id)
    }

    // ---------- меню профиля (долгий тап) ----------

    private fun showProfileMenu(p: Profile) {
        // У связанного профиля клонирования нет: он всегда идёт парой с ведущим.
        val ids = MainRules.profileMenu(
            cloneAllowed = p.linkLeaderId.isEmpty(),
            hasRestore = RestoreRunner.candidates(p).isNotEmpty(),
            active = p.active
        ).map {
            when (it) {
                MainRules.Item.CLONE -> R.string.menu_clone
                MainRules.Item.RESTORE -> R.string.menu_restore
                MainRules.Item.ACTIVATE -> R.string.menu_activate
                MainRules.Item.DEACTIVATE -> R.string.menu_deactivate
                MainRules.Item.DELETE -> R.string.menu_delete
                MainRules.Item.LOG -> R.string.menu_log
            }
        }
        val items = ids.map { getString(it) }
        ThemedDialog.Builder(this)
            .setTitle(Links.title(p))
            .setItems(items.toTypedArray()) { _, which ->
                val id = ids[which]
                if (id == R.string.menu_clone) cloneProfile(p)
                else if (id == R.string.menu_restore) openRestore(p)
                else if (id == R.string.menu_activate || id == R.string.menu_deactivate) toggleActive(p)
                else if (id == R.string.menu_delete) confirmDelete(p)
                else openLog(p)
            }
            .show()
    }

    /** Деактивация/активация профиля: деактивированный не запускается и пропускается батчем. */
    private fun toggleActive(p: Profile) {
        ProfileStore.setActiveWithFollower(p, !p.active)
        ScheduleAlarm.reload(this)
        refresh()
        Toast.makeText(
            this,
            getString(if (p.active) R.string.main_profile_on else R.string.main_profile_off),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun cloneProfile(p: Profile) {
        val follower = Links.followerOf(p.id)
        if (follower != null) {
            ThemedDialog.Builder(this)
                .setTitle(R.string.menu_clone)
                .setItems(arrayOf(getString(R.string.main_clone_both), getString(R.string.main_clone_main))) { _, which ->
                    doClone(p, follower, which == 0)
                }
                .setNegativeButton(R.string.common_cancel, null)
                .show()
            return
        }
        doClone(p, null, false)
    }

    /** Копия профиля (без итогов прошлых запусков); при [withFollower] — и связанный с ним. */
    private fun doClone(p: Profile, follower: Profile?, withFollower: Boolean) {
        val base = p.name.ifBlank { getString(R.string.main_profile_base) }
        val names = ProfileStore.all().map { it.name }.toHashSet()
        var n = 1
        while (names.contains("$base - copy $n")) n++
        val newId = ProfileStore.newId()
        val copy = p.copy(
            id = newId,
            name = "$base - copy $n",
            lastStatus = "",
            lastRun = 0,
            lastOk = false,
            lastStopped = false,
            lastOkRun = 0,
            lastFiles = -1,
            lastDeleted = 0,
            lastBytes = -1,
            lastOkDest = "",
            plainWarn = false
        )
        ProfileStore.save(copy)
        copySecrets(p.id, newId)
        if (follower != null && withFollower) {
            val fBase = follower.name.ifBlank { getString(R.string.main_transit_base) }
            var k = 1
            while (names.contains("$fBase - copy $k")) k++
            val fId = ProfileStore.newId()
            val fCopy = follower.copy(
                id = fId,
                name = "$fBase - copy $k",
                linkLeaderId = newId,
                lastStatus = "",
                lastRun = 0,
                lastOk = false,
                lastStopped = false,
                lastOkRun = 0,
                lastFiles = -1,
                lastDeleted = 0,
                lastBytes = -1,
                lastOkDest = "",
                plainWarn = false
            )
            ProfileStore.insertAfterLeader(newId, fCopy)
            copySecrets(follower.id, fId)
        }
        ScheduleAlarm.reload(this)
        refresh()
        Toast.makeText(this, R.string.main_cloned, Toast.LENGTH_SHORT).show()
    }

    /** Пароли профиля расшифровываются во временный массив и сразу шифруются для нового профиля. */
    private fun copySecrets(fromId: String, toId: String) {
        val rsyncPass = Secrets.rsyncPassword(this, fromId)
        if (rsyncPass.isNotEmpty()) Secrets.setRsyncPassword(this, toId, rsyncPass)
        KeystoreSecret.wipe(rsyncPass)
        val ftpPass = Secrets.ftpPassword(this, fromId)
        if (ftpPass.isNotEmpty()) Secrets.setFtpPassword(this, toId, ftpPass)
        KeystoreSecret.wipe(ftpPass)
        val sshPass = Secrets.sshPassword(this, fromId)
        if (sshPass.isNotEmpty()) Secrets.setSshPassword(this, toId, sshPass)
        KeystoreSecret.wipe(sshPass)
        val rsshPass = Secrets.rsyncSshPassword(this, fromId)
        if (rsshPass.isNotEmpty()) Secrets.setRsyncSshPassword(this, toId, rsshPass)
        KeystoreSecret.wipe(rsshPass)
        // Шифрование архива: ключ данных и пароль переезжают вместе с копией профиля.
        val encKey = Secrets.encKey(this, fromId)
        if (encKey.isNotEmpty()) Secrets.setEncKey(this, toId, encKey)
        org.rxsync.crypto.TransitCrypto.wipe(encKey)
        val encPass = Secrets.encPassword(this, fromId)
        if (encPass.isNotEmpty()) Secrets.setEncPassword(this, toId, encPass)
        KeystoreSecret.wipe(encPass)
    }

    private fun confirmDelete(p: Profile) {
        val follower = Links.followerOf(p.id)
        if (follower != null) {
            ThemedDialog.Builder(this)
                .setTitle(R.string.main_delete_title)
                .setMessage(getString(R.string.main_delete_linked_msg, Links.title(p)))
                .setNegativeButton(R.string.common_cancel, null)
                .setNeutralButton(R.string.main_delete_unlink) { _, _ -> deleteProfile(p, follower, deleteFollower = false) }
                .setPositiveButton(R.string.main_delete_both) { _, _ -> deleteProfile(p, follower, deleteFollower = true) }
                .show()
            return
        }
        ThemedDialog.Builder(this)
            .setMessage(getString(R.string.main_delete_msg, p.name))
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.main_delete) { _, _ -> deleteProfile(p, null, false) }
            .show()
    }

    private fun deleteProfile(p: Profile, follower: Profile?, deleteFollower: Boolean) {
        if (follower != null) {
            if (deleteFollower) {
                RsyncRunner.stop(follower.id)
                running.remove(follower.id)
                ProfileStore.remove(follower.id)
                Secrets.remove(this, follower.id)
                ProfileData.purge(this, follower.id)
            } else {
                ProfileStore.unlink(p.id)
            }
        }
        RsyncRunner.stop(p.id)
        running.remove(p.id)
        ProfileStore.remove(p.id)
        Secrets.remove(this, p.id)
        ProfileData.purge(this, p.id)
        ScheduleAlarm.reload(this)
        refresh()
    }

    private fun openLog(p: Profile) {
        startActivity(
            Intent(this, LogActivity::class.java)
                .putExtra(LogActivity.EXTRA_ID, p.id)
                .putExtra(LogActivity.EXTRA_TITLE, p.name)
        )
    }

    /** Восстановление шифрованного архива профиля из его меню. */
    private fun openRestore(p: Profile) {
        startActivity(
            Intent(this, RestoreActivity::class.java)
                .putExtra(RestoreActivity.EXTRA_PROFILE_ID, p.id)
        )
    }

    // ---------- обзор папок с карточки ----------

    private fun sideLocal(direction: String, isSource: Boolean): Boolean =
        ProfileCards.sideLocal(direction, isSource)

    private fun localStart(): String = Storage.startDir(this)

    private fun openFolder(profile: Profile, isSource: Boolean, startOverride: String?) {
        val local = sideLocal(profile.direction, isSource)
        if (local && !hasStorage()) {
            pendingFolder = profile.id to isSource
            requestStorage()
            return
        }
        val start = MainRules.folderStart(
            local = local, isSource = isSource, access = profile.access,
            sources = profile.sources, destination = profile.destination,
            localStart = localStart(), startOverride = startOverride
        )
        showFolderDialog(profile, isSource, start)
    }

    private fun showFolderDialog(profile: Profile, isSource: Boolean, start: String) {
        val local = sideLocal(profile.direction, isSource)
        if (!local && profile.host.isBlank()) {
            Toast.makeText(this, R.string.main_no_server, Toast.LENGTH_SHORT).show()
            return
        }
        val otherLocal = sideLocal(profile.direction, !isSource)
        val switchLabel = when (MainRules.switchKind(profile.direction, otherLocal)) {
            MainRules.SwitchKind.OTHER_ITEM -> getString(if (isSource) R.string.item_dest else R.string.item_source)
            MainRules.SwitchKind.DEVICE -> getString(R.string.main_switch_device)
            MainRules.SwitchKind.SERVER -> getString(R.string.main_switch_server)
        }
        val otherPath = MainRules.otherPath(isSource, profile.destination, profile.sources)
        val missing = getString(
            if (isSource) R.string.main_dest_first else R.string.main_source_first
        )
        val title = getString(
            when (MainRules.pickTitle(local, profile.direction, profile.access, profile.ftpSecure)) {
                MainRules.PickTitle.DEVICE -> R.string.main_pick_title
                MainRules.PickTitle.SFTP -> R.string.main_pick_sftp
                MainRules.PickTitle.FTPS -> R.string.main_pick_ftps
                MainRules.PickTitle.FTP -> R.string.main_pick_ftp
            }
        )
        BrowserDialog.show(
            activity = this,
            profile = profile,
            local = local,
            title = title,
            startPath = start,
            switchLabel = switchLabel,
            otherPath = otherPath,
            otherMissingMessage = missing,
            onPick = { path ->
                if (isSource) {
                    if (!profile.sources.contains(path)) {
                        profile.sources = profile.sources + path
                    }
                } else {
                    profile.destination = path
                }
                ProfileStore.save(profile)
                refresh()
            },
            onSwitch = { path -> showFolderDialog(profile, !isSource, path) },
            serverRoot = org.rxsync.data.SshPaths.normalize(profile.sshRoot)
        )
    }

    private fun hasStorage(): Boolean = Storage.hasAccess(this)

    /**
     * Запрос доступа к папкам в общей памяти: на Android 11 и новее — системный экран
     * «Доступ ко всем файлам», на Android 10 и ниже — обычный запрос разрешения на память.
     */
    private fun requestStorage() {
        if (Storage.needsAllFiles()) {
            StoragePrompt.open(this) { clearPendingStorage(R.string.main_no_storage) }
        } else {
            Storage.requestLegacy(this, REQ_STORAGE)
        }
    }

    /** Отложенное действие отменено (нет доступа): сбрасываем его и показываем сообщение. */
    private fun clearPendingStorage(message: Int) {
        pendingFolder = null
        pendingStart = null
        pendingBatch = false
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** Возврат с экрана разрешений: доступ появился — продолжаем отложенное действие. */
    private fun resumePending() {
        if (!hasStorage()) return
        val folder = pendingFolder
        val start = pendingStart
        val batch = pendingBatch
        pendingFolder = null
        pendingStart = null
        pendingBatch = false
        when (val action = MainRules.pending(folder, start, batch)) {
            is MainRules.Pending.Folder -> ProfileStore.get(action.profileId)?.let { openFolder(it, action.isSource, null) }
            is MainRules.Pending.Start -> ProfileStore.get(action.profileId)?.let { startSync(it) }
            MainRules.Pending.Batch -> startBatch()
            MainRules.Pending.None -> Unit
        }
    }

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
        private const val REQ_STORAGE = 1
        private const val REQ_NOTIFICATIONS = 3
    }
}
