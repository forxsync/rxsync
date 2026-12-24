package org.rxsync.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.data.SshPaths
import org.rxsync.net.Ssh
import org.rxsync.sync.ArchiveManifest
import org.rxsync.sync.RestoreRunner
import org.rxsync.util.Io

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

    private lateinit var scanStatus: TextView
    private lateinit var archivesBox: LinearLayout
    private lateinit var sourceHint: TextView
    private lateinit var sourceTitle: TextView
    private lateinit var sourceDefault: TextView
    private lateinit var sourcePick: Button
    private lateinit var passLabel: TextView
    private lateinit var passEdit: EditText
    private lateinit var openButton: Button
    private lateinit var summary: TextView
    private lateinit var destView: TextView
    private lateinit var skipBox: CheckBox
    private lateinit var status: TextView
    private lateinit var dlLabel: TextView
    private lateinit var dlBar: ProgressBar
    private lateinit var decLabel: TextView
    private lateinit var decBar: ProgressBar
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var closeButton: Button

    /** Найденный архив: сторона (устройство или сервер), папка и индекс; ключ данных. */
    private class Found(
        val local: Boolean,
        val archiveDir: String,
        val index: RestoreRunner.IndexFile
    ) {
        val name: String = archiveDir.trimEnd('/').substringAfterLast('/')
            .removeSuffix("-Encrypted").ifEmpty { archiveDir }
        var manifest: ArchiveManifest? = null
        var dataKey: ByteArray? = null
    }

    private val found = ArrayList<Found>()
    /** Результат автопоиска (по назначению профиля): не теряется после ручного обзора. */
    private val autoFound = ArrayList<Found>()
    private var selected: Found? = null

    /** Куда восстанавливаем: на устройство (по умолчанию) или на сервер профиля. */
    private var destLocal = true
    private var destDeviceDir: File? = null
    private var destServerPath: String? = null

    private var sLocal: RestoreRunner.Session? = null
    private var sRemote: RestoreRunner.Session? = null

    /** Какой диалог ждёт разрешения на память (см. onRequestPermissionsResult). */
    private var pendingPick = PICK_NONE

    private var scanning = false
    private var running = false
    private var scanSeq = 0
    private val ui = Handler(Looper.getMainLooper())
    private val logText = StringBuilder()

    /** Строка хода восстановления: процент, подпись и вращающаяся метка «процесс идёт». */
    private val spinFrames = arrayOf("|", "/", "—", "\\")
    private var spinFrame = 0
    private var progressPercent = 0
    private var progressText = ""
    /** Имя текущего файла — выводится второй строкой статуса. */
    private var progressName = ""
    /** Ход текущего файла по этапам: скачивание объекта (−1 — не с сервера) и расшифровка. */
    private var progressDownload = -1
    private var progressDecrypt = 0
    private var progressShown = false
    /** Последний подрезанный для показа текст имени и ширина, под которую он считался. */
    private var fittedName = ""
    private var fittedText = ""
    private var fittedFor = -1f
    private val spinTick = object : Runnable {
        override fun run() {
            if (!running) return
            if (progressShown) renderProgress()
            spinFrame = (spinFrame + 1) % spinFrames.size
            ui.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_restore)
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

        scanStatus = findViewById(R.id.restore_scan_status)
        archivesBox = findViewById(R.id.restore_archives)
        sourceHint = findViewById(R.id.restore_source_hint)
        sourceTitle = findViewById(R.id.restore_source_title)
        sourceDefault = findViewById(R.id.restore_source_default)
        sourcePick = findViewById(R.id.restore_source_pick)
        passLabel = findViewById(R.id.restore_pass_label)
        passEdit = findViewById(R.id.restore_password)
        openButton = findViewById(R.id.restore_open)
        summary = findViewById(R.id.restore_summary)
        destView = findViewById(R.id.restore_dest)
        skipBox = findViewById(R.id.restore_skip)
        status = findViewById(R.id.restore_status)
        dlLabel = findViewById(R.id.restore_dl_label)
        dlBar = findViewById(R.id.restore_dl_bar)
        decLabel = findViewById(R.id.restore_dec_label)
        decBar = findViewById(R.id.restore_dec_bar)
        startButton = findViewById(R.id.restore_start)
        stopButton = findViewById(R.id.restore_stop)
        closeButton = findViewById(R.id.restore_close)

        findViewById<TextView>(R.id.restore_profile).text =
            if (noProfile) "Папка на устройстве" else Links.title(profile)
        // Пароль не восстанавливается из сохранённого состояния экрана.
        passEdit.isSaveEnabled = false

        loadDest()
        refreshDest()
        refreshSourceDefault()

        openButton.setOnClickListener { openWithPassword() }
        findViewById<View>(R.id.restore_dest_pick).setOnClickListener { pickDest() }
        sourcePick.setOnClickListener { pickSource() }
        startButton.setOnClickListener { startRestore() }
        stopButton.setOnClickListener { stopRestore() }
        closeButton.setOnClickListener { finish() }

        showKeyBlock(false)
        summary.visibility = View.GONE
        showSource(false, null)
        // Из «Настроек» можно прийти сразу с папкой (или с папкой профиля): тогда ищем в ней.
        val extraDir = intent.getStringExtra(EXTRA_DIR)
        val extraLocal = intent.getBooleanExtra(EXTRA_LOCAL, true)
        if (!extraDir.isNullOrBlank()) {
            if (!extraLocal && !hasServer) {
                startScan()
            } else if (extraLocal && !ensureStorage(PICK_SOURCE)) {
                // Разрешение спросим — поиск пойдёт после ответа (см. onRequestPermissionsResult).
                pendingExtraDir = extraDir
            } else {
                scanFolder(extraLocal, extraDir)
            }
        } else {
            startScan()
        }
    }

    /** Папка, с которой начать после выдачи разрешения на память (из «Настроек»). */
    private var pendingExtraDir: String? = null

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (running) {
            stopRestore()
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        scanSeq++
        val a = sLocal
        val b = sRemote
        sLocal = null
        sRemote = null
        for (s in listOf(a, b)) {
            if (s == null) continue
            s.cancel()
            Io.close { s.close() }
        }
        for (f in found + autoFound) {
            f.dataKey?.let { TransitCrypto.wipe(it) }
            f.dataKey = null
        }
    }

    /** Архив профиля по умолчанию: на устройстве, если назначение не на сервере. */
    private fun archiveSideLocal(): Boolean = profile.direction != Direction.TO_SERVER

    // ---------- сессии (доступ к архиву и к серверу) ----------

    private fun sessionFor(local: Boolean, prompt: Ssh.HostKeyPrompt, log: (String) -> Unit): RestoreRunner.Session {
        if (local) {
            sLocal?.let { return it }
            val s = RestoreRunner.Session(this, profile, prompt, log, true)
            sLocal = s
            return s
        }
        if (!hasServer) throw RestoreRunner.RestoreError("У профиля не настроен сервер")
        sRemote?.let { return it }
        val s = RestoreRunner.Session(this, profile, prompt, log, false)
        sRemote = s
        return s
    }

    // ---------- шаг 1: поиск архивов профиля ----------

    private fun startScan() {
        val cands = RestoreRunner.candidates(profile)
        if (cands.isEmpty()) {
            showNotFound("Зашифрованный архив не найден. Выберите путь к архиву вручную")
            return
        }
        scanning = true
        scanStatus.text = Tr.t("Ищем архив…")
        val prompt = HostKeyPromptUi.create(this)
        val log = { line: String -> appendLog(line) }
        val gen = ++scanSeq
        Thread {
            val newly = ArrayList<Found>()
            var err: String? = null
            try {
                for (c in cands) {
                    val s = sessionFor(c.local, prompt, log)
                    val idx = s.readIndex(c.archiveDir) ?: continue
                    newly.add(makeFound(c.local, c.archiveDir, idx))
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            ui.post {
                if (isFinishing || gen != scanSeq) return@post
                scanning = false
                wipeFound(autoFound)
                autoFound.clear()
                autoFound.addAll(newly)
                found.clear()
                found.addAll(newly)
                if (err != null) {
                    showNotFound("Не удалось проверить архив: $err")
                    status.text = ""
                } else if (found.isEmpty()) {
                    showNotFound("Зашифрованный архив не найден. Выберите путь к архиву вручную")
                } else {
                    scanStatus.text = if (found.size == 1) Tr.t("Найден архив:") else Tr.t("Найдено архивов: ${found.size}. Выберите нужный:")
                    showSource(true, "Или выберите путь к другому архиву вручную")
                    scanningDone()
                }
            }
        }.start()
    }

    /**
     * Архивы в выбранной вручную папке (на устройстве или на сервере). Найденное
     * автопоиском не теряется: если в этой папке архивов нет — возвращается прежний список.
     */
    private fun scanFolder(local: Boolean, folder: String) {
        if (scanning || running) return
        val f = folder.trim()
        if (f.isEmpty()) return
        resetSelection()
        archivesBox.removeAllViews()
        scanning = true
        showSource(false, null)
        scanStatus.text = Tr.t("Ищем архив… в $f")
        status.text = ""
        val prompt = HostKeyPromptUi.create(this)
        val log = { line: String -> appendLog(line) }
        val gen = ++scanSeq
        Thread {
            val newly = ArrayList<Found>()
            var err: String? = null
            try {
                val s = sessionFor(local, prompt, log)
                for ((dir, idx) in archivesIn(s, f)) newly.add(makeFound(local, dir, idx))
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            ui.post {
                if (isFinishing || gen != scanSeq) return@post
                scanning = false
                if (err != null || newly.isEmpty()) {
                    val msg = if (err != null) "Не удалось открыть папку: $err"
                    else "В папке зашифрованных архивов не найдено: $f"
                    wipeFound(newly)
                    // Прежний список (найденный автоматически) возвращаем на место.
                    found.clear()
                    found.addAll(autoFound)
                    selected = null
                    showKeyBlock(false)
                    summary.visibility = View.GONE
                    buildArchiveRows()
                    scanStatus.text = Tr.t(msg)
                    showSource(true, if (found.isEmpty()) null else "Или выберите путь к другому архиву вручную")
                    updateStart()
                    return@post
                }
                found.clear()
                found.addAll(newly)
                scanStatus.text = if (found.size == 1) Tr.t("Найден архив:") else Tr.t("Найдено архивов: ${found.size}. Выберите нужный:")
                showSource(true, "Или выберите путь к другому архиву вручную")
                scanningDone()
            }
        }.start()
    }

    private fun scanningDone() {
        selected = null
        showKeyBlock(false)
        summary.visibility = View.GONE
        updateStart()
        buildArchiveRows()
        if (found.size == 1) select(0)
    }

    /** Папки архивов: сама папка (если это архив) или «*-Encrypted» внутри неё. */
    private fun archivesIn(s: RestoreRunner.Session, folder: String): List<Pair<String, RestoreRunner.IndexFile>> {
        val out = ArrayList<Pair<String, RestoreRunner.IndexFile>>()
        val own = s.readIndex(folder)
        if (own != null) {
            out.add(folder.trimEnd('/') to own)
            return out
        }
        val entries = s.listEntries(folder)
            ?: throw RestoreRunner.RestoreError("Нет доступа к папке: $folder")
        for ((name, isDir) in entries) {
            if (!isDir) continue
            val n = name.removePrefix("./").trimEnd('/')
            if (n.isEmpty() || n == "." || n == ".." || n.contains("/")) continue
            // Архив — папка с индексом `.rxsync-index` (обычно с суффиксом -Encrypted).
            val dir = folder.trimEnd('/') + "/" + n
            val idx = s.readIndex(dir) ?: continue
            out.add(dir to idx)
        }
        return out
    }

    private fun makeFound(local: Boolean, dir: String, idx: RestoreRunner.IndexFile): Found {
        val f = Found(local, dir, idx)
        // Ключ этого устройства: если архив создан здесь, пароль не нужен.
        val key = Secrets.encKey(this, profile.id)
        if (key.size == 32) {
            val text = TransitCrypto.openIndex(idx.bytes, key)
            val m = if (text != null) ArchiveManifest.fromJson(text) else null
            if (m != null) {
                f.manifest = m
                f.dataKey = key.copyOf()
            }
            TransitCrypto.wipe(key)
        }
        return f
    }

    /** Автопоиск ничего не нашёл: подсказка и ручной выбор («Откуда восстановить»). */
    private fun showNotFound(text: String) {
        resetSelection()
        wipeFound(found)
        found.clear()
        archivesBox.removeAllViews()
        scanStatus.text = Tr.t(text)
        showSource(true, null)
        updateStart()
    }

    /** Затирает ключи данных найденных архивов, кроме тех, что ещё в списке [keep]. */
    private fun wipeFound(list: MutableList<Found>) {
        for (f in list) {
            f.dataKey?.let { TransitCrypto.wipe(it) }
            f.dataKey = null
            f.manifest = null
        }
    }

    /** Блок «Откуда восстановить»: заголовок, ссылка на назначение профиля и кнопка «Выбрать папку…». */
    private fun showSource(show: Boolean, hint: String?) {
        val v = if (show) View.VISIBLE else View.GONE
        sourceTitle.visibility = v
        sourcePick.visibility = v
        sourceDefault.visibility = if (show && profile.destination.trim().isNotEmpty()) View.VISIBLE else View.GONE
        val hv = if (show && !hint.isNullOrEmpty()) View.VISIBLE else View.GONE
        sourceHint.visibility = hv
        if (hint != null) sourceHint.text = Tr.t(hint)
    }

    /** Путь к архиву по умолчанию — назначение профиля (просто текст, не ссылка). */
    private fun refreshSourceDefault() {
        val dest = profile.destination.trim()
        if (dest.isEmpty()) return
        sourceDefault.text = if (archiveSideLocal()) dest else Tr.t("Сервер: $dest")
    }

    /** С какой папки начинать ручной обзор: всегда с назначения профиля. */
    private fun sourceStartLocal(): String {
        val dest = profile.destination.trim()
        return if (archiveSideLocal() && dest.isNotEmpty()) dest
        else (Environment.getExternalStorageDirectory()?.absolutePath ?: "/")
    }

    private fun sourceStartServer(): String {
        val dest = profile.destination.trim()
        if (!archiveSideLocal() && dest.isNotEmpty()) return SshPaths.normalize(dest)
        return "/"
    }

    private fun buildArchiveRows() {
        archivesBox.removeAllViews()
        val pal = AppTheme.palette()
        val density = resources.displayMetrics.density
        for ((i, f) in found.withIndex()) {
            val row = TextView(this)
            val mark = if (f === selected) "●" else "○"
            val info = f.manifest?.let { m ->
                " · ${m.entries.size} ${Fmt.files(m.entries.size)} · ${Fmt.bytes(m.entries.sumOf { it.size })}"
            } ?: Tr.t(" · нужен пароль")
            val where = if (f.local) "" else Tr.t(" (сервер)")
            row.text = "$mark ${f.name}$info$where\n    ${f.archiveDir}"
            row.textSize = 14f
            row.setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
            row.setTextColor(if (f === selected) pal.accent else pal.textPrimary)
            row.setOnClickListener {
                if (!running) select(i)
            }
            archivesBox.addView(row)
        }
    }

    private fun select(i: Int) {
        if (i !in found.indices) return
        selected = found[i]
        buildArchiveRows()
        val f = found[i]
        val m = f.manifest
        val key = f.dataKey
        if (m != null && key != null) {
            showKeyBlock(false)
            showSummary(m, f.index.time)
            status.text = ""
        } else {
            showKeyBlock(true)
            summary.visibility = View.VISIBLE
            summary.text = Tr.t("Архив найден. Ключа этого устройства к нему нет — введите пароль архива " +
                "(тот, что задавали при включении шифрования).")
            passEdit.setText("")
        }
        updateStart()
    }

    /** Снимает выбор (ключи найденных архивов остаются, пока список не заменён). */
    private fun resetSelection() {
        selected = null
        showKeyBlock(false)
        summary.visibility = View.GONE
        startButton.isEnabled = false
    }

    /** Блок пароля: подпись, поле и кнопка «Открыть архив». */
    private fun showKeyBlock(show: Boolean) {
        val v = if (show) View.VISIBLE else View.GONE
        passLabel.visibility = v
        passEdit.visibility = v
        openButton.visibility = v
    }

    private fun showSummary(m: ArchiveManifest, indexTime: Long) {
        val bytes = m.entries.sumOf { it.size }
        summary.visibility = View.VISIBLE
        summary.text = Tr.t("В архиве: ${m.entries.size} ${Fmt.files(m.entries.size)} · ${Fmt.bytes(bytes)}") +
            (if (indexTime > 0) Tr.t(" · индекс от ${Fmt.dateTime(indexTime)}") else "")
    }

    private fun openWithPassword() {
        val f = selected ?: return
        val pwd = passEdit.text.toString()
        if (pwd.isEmpty()) {
            Toast.makeText(this, Tr.t("Введите пароль архива"), Toast.LENGTH_SHORT).show()
            return
        }
        if (!openButton.isEnabled) return
        openButton.isEnabled = false
        status.text = Tr.t("Открываем архив…")
        val chars = pwd.toCharArray()
        Thread {
            var m: ArchiveManifest? = null
            var key: ByteArray? = null
            var err: String? = null
            try {
                val res = TransitCrypto.openIndexWithPassword(f.index.bytes, chars)
                if (res == null) {
                    err = "Неверный пароль или индекс архива повреждён."
                } else {
                    val mm = ArchiveManifest.fromJson(res.first)
                    if (mm == null) err = "Индекс архива повреждён."
                    else {
                        m = mm
                        key = res.second
                    }
                }
            } catch (e: Exception) {
                err = "Не удалось открыть архив: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                KeystoreSecret.wipe(chars)
            }
            val mm = m
            val kk = key
            val ee = err
            ui.post {
                if (isFinishing) {
                    kk?.let { TransitCrypto.wipe(it) }
                    return@post
                }
                openButton.isEnabled = true
                if (ee != null) {
                    status.text = Tr.t(ee)
                    kk?.let { TransitCrypto.wipe(it) }
                    return@post
                }
                if (mm != null && kk != null) {
                    f.manifest = mm
                    f.dataKey = kk
                    passEdit.setText("")
                    showKeyBlock(false)
                    showSummary(mm, f.index.time)
                    status.text = ""
                    updateStart()
                }
            }
        }.start()
    }

    // ---------- шаг 2: откуда взять архив вручную ----------

    private fun pickSource() {
        if (archiveSideLocal()) openSourceLocal(sourceStartLocal())
        else if (hasServer) openSourceServer(sourceStartServer())
        else openSourceLocal(sourceStartLocal())
    }

    /** Обзор на устройстве: всегда с назначения профиля (если оно на устройстве) или с корня памяти. */
    private fun openSourceLocal(start: String) {
        if (!ensureStorage(PICK_SOURCE)) return
        BrowserDialog.show(
            activity = this,
            profile = profile,
            local = true,
            title = "Откуда восстановить",
            startPath = start,
            switchLabel = if (hasServer) "Сервер" else null,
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
            title = "Откуда восстановить (сервер)",
            startPath = start.ifBlank { "/" },
            switchLabel = "Устройство",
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
     * Умолчание — /Download/Rxsync на устройстве.
     */
    private fun loadDest() {
        val p = destPrefs()
        val defDir = File(Environment.getExternalStorageDirectory(), "Download/Rxsync")
        destDeviceDir = defDir
        destLocal = true
        val savedSide = p.getString("dest_side_${profile.id}", null)
        val savedLocal = p.getString("dest_device_${profile.id}", null)
        val savedRemote = p.getString("dest_server_${profile.id}", null)
        if (hasServer && savedSide == "server" && !savedRemote.isNullOrBlank()) {
            destLocal = false
            destServerPath = savedRemote
            return
        }
        if (savedSide == "device" && !savedLocal.isNullOrBlank()) {
            val ok = try {
                val f = File(savedLocal)
                f.isDirectory && f.canRead()
            } catch (e: Exception) {
                false
            }
            if (ok) destDeviceDir = File(savedLocal)
        }
    }

    /** Запоминает выбранную папку (устройство или сервер) для следующего раза. */
    private fun saveDest() {
        try {
            val e = destPrefs().edit()
            e.putString("dest_side_${profile.id}", if (destLocal) "device" else "server")
            destDeviceDir?.let { e.putString("dest_device_${profile.id}", it.absolutePath) }
            destServerPath?.let { e.putString("dest_server_${profile.id}", it) }
            e.apply()
        } catch (e: Exception) {
            Diag.warn("RestoreActivity", e)
        }
    }

    private fun refreshDest() {
        destView.text = if (destLocal) {
            destDeviceDir?.absolutePath ?: Tr.t("(не выбрана)")
        } else {
            Tr.t("Сервер: ") + (destServerPath?.ifBlank { null } ?: Tr.t("(папка не выбрана)"))
        }
    }

    private fun updateStart() {
        val f = selected
        val destReady = destLocal || !destServerPath.isNullOrBlank()
        startButton.isEnabled = !running && f?.manifest != null && f?.dataKey != null && destReady
    }

    private fun hasStorage(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    /** Разрешение на память; false — запрос показан, продолжим в onRequestPermissionsResult. */
    private fun ensureStorage(what: Int): Boolean {
        if (hasStorage()) return true
        pendingPick = what
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
            REQ_STORAGE
        )
        return false
    }

    private fun pickDest() {
        if (destLocal) openDestLocal(destDeviceDir?.absolutePath) else openDestServer(destServerPath ?: "/")
    }

    private fun openDestLocal(start: String?) {
        if (!ensureStorage(PICK_DEST)) return
        val st = start?.ifBlank { null }
            ?: (Environment.getExternalStorageDirectory()?.absolutePath ?: "/")
        BrowserDialog.show(
            activity = this,
            profile = profile,
            local = true,
            title = "Куда восстановить",
            startPath = st,
            switchLabel = if (hasServer) "Сервер" else null,
            otherPath = if (hasServer) (destServerPath?.ifBlank { null } ?: "/") else null,
            otherMissingMessage = "",
            onPick = { path ->
                destLocal = true
                destDeviceDir = File(path)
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
            title = "Куда восстановить (сервер)",
            startPath = start.ifBlank { "/" },
            switchLabel = "Устройство",
            otherPath = destDeviceDir?.absolutePath
                ?: (Environment.getExternalStorageDirectory()?.absolutePath ?: "/"),
            otherMissingMessage = "",
            onPick = { path ->
                destLocal = false
                destServerPath = path
                saveDest()
                refreshDest()
                updateStart()
            },
            onSwitch = { path ->
                destLocal = true
                openDestLocal(path)
            },
            serverRoot = SshPaths.normalize(profile.sshRoot)
        )
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE) return
        val what = pendingPick
        pendingPick = PICK_NONE
        if (grantResults.isEmpty() || grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, Tr.t("Без разрешения на память папку не выбрать"), Toast.LENGTH_LONG).show()
            return
        }
        val extra = pendingExtraDir
        pendingExtraDir = null
        if (extra != null) {
            scanFolder(true, extra)
            return
        }
        if (what == PICK_DEST) openDestLocal(destDeviceDir?.absolutePath)
        else if (what == PICK_SOURCE) openSourceLocal(sourceStartLocal())
    }

    // ---------- шаг 4: восстановление ----------

    private fun startRestore() {
        if (running) return
        val f = selected ?: return
        val m = f.manifest ?: return
        val key = f.dataKey ?: return
        if (!destLocal && destServerPath.isNullOrBlank()) {
            Toast.makeText(this, Tr.t("Выберите папку на сервере"), Toast.LENGTH_SHORT).show()
            return
        }
        if (destLocal && destDeviceDir == null) return
        saveDest()
        running = true
        progressShown = false
        progressText = ""
        progressName = ""
        progressDownload = -1
        progressDecrypt = 0
        ui.postDelayed(spinTick, 250)
        startButton.isEnabled = false
        stopButton.isEnabled = true
        stopButton.visibility = View.VISIBLE
        closeButton.visibility = View.GONE
        status.text = Tr.t("Начинаем…")
        val skip = skipBox.isChecked
        val archiveDir = f.archiveDir
        val destIsLocal = destLocal
        val destDir = if (destIsLocal) destDeviceDir else null
        val destPath = if (destIsLocal) null else destServerPath
        val logFile = File(filesDir, "restore_${profile.id}.txt")
        val prompt = HostKeyPromptUi.create(this)
        val listener = object : RestoreRunner.Listener {
            override fun onProgress(p: RestoreRunner.Progress) {
                progressPercent = p.percent
                progressText = if (p.text.isEmpty()) "" else Tr.t(p.text)
                progressName = p.name
                progressDownload = p.download
                progressDecrypt = p.decrypt
                progressShown = true
                ui.post { if (running) renderProgress() }
            }
        }
        Thread {
            var res: RestoreRunner.Result? = null
            var err: String? = null
            try {
                val w = BufferedWriter(OutputStreamWriter(FileOutputStream(logFile, false), "UTF-8"))
                try {
                    val log = { line: String ->
                        appendLog(line)
                        try {
                            w.write(Tr.t(line))
                            w.write("\n")
                            w.flush()
                        } catch (e: Exception) {
                            Diag.warn("RestoreActivity", e)
                        }
                    }
                    log("Восстановление архива $archiveDir")
                    log(if (destIsLocal) "Куда: ${destDir?.absolutePath}" else "Куда: сервер, $destPath")
                    val src = sessionFor(f.local, prompt, log)
                    val up = if (destIsLocal) null else sessionFor(false, prompt, log)
                    res = RestoreRunner.restore(
                        this, src, archiveDir, m, key,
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
            ui.post { finishRestore(ee, r) }
        }.start()
    }

    private fun stopRestore() {
        if (!running) return
        sLocal?.cancel()
        sRemote?.cancel()
        progressShown = false
        status.text = Tr.t("Остановка…")
        stopButton.isEnabled = false
    }

    /** Строка хода: «| 37% · Файл 29 из 35: имя» — метка вращается, пока идёт работа. */
    private fun renderProgress() {
        val mark = spinFrames[spinFrame]
        // Строка статуса всегда двухстрочная: процент и «Файл N из M» в первой, имя файла —
        // во второй. Иначе короткое имя влезает в первую строку, и блок ниже скачет.
        val head = if (progressText.isEmpty()) "$mark  $progressPercent%"
            else "$mark  $progressPercent% · $progressText"
        status.text = if (progressName.isEmpty()) head
            else head + "\n" + fitStatusName(progressName)
        // Две полоски хода текущего файла: скачивание объекта с сервера и расшифровка.
        val dl = progressDownload.coerceIn(-1, 100)
        showStage(dlLabel, dlBar, dl >= 0, Tr.t("Скачивание с сервера"), dl)
        val dec = progressDecrypt.coerceIn(-1, 100)
        showStage(decLabel, decBar, dec >= 0, Tr.t("Расшифровка"), dec)
    }

    /** Имя файла по ширине строки статуса; длинное подрезается посередине «...». */
    private fun fitStatusName(name: String): String {
        val max = status.width - status.totalPaddingLeft - status.totalPaddingRight
        if (max <= 0 || name.isEmpty()) return name
        val width = max.toFloat()
        if (name == fittedName && width == fittedFor) return fittedText
        val paint = status.paint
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
        if (dlLabel.visibility != gone) dlLabel.visibility = gone
        if (dlBar.visibility != gone) dlBar.visibility = gone
        if (decLabel.visibility != gone) decLabel.visibility = gone
        if (decBar.visibility != gone) decBar.visibility = gone
    }

    private fun finishRestore(err: String?, res: RestoreRunner.Result?) {
        running = false
        progressShown = false
        hideStages()
        stopButton.visibility = View.GONE
        stopButton.isEnabled = true
        closeButton.visibility = View.VISIBLE
        updateStart()
        if (err != null) {
            status.text = Tr.t("Ошибка: $err")
            return
        }
        val r = res ?: return
        val parts = ArrayList<String>()
        if (destLocal) {
            parts.add(Tr.t("Восстановлено: ${r.restored} ${Fmt.files(r.restored)} (${Fmt.bytes(r.bytes)})"))
            if (r.skipped > 0) parts.add(Tr.t("пропущено уже имеющихся: ${r.skipped}"))
        } else {
            parts.add(Tr.t("Расшифровано: ${r.restored} ${Fmt.files(r.restored)} (${Fmt.bytes(r.bytes)})"))
            if (!r.stopped) parts.add(Tr.t("передано на сервер файлов: ${r.sent}"))
        }
        if (r.missing > 0) parts.add(Tr.t("не найдено объектов в архиве: ${r.missing}"))
        if (r.failed > 0) parts.add(Tr.t("ошибок: ${r.failed}"))
        if (r.stopped) parts.add(Tr.t("остановлено"))
        val text = parts.joinToString(", ") + "."
        val where = if (destLocal) {
            Tr.t("Папка: ${destDeviceDir?.absolutePath ?: ""}")
        } else {
            Tr.t("Сервер: ${destServerPath ?: ""}")
        }
        status.text = "$text\n$where"
        if (!r.stopped) Toast.makeText(this, Tr.t("Восстановление завершено"), Toast.LENGTH_SHORT).show()
        // Остановка: состояние можно повторить — «Восстановить» снова доступна.
    }

    private fun appendLog(line: String) {
        synchronized(logText) {
            if (logText.length > 64 * 1024) logText.setLength(0)
            logText.append(Tr.t(line)).append('\n')
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "profile_id"
        /** Папка, в которой искать архив (из «Настроек»); без неё — автопоиск по профилю. */
        const val EXTRA_DIR = "dir"
        const val EXTRA_LOCAL = "local"
        private const val ANON_ID = "__device__"
        private const val REQ_STORAGE = 1
        private const val PICK_NONE = 0
        private const val PICK_DEST = 1
        private const val PICK_SOURCE = 2
    }
}
