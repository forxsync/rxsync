package org.rxsync.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.data.Access
import org.rxsync.data.AppSettings
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.sync.LinkedRun
import org.rxsync.sync.NetRule
import org.rxsync.sync.ProfileData
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.ScheduleAlarm
import org.rxsync.sync.SyncOutcome
import org.rxsync.sync.recordOutcome
import java.util.concurrent.ConcurrentHashMap

class MainActivity : ThemedActivity() {

    private lateinit var adapter: ProfileAdapter
    private lateinit var empty: TextView
    /** Профили, которые сейчас идут из этого экрана (для карточки и кнопки «Стоп»). */
    private val running: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Профиль и сторона, ожидающие разрешения на память для обзора папок. */
    private var pendingFolder: Pair<String, Boolean>? = null

    /** Режим правки порядка карточек (⋮ → «Изменить порядок карточек»). */
    private var editMode = false
    /** Порядок карточек на момент входа в правку — для «Отмена». */
    private var orderBeforeEdit: List<String> = emptyList()

    /** Батч: профили запускаются по очереди в одном потоке. */
    private var batchActive = false
    @Volatile
    private var batchCancelled = false
    @Volatile
    private var batchCurrentId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        ProfileStore.init(this)
        Secrets.migrateLegacy(this)
        ScheduleAlarm.reload(this)

        empty = findViewById(R.id.empty)
        val list = findViewById<RecyclerView>(R.id.profiles)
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
                adapter.setProgress(p.id, "Остановка…")
            },
            onFolders = { p, isSource -> openFolder(p, isSource, null) },
            onLong = { p -> showProfileMenu(p) }
        )
        list.adapter = adapter
        attachReorder(list)

        findViewById<View>(R.id.header_cancel).setOnClickListener { exitEditMode(false) }
        findViewById<View>(R.id.header_done).setOnClickListener { exitEditMode(true) }
        findViewById<View>(R.id.batch_start).setOnClickListener { startBatch() }
        findViewById<View>(R.id.batch_stop).setOnClickListener { stopBatch() }
        findViewById<TextView>(R.id.main_menu).setOnClickListener { showMainMenu() }
        findViewById<View>(R.id.add_profile).setOnClickListener {
            // Первый свободный номер: после удаления профилей имена не повторяются.
            val used = ProfileStore.all().map { it.name }.toHashSet()
            var n = 1
            while (used.contains("Профиль $n")) n++
            ProfileStore.save(Profile(id = ProfileStore.newId(), name = "Профиль $n"))
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        maybePromptBackground()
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
            .setTitle("Работа в фоне")
            .setMessage(
                "Android по умолчанию не даёт приложениям работать в фоне: останавливает их, " +
                    "чтобы сэкономить батарею. Из-за этого синхронизация по расписанию может " +
                    "не сработать.\n\n" +
                    "Нажмите «Разрешить» — откроется системное окно. В нём выберите «Разрешить» " +
                    "(или «Не оптимизировать»), а если название пункта другое — найдите Rxsync " +
                    "и разрешите ему работу в фоне.\n\n" +
                    "Это можно сделать и позже: «Настройки» → «Работа в фоне»."
            )
            .setPositiveButton("Разрешить") { _, _ -> BackgroundWork.openAllowScreen(this) }
            .setNegativeButton("Позже", null)
            .show()
    }

    private fun refresh() {
        val items = ProfileStore.all()
        val fixed = adapter.submit(items)
        // Порядок в хранилище с прежних версий мог нарушать правило «ведомый сразу под ведущим».
        if (fixed) ProfileStore.reorder(adapter.orderIds())
        empty.visibility = if (items.isEmpty()) TextView.VISIBLE else TextView.GONE
    }

    private fun showMainMenu() {
        val items = ArrayList<String>()
        if (ProfileStore.all().size > 1) items.add("Изменить порядок карточек")
        items.add("Настройки")
        items.add("О приложении")
        ThemedDialog.Builder(this)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "Изменить порядок карточек" -> enterEditMode()
                    "Настройки" -> startActivity(Intent(this, SettingsActivity::class.java))
                    "О приложении" -> startActivity(Intent(this, AboutActivity::class.java))
                }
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
        if (batchActive || running.isNotEmpty()) {
            Toast.makeText(this, Tr.t("Дождитесь окончания синхронизации"), Toast.LENGTH_SHORT).show()
            return
        }
        val all = ProfileStore.all()
        if (all.size < 2) {
            Toast.makeText(this, Tr.t("Для изменения порядка нужно хотя бы два профиля"), Toast.LENGTH_SHORT).show()
            return
        }
        orderBeforeEdit = all.map { it.id }
        editMode = true
        adapter.editMode = true
        applyEditUi()
        Toast.makeText(this, Tr.t("Держите карточку и перетаскивайте"), Toast.LENGTH_SHORT).show()
    }

    /** Выход из правки: [save] true — оставить новый порядок, false — вернуть прежний. */
    private fun exitEditMode(save: Boolean) {
        if (!editMode) return
        if (!save) ProfileStore.reorder(orderBeforeEdit)
        editMode = false
        adapter.editMode = false
        applyEditUi()
        refresh()
    }

    private fun applyEditUi() {
        val editVis = if (editMode) View.VISIBLE else View.GONE
        val normVis = if (editMode) View.GONE else View.VISIBLE
        findViewById<View>(R.id.batch_start).visibility = normVis
        findViewById<View>(R.id.batch_stop).visibility = normVis
        findViewById<View>(R.id.main_menu).visibility = normVis
        findViewById<View>(R.id.add_profile).visibility = normVis
        findViewById<View>(R.id.header_cancel).visibility = editVis
        findViewById<View>(R.id.header_done).visibility = editVis
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (editMode) {
            exitEditMode(false)
            return
        }
        super.onBackPressed()
    }

    // ---------- запуск синхронизации ----------

    private fun listenerFor(profile: Profile) = object : RsyncRunner.Listener {
        override fun onProgress(percent: Int, speed: String, eta: String, bytes: Long) {
            val parts = ArrayList<String>()
            parts.add("$percent%")
            if (speed.isNotEmpty()) parts.add(speed)
            if (bytes >= 0) parts.add("~" + Fmt.bytes(bytes))
            if (eta.isNotEmpty()) parts.add("~$eta")
            val line = "Синхронизация… " + parts.joinToString(" • ")
            runOnUiThread {
                adapter.setProgress(profile.id, line)
                Notifier.progress(this@MainActivity, profile, line)
            }
        }
    }

    private fun applyOutcome(profile: Profile, outcome: SyncOutcome) {
        // Итог пишется в актуальную версию профиля: пока шла синхронизация, его могли править.
        recordOutcome(profile.id, outcome)
    }

    private fun startSync(profile: Profile) {
        if (!profile.active) {
            Toast.makeText(this, Tr.t("Сначала активируйте профиль в настройках"), Toast.LENGTH_SHORT).show()
            return
        }
        NetRule.denyReason(this)?.let { reason ->
            Toast.makeText(this, Tr.t(reason), Toast.LENGTH_LONG).show()
            return
        }
        if (!hasStorage()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_STORAGE
            )
            return
        }
        if (!running.add(profile.id)) return
        // Профиль мог уже идти по расписанию или в батче — второй запуск не начинаем.
        if (!RsyncRunner.claim(profile.id)) {
            running.remove(profile.id)
            Toast.makeText(this, Tr.t("Синхронизация уже идёт"), Toast.LENGTH_SHORT).show()
            return
        }
        adapter.setRunning(profile.id, true)
        adapter.setProgress(profile.id, "Запуск…")
        Thread {
            try {
                val prompt = HostKeyPromptUi.create(this)
                val outcome = RsyncRunner.run(this, profile, listenerFor(profile), prompt)
                applyOutcome(profile, outcome)
                // После успешного ведущего — связанный профиль.
                val follower = Links.followerOf(profile.id)
                val runFollower = follower != null && LinkedRun.shouldRunAfter(this, outcome, follower) &&
                    RsyncRunner.validate(this, follower) == null && RsyncRunner.claim(follower.id)
                RsyncRunner.release(profile.id)
                runOnUiThread {
                    running.remove(profile.id)
                    adapter.setRunning(profile.id, false)
                    // У пары звук один: итог ведущего показывается молча, звучит итог ведомого.
                    Notifier.result(this, profile, outcome, quiet = runFollower)
                    refresh()
                }
                if (runFollower && follower != null) {
                    running.add(follower.id)
                    try {
                        runOnUiThread {
                            adapter.setRunning(follower.id, true)
                            adapter.setProgress(follower.id, "Запуск…")
                        }
                        val fOutcome = RsyncRunner.run(this, follower, listenerFor(follower), prompt)
                        applyOutcome(follower, fOutcome)
                        runOnUiThread {
                            Notifier.result(this, follower, fOutcome)
                            refresh()
                        }
                    } finally {
                        RsyncRunner.release(follower.id)
                        runOnUiThread {
                            running.remove(follower.id)
                            adapter.setRunning(follower.id, false)
                        }
                    }
                }
            } catch (e: Exception) {
                RsyncRunner.release(profile.id)
                running.remove(profile.id)
                runOnUiThread {
                    adapter.setRunning(profile.id, false)
                    refresh()
                }
            }
        }.start()
    }

    /** Батч: по очереди запускает все настроенные профили. */
    private fun startBatch() {
        if (!hasStorage()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_STORAGE
            )
            return
        }
        if (batchActive || running.isNotEmpty()) {
            Toast.makeText(this, Tr.t("Синхронизация уже идёт"), Toast.LENGTH_SHORT).show()
            return
        }
        NetRule.denyReason(this)?.let { reason ->
            Toast.makeText(this, Tr.t(reason), Toast.LENGTH_LONG).show()
            return
        }
        // Связанные профили в батче отдельно не участвуют: пара запускается как целое.
        val items = ProfileStore.all().filter {
            it.active && RsyncRunner.validate(this, it) == null && it.linkLeaderId.isEmpty()
        }
        if (items.isEmpty()) {
            Toast.makeText(this, Tr.t("Нет настроенных профилей"), Toast.LENGTH_SHORT).show()
            return
        }
        batchActive = true
        batchCancelled = false
        Thread {
            for (p in items) {
                if (batchCancelled) break
                val current = ProfileStore.get(p.id) ?: continue
                if (!current.active || RsyncRunner.validate(this, current) != null) continue
                // Профиль уже идёт (например, по расписанию) — пропускаем.
                if (!RsyncRunner.claim(current.id)) continue
                batchCurrentId = current.id
                runOnUiThread {
                    running.add(current.id)
                    adapter.setRunning(current.id, true)
                    adapter.setProgress(current.id, "Запуск…")
                }
                try {
                    val prompt = HostKeyPromptUi.create(this)
                    val outcome = RsyncRunner.run(this, current, listenerFor(current), prompt)
                    applyOutcome(current, outcome)
                    val follower = if (!batchCancelled) Links.followerOf(current.id) else null
                    val runFollower = follower != null && LinkedRun.shouldRunAfter(this, outcome, follower) &&
                        follower.active && RsyncRunner.validate(this, follower) == null &&
                        RsyncRunner.claim(follower.id)
                    RsyncRunner.release(current.id)
                    runOnUiThread {
                        running.remove(current.id)
                        adapter.setRunning(current.id, false)
                        // У пары звук один: итог ведущего показывается молча, звучит итог ведомого.
                        Notifier.result(this, current, outcome, quiet = runFollower)
                        refresh()
                    }
                    if (runFollower && follower != null) {
                        batchCurrentId = follower.id
                        running.add(follower.id)
                        try {
                            runOnUiThread {
                                adapter.setRunning(follower.id, true)
                                adapter.setProgress(follower.id, "Запуск…")
                            }
                            val fOutcome = RsyncRunner.run(this, follower, listenerFor(follower), prompt)
                            applyOutcome(follower, fOutcome)
                            runOnUiThread {
                                Notifier.result(this, follower, fOutcome)
                                refresh()
                            }
                        } finally {
                            RsyncRunner.release(follower.id)
                            runOnUiThread {
                                running.remove(follower.id)
                                adapter.setRunning(follower.id, false)
                            }
                        }
                        batchCurrentId = null
                    }
                } finally {
                    RsyncRunner.release(current.id)
                    batchCurrentId = null
                }
            }
            runOnUiThread {
                batchActive = false
                batchCancelled = false
                batchCurrentId = null
            }
        }.start()
    }

    private fun stopBatch() {
        batchCancelled = true
        batchCurrentId?.let { RsyncRunner.stop(it) }
        for (id in running.toList()) RsyncRunner.stop(id)
    }

    // ---------- меню профиля (долгий тап) ----------

    private fun showProfileMenu(p: Profile) {
        val items = ArrayList<String>()
        // У связанного профиля клонирования нет: он всегда идёт парой с ведущим.
        if (p.linkLeaderId.isEmpty()) items.add("Клонировать профиль")
        if (RestoreRunner.candidates(p).isNotEmpty()) items.add("Восстановить из архива…")
        items.add(if (p.active) "Деактивировать профиль" else "Активировать профиль")
        items.add("Удалить профиль")
        items.add("Открыть лог")
        ThemedDialog.Builder(this)
            .setTitle(Links.title(p))
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "Клонировать профиль" -> cloneProfile(p)
                    "Восстановить из архива…" -> openRestore(p)
                    "Деактивировать профиль", "Активировать профиль" -> toggleActive(p)
                    "Удалить профиль" -> confirmDelete(p)
                    "Открыть лог" -> openLog(p)
                }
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
            Tr.t(if (p.active) "Профиль активирован" else "Профиль деактивирован"),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun cloneProfile(p: Profile) {
        val follower = Links.followerOf(p.id)
        if (follower != null) {
            ThemedDialog.Builder(this)
                .setTitle("Клонировать профиль")
                .setItems(arrayOf("Клонировать оба профиля", "Только основной профиль")) { _, which ->
                    doClone(p, follower, which == 0)
                }
                .setNegativeButton("Отмена", null)
                .show()
            return
        }
        doClone(p, null, false)
    }

    /** Копия профиля (без итогов прошлых запусков); при [withFollower] — и связанный с ним. */
    private fun doClone(p: Profile, follower: Profile?, withFollower: Boolean) {
        val base = p.name.ifBlank { "Профиль" }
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
            val fBase = follower.name.ifBlank { "Транзит" }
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
        Toast.makeText(this, Tr.t("Профиль клонирован"), Toast.LENGTH_SHORT).show()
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
                .setTitle("Удалить профиль?")
                .setMessage("У профиля «${Links.title(p)}» есть связанный профиль. Можно удалить только основной — связанный останется и станет обычным, — или удалить оба.")
                .setNegativeButton("Отмена", null)
                .setNeutralButton("Отвязать связанный") { _, _ -> deleteProfile(p, follower, deleteFollower = false) }
                .setPositiveButton("Удалить оба") { _, _ -> deleteProfile(p, follower, deleteFollower = true) }
                .show()
            return
        }
        ThemedDialog.Builder(this)
            .setMessage("Удалить профиль «${p.name}»? Пароли тоже будут удалены.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить") { _, _ -> deleteProfile(p, null, false) }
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

    private fun sideLocal(direction: String, isSource: Boolean): Boolean = when (direction) {
        Direction.LOCAL -> true
        Direction.FROM_SERVER -> !isSource
        else -> isSource
    }

    private fun localStart(): String =
        Environment.getExternalStorageDirectory()?.absolutePath ?: "/"

    private fun openFolder(profile: Profile, isSource: Boolean, startOverride: String?) {
        val local = sideLocal(profile.direction, isSource)
        if (local && !hasStorage()) {
            pendingFolder = profile.id to isSource
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_STORAGE
            )
            return
        }
        val remoteDefault = if (profile.access == Access.SFTP) "" else "/"
        val start = startOverride ?: if (isSource) {
            profile.sources.firstOrNull { it.isNotBlank() } ?: (if (local) localStart() else remoteDefault)
        } else {
            profile.destination.ifBlank { if (local) localStart() else remoteDefault }
        }
        showFolderDialog(profile, isSource, start)
    }

    private fun showFolderDialog(profile: Profile, isSource: Boolean, start: String) {
        val local = sideLocal(profile.direction, isSource)
        if (!local && profile.host.isBlank()) {
            Toast.makeText(this, Tr.t("Сначала укажи адрес сервера в профиле"), Toast.LENGTH_SHORT).show()
            return
        }
        val localMode = profile.direction == Direction.LOCAL
        val otherLocal = sideLocal(profile.direction, !isSource)
        val switchLabel = when {
            localMode -> if (isSource) "Папка назначения" else "Папка источника"
            otherLocal -> "Устройство"
            else -> "Сервер"
        }
        val otherPath = if (isSource) {
            profile.destination.ifBlank { null }
        } else {
            profile.sources.firstOrNull { it.isNotBlank() }
        }
        val missing = if (isSource) {
            "Сначала выберите папку назначения в настройках профиля"
        } else {
            "Сначала выберите папку источника в настройках профиля"
        }
        val title = when {
            local || localMode -> "Выбор папки"
            profile.access == Access.SFTP -> "Папка на сервере (SFTP)"
            profile.ftpSecure -> "Папка на сервере (FTPS)"
            else -> "Папка на сервере (FTP)"
        }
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

    private fun hasStorage(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE) return
        val pending = pendingFolder
        pendingFolder = null
        if (pending == null) {
            refresh()
            return
        }
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            val p = ProfileStore.get(pending.first)
            if (p != null) openFolder(p, pending.second, null)
        } else {
            Toast.makeText(this, Tr.t("Без разрешения на память папки не показать"), Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val REQ_STORAGE = 1
    }
}
