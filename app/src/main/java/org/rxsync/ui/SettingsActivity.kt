package org.rxsync.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.rxsync.app.R
import org.rxsync.crypto.BackupCrypto
import org.rxsync.data.AndroidBackupStore
import org.rxsync.data.AppSettings
import org.rxsync.data.Backup
import org.rxsync.data.BackupFormatException
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Schedule
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.ScheduleAlarm

/**
 * Экран «Настройки»: уведомления и экспорт/импорт настроек приложения и профилей.
 */
class SettingsActivity : ThemedActivity() {

    private lateinit var setNotifications: CheckBox
    private lateinit var setSilent: CheckBox
    private lateinit var sysNotif: TextView

    private lateinit var setEncrypt: CheckBox
    private lateinit var setPassword: EditText
    private lateinit var setPassword2: EditText
    private lateinit var setWithPasswords: CheckBox
    private lateinit var setSshKeys: CheckBox
    private lateinit var setSshAll: CheckBox
    private lateinit var exportDir: TextView

    private lateinit var setBgStatus: TextView

    private lateinit var setWifiOnly: CheckBox
    private lateinit var setWifiBlock: View
    private lateinit var setWifiSsidOnly: CheckBox
    private lateinit var setWifiSsids: EditText

    private lateinit var setSchedEnabled: CheckBox
    private lateinit var setSchedBlock: View
    private lateinit var setSchedRows: LinearLayout
    /** Общее время запуска (оно одно; разные расписания — у профилей, «Своё расписание»). */
    private var schedRow: Schedule.Row = Schedule.Row()

    /** Идёт загрузка значений в элементы — слушатели не сохраняют настройки. */
    private var loading = false

    /** Акцент и выбранная тема на момент постройки экрана: при их смене экран пересоздаётся. */
    private var uiAccent = 0
    private var uiChoice = -1

    /** Открыт системный выбор папки/файла: пароль при уходе с экрана не стираем. */
    private var pickerActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        ProfileStore.init(this)

        setNotifications = findViewById(R.id.set_notifications)
        setSilent = findViewById(R.id.set_silent)
        sysNotif = findViewById(R.id.set_sys_notif)

        setEncrypt = findViewById(R.id.set_encrypt)
        setPassword = findViewById(R.id.set_password)
        setPassword2 = findViewById(R.id.set_password2)
        setWithPasswords = findViewById(R.id.set_with_passwords)
        setSshKeys = findViewById(R.id.set_ssh_keys)
        setSshAll = findViewById(R.id.set_ssh_all)
        exportDir = findViewById(R.id.set_export_dir)

        setBgStatus = findViewById(R.id.set_bg_status)
        findViewById<View>(R.id.set_bg_allow).setOnClickListener { BackgroundWork.openAllowScreen(this) }

        setWifiOnly = findViewById(R.id.set_wifi_only)
        setWifiBlock = findViewById(R.id.set_wifi_block)
        setWifiSsidOnly = findViewById(R.id.set_wifi_ssid_only)
        setWifiSsids = findViewById(R.id.set_wifi_ssids)

        setSchedEnabled = findViewById(R.id.set_sched_enabled)
        setSchedBlock = findViewById(R.id.set_sched_block)
        setSchedRows = findViewById(R.id.set_sched_rows)
        schedRow = ScheduleAlarm.generalRow(this)

        // Пароль не восстанавливается из сохранённого состояния (поворот экрана и т.п.).
        setPassword.isSaveEnabled = false
        setPassword2.isSaveEnabled = false

        findViewById<View>(R.id.settings_close).setOnClickListener { finish() }
        setupLanguage()

        InfoTipUi.attach(this, SettingsTips.ALL)

        loading = true
        setEncrypt.isChecked = true
        setWithPasswords.isChecked = true
        setSshKeys.isChecked = false
        setSshAll.isChecked = false
        loading = false

        setNotifications.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setNotificationsEnabled(this, checked)
            setSilent.isEnabled = checked
            if (!checked) Notifier.cancelAll(this)
        }
        setSilent.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setNotificationsSilent(this, checked)
        }
        sysNotif.setOnClickListener { openSystemNotificationSettings() }

        setEncrypt.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            if (!checked) {
                setWithPasswords.isChecked = false
                setSshKeys.isChecked = false
            } else {
                setWithPasswords.isChecked = true
            }
            updateEncryptUi()
        }
        setSshKeys.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            if (!checked) setSshAll.isChecked = false
            updateEncryptUi()
        }
        setWifiOnly.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setWifiOnly(this, checked)
            updateWifiUi()
        }
        setWifiSsidOnly.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            // Имя сети Wi-Fi Android даёт прочитать только с разрешением на геолокацию.
            if (checked && !hasLocation()) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    REQ_LOCATION
                )
                return@setOnCheckedChangeListener
            }
            AppSettings.setWifiSsidOnly(this, checked)
            updateWifiUi()
        }
        setWifiSsids.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (loading) return
                AppSettings.setWifiSsids(this@SettingsActivity, s?.toString() ?: "")
            }
        })

        setSchedEnabled.setOnCheckedChangeListener { btn, checked ->
            if (loading) return@setOnCheckedChangeListener
            if (checked) {
                AppSettings.setScheduleEnabled(this, true)
                updateScheduleUi()
                ScheduleAlarm.reload(this)
                return@setOnCheckedChangeListener
            }
            val linked = linkedProfiles()
            if (linked.isEmpty()) {
                AppSettings.setScheduleEnabled(this, false)
                updateScheduleUi()
                ScheduleAlarm.reload(this)
                return@setOnCheckedChangeListener
            }
            var confirmed = false
            val dlg = ThemedDialog.Builder(this)
                .setTitle("Выключить синхронизацию по расписанию?")
                .setMessage(
                    Tr.t("От расписания в общих настройках зависят профили: ") + profileNames(linked) +
                        Tr.t(" (у них включено «Запускать профиль по расписанию» и выбрано «Как в общих настройках»).\n\n" +
                            "У этих профилей время сохранится как «Своё расписание» (") +
                        Tr.t(Schedule.describeRow(schedRow)) + Tr.t("), и они продолжат запускаться по нему, " +
                            "уже не завися от общих настроек.")
                )
                .setPositiveButton("Выключить") { _, _ ->
                    confirmed = true
                    detachLinked(linked)
                    AppSettings.setScheduleEnabled(this, false)
                    updateScheduleUi()
                    ScheduleAlarm.reload(this)
                }
                .setNegativeButton("Отмена", null)
                .create()
            dlg.setOnDismissListener {
                if (!confirmed) {
                    loading = true
                    setSchedEnabled.isChecked = true
                    loading = false
                    updateScheduleUi()
                }
            }
            dlg.show()
        }

        exportDir.setOnClickListener { pickExportDir() }
        findViewById<View>(R.id.set_export_pick).setOnClickListener { pickExportDir() }
        findViewById<View>(R.id.set_export_btn).setOnClickListener { onExportClick() }
        findViewById<View>(R.id.set_import_pick).setOnClickListener { pickImportFile() }
        findViewById<View>(R.id.set_restore_row).setOnClickListener { showDecryptChoice() }

        uiAccent = AppTheme.palette().accent
        uiChoice = AppTheme.choice(this, AppTheme.resolvedKind(this))
        bind()
        rebuildAppearance()
    }

    /** Блок «Выбор языка» в самом верху настроек: «Как в системе», «Русский», «Китайский», «Английский». */
    private fun setupLanguage() {
        val title = findViewById<TextView>(R.id.set_lang_title)
        title.text = Lang.blockTitle()
        val spinner = findViewById<ThemedSpinner>(R.id.set_lang_spinner)
        spinner.adapter = AppTheme.spinnerAdapter(
            this, Lang.ORDER.map { Lang.itemLabel(it) }
        )
        val cur = Lang.ORDER.indexOf(Lang.selected(this)).coerceAtLeast(0)
        spinner.setSelection(cur)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val code = Lang.ORDER.getOrNull(position) ?: return
                if (Lang.selected(this@SettingsActivity) == code) return
                Lang.set(this@SettingsActivity, code)
                AppTheme.refresh(this@SettingsActivity)
                // Язык сменился — пересобираем экран целиком на новом языке.
                recreate()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
    }

    /** Блок «Внешний вид»: тема, готовая тема, сброс и поправки. */
    private fun rebuildAppearance() {
        val box = findViewById<LinearLayout>(R.id.set_appearance_box) ?: return
        AppearanceSettingsUi.build(this, box) { rebuild ->
            AppTheme.refresh(this)
            // Акцент или тема сменились: часть видов (галки, кнопки, шапка) уже создана
            // со старым цветом из разметки — пересоздаём экран целиком.
            if (rebuild && (AppTheme.palette().accent != uiAccent ||
                    AppTheme.choice(this, AppTheme.resolvedKind(this)) != uiChoice)) {
                recreate()
                return@build
            }
            applyBackground()
            applyShadowsToContent()
            if (rebuild) {
                rebuildAppearance()
                applyShadowsToContent()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateSysNotifLink()
        updateDirLabel()
        updateBackgroundUi()
    }

    override fun onStop() {
        super.onStop()
        if (!pickerActive) clearPassword()
    }

    override fun onDestroy() {
        super.onDestroy()
        clearPassword()
    }

    private fun bind() {
        loading = true
        val notif = AppSettings.notificationsEnabled(this)
        setNotifications.isChecked = notif
        setSilent.isChecked = AppSettings.notificationsSilent(this)
        setSilent.isEnabled = notif
        setWifiOnly.isChecked = AppSettings.wifiOnly(this)
        setWifiSsidOnly.isChecked = AppSettings.wifiSsidOnly(this)
        setWifiSsids.setText(AppSettings.wifiSsids(this))
        setSchedEnabled.isChecked = AppSettings.scheduleEnabled(this)
        schedRow = ScheduleAlarm.generalRow(this)
        loading = false
        updateWifiUi()
        updateScheduleUi()
        if (!notif) Notifier.cancelAll(this)
        updateEncryptUi()
        updateDirLabel()
        updateSysNotifLink()
    }

    /** Строки расписания показываются, только когда синхронизация по расписанию включена. */
    private fun updateScheduleUi() {
        val on = setSchedEnabled.isChecked
        setSchedBlock.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) {
            setSchedRows.removeAllViews()
            return
        }
        val one = mutableListOf(schedRow)
        ScheduleEditorUi.build(this, setSchedRows, one) { onGeneralRowChange(one[0]) }
    }

    /** Блок SSID показывается при включённом «Только по Wi-Fi»; поле — при «Только указанные SSID». */
    private fun updateWifiUi() {
        val on = setWifiOnly.isChecked
        setWifiBlock.visibility = if (on) View.VISIBLE else View.GONE
        val ssidOn = on && setWifiSsidOnly.isChecked
        setWifiSsidOnly.isEnabled = on
        setWifiSsids.isEnabled = ssidOn
    }

    private fun hasLocation(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RESTORE_STORAGE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pickRestoreFolder()
            } else {
                Toast.makeText(this, Tr.t("Без разрешения на память папку не выбрать"), Toast.LENGTH_LONG).show()
            }
            return
        }
        if (requestCode != REQ_LOCATION) return
        val granted = hasLocation()
        loading = true
        setWifiSsidOnly.isChecked = granted
        loading = false
        AppSettings.setWifiSsidOnly(this, granted)
        if (!granted) {
            Toast.makeText(this, Tr.t("Без разрешения на геолокацию имя сети Wi-Fi не прочитать"), Toast.LENGTH_LONG).show()
        }
        updateWifiUi()
    }

    /** Профили, которые берут время из общих настроек («Как в общих настройках»). */
    private fun linkedProfiles(): List<Profile> =
        ProfileStore.all().filter { it.schedEnabled && !it.schedOwn }

    private fun profileNames(list: List<Profile>): String =
        list.joinToString(", ") { "«" + it.name.ifBlank { "(без имени)" } + "»" }

    /** Отвязывает профили от общего расписания: их время сохраняется как «Своё расписание». */
    private fun detachLinked(list: List<Profile>) {
        val old = Schedule.format(listOf(schedRow))
        for (p in list) {
            p.schedOwn = true
            p.schedRows = old
            ProfileStore.save(p)
        }
    }

    /** Новое общее время: если от него зависят профили — сначала предупредить и сохранить их время. */
    private fun onGeneralRowChange(newRow: Schedule.Row) {
        if (newRow == schedRow) return
        val linked = linkedProfiles()
        if (linked.isEmpty()) {
            applyGeneralRow(newRow)
            return
        }
        var confirmed = false
        val dlg = ThemedDialog.Builder(this)
            .setTitle("Изменить общее расписание?")
            .setMessage(
                Tr.t("От расписания в общих настройках зависят профили: ") + profileNames(linked) +
                    Tr.t(" (у них включено «Запускать профиль по расписанию» и выбрано «Как в общих настройках»).\n\n" +
                        "У этих профилей время сохранится как «Своё расписание» (") +
                    Tr.t(Schedule.describeRow(schedRow)) + Tr.t(") и больше не будет зависеть от общих настроек. " +
                        "Новое общее время (") + Tr.t(Schedule.describeRow(newRow)) + Tr.t(") к ним не применится.")
            )
            .setPositiveButton("Продолжить") { _, _ ->
                confirmed = true
                detachLinked(linked)
                applyGeneralRow(newRow)
            }
            .setNegativeButton("Отмена", null)
            .create()
        dlg.setOnDismissListener {
            if (!confirmed) updateScheduleUi()
        }
        dlg.show()
    }

    private fun applyGeneralRow(row: Schedule.Row) {
        schedRow = row
        AppSettings.setScheduleRows(this, Schedule.format(listOf(row)))
        updateScheduleUi()
        ScheduleAlarm.reload(this)
    }

    private fun updateEncryptUi() {
        val enc = setEncrypt.isChecked
        setPassword.isEnabled = enc
        setPassword2.isEnabled = enc
        setWithPasswords.isEnabled = enc
        setSshKeys.isEnabled = enc
        setSshAll.isEnabled = enc && setSshKeys.isChecked
    }

    private fun clearPassword() {
        if (!::setPassword.isInitialized) return
        if (setPassword.text.isNotEmpty()) setPassword.setText("")
        if (setPassword2.text.isNotEmpty()) setPassword2.setText("")
    }

    private fun updateDirLabel() {
        val saved = AppSettings.exportDir(this)
        if (saved.isEmpty()) {
            exportDir.text = Tr.t("Место не выбрано")
            return
        }
        val uri = Uri.parse(saved)
        val seg = uri.lastPathSegment ?: saved
        val name = if (seg.contains(':')) seg.substringAfter(':') else seg
        exportDir.text = name.ifBlank { Tr.t("Выбранная папка") }
    }

    // ---------- системные уведомления ----------

    /** Статус справа от кнопки «Разрешить»: «Разрешено» или «Запрещено». */
    private fun updateBackgroundUi() {
        val ok = BackgroundWork.allowed(this)
        val pal = AppTheme.palette()
        setBgStatus.text = Tr.t(if (ok) "Разрешено" else "Запрещено")
        setBgStatus.setTextColor(if (ok) pal.ok else pal.accent)
    }

    private fun updateSysNotifLink() {
        val enabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        sysNotif.visibility = if (enabled) View.GONE else View.VISIBLE
    }

    private fun openSystemNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= 26) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, Tr.t("Не удалось открыть системные настройки"), Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- выбор папки экспорта ----------

    private fun pickExportDir() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        startPicker(intent, REQ_DIR)
    }

    private fun startPicker(intent: Intent, requestCode: Int) {
        pickerActive = true
        try {
            startActivityForResult(intent, requestCode)
        } catch (e: Exception) {
            pickerActive = false
            Toast.makeText(this, Tr.t("Не удалось открыть системный выбор файлов"), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        pickerActive = false
        val uri = if (resultCode == RESULT_OK) data?.data else null
        when (requestCode) {
            REQ_DIR -> {
                if (uri == null) return
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    // Не все провайдеры дают постоянный доступ — тогда хватит разового.
                }
                AppSettings.setExportDir(this, uri.toString())
                updateDirLabel()
            }
            REQ_IMPORT_FILE -> {
                if (uri != null) handleImportFile(uri)
            }
        }
    }

    // ---------- экспорт ----------

    private fun onExportClick() {
        val encrypt = setEncrypt.isChecked
        if (encrypt) {
            val pw = setPassword.text.toString()
            if (pw.length < 8) {
                Toast.makeText(this, Tr.t("Пароль должен быть не менее 8 знаков"), Toast.LENGTH_LONG).show()
                setPassword.requestFocus()
                return
            }
            if (setPassword2.text.toString() != pw) {
                Toast.makeText(this, Tr.t("Пароли не совпадают"), Toast.LENGTH_LONG).show()
                setPassword2.requestFocus()
                return
            }
        }
        if (AppSettings.exportDir(this).isEmpty()) {
            Toast.makeText(this, Tr.t("Сначала выбери место сохранения"), Toast.LENGTH_SHORT).show()
            pickExportDir()
            return
        }
        if (!encrypt) {
            ThemedDialog.Builder(this)
                .setTitle("Шифрование выключено")
                .setMessage("Шифрование выключено — архив не будет зашифрован. Пароли в него не попадут.")
                .setPositiveButton("Сохранить без шифрования") { _, _ -> askFileName() }
                .setNegativeButton("Отмена", null)
                .show()
            return
        }
        if (setSshKeys.isChecked) {
            ThemedDialog.Builder(this)
                .setTitle("Экспорт с ключами SSH")
                .setMessage(
                    "В файл попадут приватные ключи SSH. Файл вместе с паролем даёт доступ ко всем " +
                        "серверам, где эти ключи используются. Храни файл и пароль отдельно друг от друга."
                )
                .setPositiveButton("Продолжить") { _, _ -> askFileName() }
                .setNegativeButton("Отмена", null)
                .show()
            return
        }
        askFileName()
    }

    private fun askFileName() {
        val encrypt = setEncrypt.isChecked
        val edit = EditText(this)
        edit.setSingleLine(true)
        edit.setText(defaultFileName(encrypt))
        val box = FrameLayout(this)
        val pad = (20 * resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(edit)
        ThemedDialog.Builder(this)
            .setTitle("Имя файла")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                var name = edit.text.toString().trim()
                if (name.isEmpty()) name = defaultFileName(encrypt)
                val ext = if (encrypt) "." + Backup.EXT_ENCRYPTED else "." + Backup.EXT_PLAIN
                if (!name.endsWith(ext)) name += ext
                doExport(
                    name, encrypt, encrypt && setWithPasswords.isChecked,
                    encrypt && setSshKeys.isChecked, setSshAll.isChecked
                )
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun defaultFileName(encrypted: Boolean): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val ext = if (encrypted) Backup.EXT_ENCRYPTED else Backup.EXT_PLAIN
        return "rxsync-backup-$stamp.$ext"
    }

    private fun doExport(
        fileName: String,
        encrypt: Boolean,
        withPasswords: Boolean,
        withKeys: Boolean,
        allKeys: Boolean
    ) {
        val dirUri = Uri.parse(AppSettings.exportDir(this))
        val password = if (encrypt) setPassword.text.toString().toCharArray() else null
        Thread {
            try {
                val json = Backup.build(AndroidBackupStore(this), withPasswords, withKeys, allKeys)
                val plain = json.toByteArray(Charsets.UTF_8)
                val bytes: ByteArray = if (password != null) {
                    BackupCrypto.encrypt(plain, password).also { java.util.Arrays.fill(plain, 0) }
                } else {
                    plain
                }
                writeToTree(dirUri, fileName, bytes)
                runOnUiThread {
                    if (encrypt) clearPassword()
                    Toast.makeText(this, Tr.t("Файл сохранён: $fileName"), Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                runOnUiThread { showError("Не удалось сохранить файл: $msg") }
            }
        }.start()
    }

    private fun writeToTree(tree: Uri, name: String, bytes: ByteArray) {
        val resolver = contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            tree, DocumentsContract.getTreeDocumentId(tree)
        )
        val mime = if (name.endsWith("." + Backup.EXT_PLAIN)) "application/json" else "application/octet-stream"
        val doc = DocumentsContract.createDocument(resolver, parent, mime, name)
            ?: throw IOException("не удалось создать файл в выбранной папке")
        val out = resolver.openOutputStream(doc, "wt")
            ?: throw IOException("не удалось открыть файл для записи")
        out.use { it.write(bytes) }
    }

    // ---------- импорт ----------

    private fun pickImportFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        // На Android 8+ открываем папку последнего сохранения (если она была выбрана).
        if (Build.VERSION.SDK_INT >= 26) {
            val saved = AppSettings.exportDir(this)
            if (saved.isNotEmpty()) {
                try {
                    val tree = Uri.parse(saved)
                    val dirDoc = DocumentsContract.buildDocumentUriUsingTree(
                        tree, DocumentsContract.getTreeDocumentId(tree)
                    )
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, dirDoc)
                } catch (ignored: Exception) {
                    // Папка откроется без перехода к последней — не критично.
                }
            }
        }
        startPicker(intent, REQ_IMPORT_FILE)
    }

    private fun handleImportFile(uri: Uri) {
        Thread {
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { readLimited(it, MAX_FILE) }
                    ?: throw BackupFormatException(Backup.NOT_BACKUP)
                val encrypted = bytes.size >= 4 &&
                    bytes[0] == 'R'.code.toByte() && bytes[1] == 'X'.code.toByte() &&
                    bytes[2] == 'S'.code.toByte() && bytes[3] == 'B'.code.toByte()
                runOnUiThread {
                    if (encrypted) askImportPassword(bytes) else parsePlain(bytes)
                }
            } catch (e: BackupFormatException) {
                runOnUiThread { showError(e.message ?: Backup.NOT_BACKUP) }
            } catch (e: Exception) {
                runOnUiThread { showError(Backup.NOT_BACKUP) }
            }
        }.start()
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > limit) throw BackupFormatException(Backup.NOT_BACKUP)
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun askImportPassword(bytes: ByteArray) {
        val edit = EditText(this)
        edit.setSingleLine(true)
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        // Явно прячем ввод звёздочками: на части прошивок одного inputType мало.
        edit.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
        edit.hint = Tr.t("Пароль к файлу")
        val box = FrameLayout(this)
        val pad = (20 * resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(edit)
        ThemedDialog.Builder(this)
            .setTitle("Файл зашифрован")
            .setMessage("Введи пароль, которым был зашифрован файл.")
            .setView(box)
            .setPositiveButton("Далее") { _, _ ->
                val pw = edit.text.toString()
                if (pw.isEmpty()) {
                    Toast.makeText(this, Tr.t("Пароль не введён"), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                decryptAndParse(bytes, pw.toCharArray())
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun decryptAndParse(bytes: ByteArray, password: CharArray) {
        Thread {
            try {
                // decrypt затирает переданный массив пароля.
                val plain = BackupCrypto.decrypt(bytes, password)
                val text = String(plain, Charsets.UTF_8)
                java.util.Arrays.fill(plain, 0)
                val data = Backup.parse(text)
                runOnUiThread { showImportDialog(data, encrypted = true) }
            } catch (e: BackupCrypto.BadPassword) {
                runOnUiThread { showError("Неверный пароль или файл повреждён") }
            } catch (e: BackupFormatException) {
                runOnUiThread { showError(e.message ?: Backup.NOT_BACKUP) }
            } catch (e: Exception) {
                runOnUiThread { showError(e.message ?: Backup.NOT_BACKUP) }
            }
        }.start()
    }

    private fun parsePlain(bytes: ByteArray) {
        try {
            val text = String(bytes, Charsets.UTF_8)
            val data = Backup.parse(text)
            showImportDialog(data, encrypted = false)
        } catch (e: BackupFormatException) {
            showError(e.message ?: Backup.NOT_BACKUP)
        } catch (e: Exception) {
            showError(Backup.NOT_BACKUP)
        }
    }

    private fun showImportDialog(data: Backup.Data, encrypted: Boolean) {
        val view = layoutInflater.inflate(R.layout.dialog_import, null)
        val profilesGroup = view.findViewById<RadioGroup>(R.id.import_profiles_group)
        val profilesReplace = view.findViewById<android.widget.RadioButton>(R.id.import_profiles_replace)
        val settingsReplace = view.findViewById<android.widget.RadioButton>(R.id.import_settings_replace)
        val warn = view.findViewById<TextView>(R.id.import_warn)
        val haveProfiles = ProfileStore.all().isNotEmpty()

        fun updateWarn() {
            val replace = profilesReplace.isChecked
            val parts = ArrayList<String>()
            if (!encrypted) {
                if (replace) {
                    parts.add("Этот файл не зашифрован и не содержит паролей, все текущие профили будут удалены и пароли необходимо будет ввести заново")
                } else {
                    parts.add("Этот файл не зашифрован и не содержит паролей — пароли необходимо будет ввести заново")
                }
            } else if (replace && !data.hasPasswords && data.profiles.isNotEmpty()) {
                parts.add("В файле нет паролей — после замены их необходимо будет ввести заново")
            }
            if (replace && haveProfiles) {
                parts.add("Текущие профили будут удалены без возможности восстановления")
            }
            parts.add("Импорт меняет доверенные ключи SSH-серверов и сертификаты FTPS — импортируй только файл, которому доверяешь")
            warn.text = parts.joinToString("\n\n") { Tr.t(it) }
            warn.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
        }

        profilesGroup.setOnCheckedChangeListener { _, _ -> updateWarn() }
        updateWarn()

        ThemedDialog.Builder(this)
            .setTitle("Импорт настроек")
            .setView(view)
            .setPositiveButton("Применить") { _, _ ->
                doApply(data, profilesReplace.isChecked, settingsReplace.isChecked)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun doApply(data: Backup.Data, replaceProfiles: Boolean, replaceSettings: Boolean) {
        Thread {
            try {
                val res = Backup.apply(AndroidBackupStore(this), data, replaceProfiles, replaceSettings)
                runOnUiThread {
                    bind()
                    ScheduleAlarm.reload(this)
                    var text = "Настройки применены. Профилей импортировано: ${res.profiles}"
                    if (res.passwordFailed.isNotEmpty()) {
                        text += "\n\nНе удалось сохранить пароли: " +
                            res.passwordFailed.joinToString(", ") +
                            " — введите их в этих профилях заново."
                    }
                    Toast.makeText(this, Tr.t(text), Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                runOnUiThread { showError("Не удалось применить настройки: $msg") }
            }
        }.start()
    }

    // ---------- восстановление зашифрованных данных ----------

    /**
     * Окно «Выберите данные для расшифровки»: архивы шифрующих профилей, другие пути
     * из профилей (назначения и источники), папка на устройстве и подсказка.
     */
    private fun showDecryptChoice() {
        val profiles = ProfileStore.all()
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt().coerceAtLeast(1)
        val pal = AppTheme.palette()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val pad = dp(16)
        box.setPadding(pad, dp(6), pad, dp(6))
        var dlg: android.app.AlertDialog? = null

        fun label(text: String, size: Float, color: Int, bold: Boolean, top: Int) {
            val tv = TextView(this)
            tv.text = Tr.t(text)
            tv.textSize = size
            tv.setTextColor(color)
            if (bold) tv.setTypeface(tv.typeface, android.graphics.Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(top)
            tv.layoutParams = lp
            box.addView(tv)
        }

        fun item(title: String, where: String?, onClick: () -> Unit) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(0, dp(8), 0, dp(8))
            try {
                val out = TypedValue()
                if (theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
                    row.setBackgroundResource(out.resourceId)
                }
            } catch (ignored: Exception) {
                // Фон строки по умолчанию, если тема не задала атрибут.
            }
            val t = TextView(this)
            t.text = Tr.t(title)
            t.textSize = 15f
            t.setTextColor(pal.accent)
            row.addView(t)
            if (!where.isNullOrEmpty()) {
                val w = TextView(this)
                w.text = Tr.t(where)
                w.textSize = 12f
                w.setTypeface(android.graphics.Typeface.MONOSPACE)
                w.setTextColor(pal.textSecondary)
                row.addView(w)
            }
            row.setOnClickListener {
                dlg?.dismiss()
                onClick()
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            row.layoutParams = lp
            box.addView(row)
        }

        // 1. Архивы шифрующих профилей.
        label("Архивы шифрующих профилей", 14f, pal.textPrimary, true, 4)
        var anyArchive = false
        for (p in profiles) {
            if (!p.encrypt) continue
            for (c in RestoreRunner.candidates(p)) {
                anyArchive = true
                val title = Links.title(p) + (if (p.active) "" else Tr.t(" (неактивен)"))
                val where = c.archiveDir + (if (c.local) "" else Tr.t("  (сервер)"))
                item(title, where) { openRestoreProfile(p.id) }
            }
        }
        if (!anyArchive) {
            label("Шифрующих профилей нет. Архив может лежать в папке из списка ниже или на устройстве.",
                12f, pal.textSecondary, false, 4)
        }

        // 2. Другие пути из профилей: назначения и источники.
        class PathRow(val title: String, val where: String, val open: () -> Unit)
        val otherRows = ArrayList<PathRow>()
        val seen = HashSet<String>()
        fun addPath(p: Profile, title: String, path: String, remote: Boolean) {
            val key = (if (remote) "s|" else "l|") + path
            if (path.isBlank() || !seen.add(key)) return
            val where = path + (if (remote) Tr.t("  (сервер)") else "")
            otherRows.add(PathRow(title, where) { openRestoreAt(p.id, path, !remote) })
        }
        for (p in profiles) {
            val title = Links.title(p) + (if (p.active) "" else Tr.t(" (неактивен)"))
            val dest = p.destination.trim()
            if (dest.isNotEmpty()) {
                addPath(p, Tr.t("$title — назначение"), dest, p.direction != Direction.LOCAL)
            }
            for (src in Links.sources(p)) {
                if (src.isBlank()) continue
                val remote = p.linkLeaderId.isEmpty() && p.direction == Direction.FROM_SERVER
                addPath(p, Tr.t("$title — источник"), src.trim(), remote)
            }
        }
        if (otherRows.isNotEmpty()) {
            label("Другие пути из профилей", 14f, pal.textPrimary, true, 14)
            for (r in otherRows) item(r.title, r.where, r.open)
        }

        // 3. Папка на устройстве.
        label("Папка на устройстве", 14f, pal.textPrimary, true, 14)
        item("Выбрать папку…", "Поиск архивов (*-Encrypted) в выбранной папке", {
            pickRestoreFolder()
        })

        // 4. Подсказка.
        label(
            "Архив с сетевого ресурса (LAN или интернет) можно скачать на устройство " +
                "самостоятельно и расшифровать здесь или настроить профиль на главном экране — " +
                "тогда его архив появится в списке выше.",
            12f, pal.textSecondary, false, 14
        )

        val scroll = ScrollView(this)
        scroll.addView(box)
        dlg = ThemedDialog.Builder(this)
            .setTitle("Выберите данные для расшифровки")
            .setView(scroll)
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun hasStorageForRestore(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    /** Выбор папки на устройстве для поиска архива (без профиля). */
    private fun pickRestoreFolder() {
        if (!hasStorageForRestore()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_RESTORE_STORAGE
            )
            return
        }
        val start = Environment.getExternalStorageDirectory()?.absolutePath ?: "/"
        BrowserDialog.show(
            activity = this,
            profile = Profile(id = "", name = "", direction = Direction.LOCAL),
            local = true,
            title = "Папка с архивом",
            startPath = start,
            switchLabel = null,
            otherPath = null,
            otherMissingMessage = "",
            onPick = { path ->
                startActivity(
                    Intent(this, RestoreActivity::class.java)
                        .putExtra(RestoreActivity.EXTRA_DIR, path)
                        .putExtra(RestoreActivity.EXTRA_LOCAL, true)
                )
            },
            onSwitch = {}
        )
    }

    /** Восстановление архива профиля (автопоиск по его назначению). */
    private fun openRestoreProfile(profileId: String) {
        startActivity(
            Intent(this, RestoreActivity::class.java)
                .putExtra(RestoreActivity.EXTRA_PROFILE_ID, profileId)
        )
    }

    /** Восстановление с поиском в конкретной папке профиля (устройство или сервер). */
    private fun openRestoreAt(profileId: String, path: String, local: Boolean) {
        startActivity(
            Intent(this, RestoreActivity::class.java)
                .putExtra(RestoreActivity.EXTRA_PROFILE_ID, profileId)
                .putExtra(RestoreActivity.EXTRA_DIR, path)
                .putExtra(RestoreActivity.EXTRA_LOCAL, local)
        )
    }

    private fun showError(text: String) {
        ThemedDialog.Builder(this)
            .setTitle("Ошибка")
            .setMessage(text)
            .setPositiveButton("Понятно", null)
            .show()
    }

    companion object {
        private const val REQ_DIR = 101
        private const val REQ_LOCATION = 103
        private const val REQ_IMPORT_FILE = 102
        private const val REQ_RESTORE_STORAGE = 104
        private const val MAX_FILE = 8 * 1024 * 1024
    }
}
