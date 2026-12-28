package org.rxsync.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivitySettingsBinding
import org.rxsync.app.databinding.DialogImportBinding
import org.rxsync.crypto.BackupCrypto
import org.rxsync.data.AndroidBackupStore
import org.rxsync.data.AppSettings
import org.rxsync.data.Backup
import org.rxsync.data.BackupFiles
import org.rxsync.data.BackupFormatException
import org.rxsync.util.Storage
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Schedule
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.ScheduleAlarm
import org.rxsync.util.appScope
import androidx.core.net.toUri

/**
 * Экран «Настройки»: уведомления и экспорт/импорт настроек приложения и профилей.
 */
class SettingsActivity : ThemedActivity() {

    private lateinit var binding: ActivitySettingsBinding




    /** Идёт загрузка значений в элементы — слушатели не сохраняют настройки. */
    private var loading = false

    /** Состояние экрана, переживающее пересоздание (смена языка, темы). */
    private lateinit var state: SettingsState

    /** Экран с полями ввода: при открытой клавиатуре содержимое поднимается над ней. */
    override fun imeInsetEnabled(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ProfileStore.init(this)
        state = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory())
            .get(SettingsState::class.java)



        binding.setBgAllow.setOnClickListener { BackgroundWork.openAllowScreen(this) }
        binding.setExactAllow.setOnClickListener { openExactAlarmSettings() }
        exactWasAllowed = ScheduleAlarm.canExact(this)


        state.schedRow = ScheduleAlarm.generalRow(this)

        // Пароль не восстанавливается из сохранённого состояния (поворот экрана и т.п.).
        binding.setPassword.isSaveEnabled = false
        binding.setPassword2.isSaveEnabled = false

        binding.settingsClose.setOnClickListener { finish() }
        setupLanguage()

        InfoTipUi.attach(this, SettingsTips.ALL)

        loading = true
        binding.setEncrypt.isChecked = true
        binding.setWithPasswords.isChecked = true
        binding.setSshKeys.isChecked = false
        binding.setSshAll.isChecked = false
        loading = false

        binding.setNotifications.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setNotificationsEnabled(this, checked)
            binding.setSilent.isEnabled = checked
            if (!checked) Notifier.cancelAll(this)
        }
        binding.setSilent.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setNotificationsSilent(this, checked)
        }
        binding.setSysNotif.setOnClickListener { openSystemNotificationSettings() }

        binding.setEncrypt.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            if (!checked) {
                binding.setWithPasswords.isChecked = false
                binding.setSshKeys.isChecked = false
            } else {
                binding.setWithPasswords.isChecked = true
            }
            updateEncryptUi()
        }
        binding.setSshKeys.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            if (!checked) binding.setSshAll.isChecked = false
            updateEncryptUi()
        }
        binding.setWifiOnly.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setWifiOnly(this, checked)
            updateWifiUi()
        }
        binding.setWifiSsidOnly.setOnCheckedChangeListener { _, checked ->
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
        binding.setWifiSsids.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (loading) return
                AppSettings.setWifiSsids(this@SettingsActivity, s?.toString() ?: "")
            }
        })

        binding.setSchedEnabled.setOnCheckedChangeListener { btn, checked ->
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
                .setTitle(R.string.settings_sched_off_title)
                .setMessage(
                    getString(
                        R.string.settings_sched_off_msg,
                        profileNames(linked),
                        Schedule.describeRow(this, state.schedRow)
                    )
                )
                .setPositiveButton(R.string.settings_sched_off_btn) { _, _ ->
                    confirmed = true
                    detachLinked(linked)
                    AppSettings.setScheduleEnabled(this, false)
                    updateScheduleUi()
                    ScheduleAlarm.reload(this)
                }
                .setNegativeButton(R.string.common_cancel, null)
                .create()
            dlg.setOnDismissListener {
                if (!confirmed) {
                    loading = true
                    binding.setSchedEnabled.isChecked = true
                    loading = false
                    updateScheduleUi()
                }
            }
            dlg.show()
        }

        binding.setExportDir.setOnClickListener { pickExportDir() }
        binding.setExportPick.setOnClickListener { pickExportDir() }
        binding.setExportBtn.setOnClickListener { onExportClick() }
        binding.setImportPick.setOnClickListener { pickImportFile() }
        binding.setRestoreRow.setOnClickListener { showDecryptChoice() }

        state.uiAccent = AppTheme.palette().accent
        state.uiChoice = AppTheme.choice(this, AppTheme.resolvedKind(this))
        bind()
        rebuildAppearance()
        // Блок «Внешний вид» создан после общего прохода по теме — перекрашиваем добавленные виды.
        applyShadowsToContent()
    }

    /** Блок «Выбор языка» в самом верху настроек: «Как в системе», «Русский», «Китайский», «Английский». */
    private fun setupLanguage() {
        val title = binding.setLangTitle
        title.text = Lang.blockTitle()
        val spinner = binding.setLangSpinner
        spinner.adapter = AppTheme.spinnerAdapter(
            this, Lang.ORDER.map { Lang.itemLabel(it) }
        )
        val cur = LangPick.posOf(Lang.selected(this))
        spinner.setSelection(cur)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val code = LangPick.codeAt(position) ?: return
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
        val box = binding.setAppearanceBox
        AppearanceSettingsUi.build(this, box) { rebuild ->
            AppTheme.refresh(this)
            // Акцент или тема сменились: часть видов (галки, кнопки, шапка) уже создана
            // со старым цветом из разметки — пересоздаём экран целиком.
            if (rebuild && (AppTheme.palette().accent != state.uiAccent ||
                    AppTheme.choice(this, AppTheme.resolvedKind(this)) != state.uiChoice)) {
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
        // Возврат с экрана «Доступ ко всем файлам»: доступ появился — открываем выбор папки.
        if (pendingRestoreFolder && hasStorageForRestore()) pickRestoreFolder()
        // Возврат с экрана точных будильников: разрешение появилось или отнято — пересчитываем.
        val exact = ScheduleAlarm.canExact(this)
        if (exact != exactWasAllowed) {
            exactWasAllowed = exact
            ScheduleAlarm.reload(this)
        }
        updateExactUi()
    }

    /** Ожидает ли выбор папки для поиска архива доступа к общей памяти. */
    private var pendingRestoreFolder = false

    /** Можно ли было ставить точные будильники при прошлом показе экрана. */
    private var exactWasAllowed = true

    override fun onStop() {
        super.onStop()
        if (!state.pickerActive) clearPassword()
    }

    override fun onDestroy() {
        super.onDestroy()
        clearPassword()
    }

    private fun bind() {
        loading = true
        val notif = AppSettings.notificationsEnabled(this)
        binding.setNotifications.isChecked = notif
        binding.setSilent.isChecked = AppSettings.notificationsSilent(this)
        binding.setSilent.isEnabled = notif
        binding.setWifiOnly.isChecked = AppSettings.wifiOnly(this)
        binding.setWifiSsidOnly.isChecked = AppSettings.wifiSsidOnly(this)
        binding.setWifiSsids.setText(AppSettings.wifiSsids(this))
        binding.setSchedEnabled.isChecked = AppSettings.scheduleEnabled(this)
        state.schedRow = ScheduleAlarm.generalRow(this)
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
        val on = binding.setSchedEnabled.isChecked
        binding.setSchedBlock.visibility = if (on) View.VISIBLE else View.GONE
        updateExactUi()
        if (!on) {
            binding.setSchedRows.removeAllViews()
            return
        }
        val one = mutableListOf(state.schedRow)
        ScheduleEditorUi.build(this, binding.setSchedRows, one) { onGeneralRowChange(one[0]) }
    }

    /** Блок SSID показывается при включённом «Только по Wi-Fi»; поле — при «Только указанные SSID». */
    private fun updateWifiUi() {
        val on = binding.setWifiOnly.isChecked
        binding.setWifiBlock.visibility = if (on) View.VISIBLE else View.GONE
        val ssidOn = on && binding.setWifiSsidOnly.isChecked
        binding.setWifiSsidOnly.isEnabled = on
        binding.setWifiSsids.isEnabled = ssidOn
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
                pendingRestoreFolder = false
                Toast.makeText(this, R.string.settings_no_storage, Toast.LENGTH_LONG).show()
            }
            return
        }
        if (requestCode != REQ_LOCATION) return
        val granted = hasLocation()
        loading = true
        binding.setWifiSsidOnly.isChecked = granted
        loading = false
        AppSettings.setWifiSsidOnly(this, granted)
        if (!granted) {
            Toast.makeText(this, R.string.settings_no_location, Toast.LENGTH_LONG).show()
        }
        updateWifiUi()
    }

    /** Профили, которые берут время из общих настроек («Как в общих настройках»). */
    private fun linkedProfiles(): List<Profile> =
        ProfileStore.all().filter { it.schedEnabled && !it.schedOwn }

    private fun profileNames(list: List<Profile>): String =
        SettingsRules.profileNames(list.map { it.name }, getString(R.string.ssh_no_name))

    /** Отвязывает профили от общего расписания: их время сохраняется как «Своё расписание». */
    private fun detachLinked(list: List<Profile>) {
        val old = Schedule.format(listOf(state.schedRow))
        for (p in list) {
            p.schedOwn = true
            p.schedRows = old
            ProfileStore.save(p)
        }
    }

    /** Новое общее время: если от него зависят профили — сначала предупредить и сохранить их время. */
    private fun onGeneralRowChange(newRow: Schedule.Row) {
        if (newRow == state.schedRow) return
        val linked = linkedProfiles()
        if (linked.isEmpty()) {
            applyGeneralRow(newRow)
            return
        }
        var confirmed = false
        val dlg = ThemedDialog.Builder(this)
            .setTitle(R.string.settings_sched_change_title)
            .setMessage(
                getString(
                    R.string.settings_sched_change_msg,
                    profileNames(linked),
                    Schedule.describeRow(this, state.schedRow),
                    Schedule.describeRow(this, newRow)
                )
            )
            .setPositiveButton(R.string.settings_continue) { _, _ ->
                confirmed = true
                detachLinked(linked)
                applyGeneralRow(newRow)
            }
            .setNegativeButton(R.string.common_cancel, null)
            .create()
        dlg.setOnDismissListener {
            if (!confirmed) updateScheduleUi()
        }
        dlg.show()
    }

    private fun applyGeneralRow(row: Schedule.Row) {
        state.schedRow = row
        AppSettings.setScheduleRows(this, Schedule.format(listOf(row)))
        updateScheduleUi()
        ScheduleAlarm.reload(this)
    }

    private fun updateEncryptUi() {
        val enc = binding.setEncrypt.isChecked
        binding.setPassword.isEnabled = enc
        binding.setPassword2.isEnabled = enc
        binding.setWithPasswords.isEnabled = enc
        binding.setSshKeys.isEnabled = enc
        binding.setSshAll.isEnabled = enc && binding.setSshKeys.isChecked
    }

    private fun clearPassword() {
        if (!::binding.isInitialized) return
        if (binding.setPassword.text.isNotEmpty()) binding.setPassword.setText("")
        if (binding.setPassword2.text.isNotEmpty()) binding.setPassword2.setText("")
    }

    private fun updateDirLabel() {
        val saved = AppSettings.exportDir(this)
        if (saved.isEmpty()) {
            binding.setExportDir.text = getString(R.string.settings_export_no_place)
            return
        }
        val uri = saved.toUri()
        val seg = uri.lastPathSegment ?: saved
        val name = if (seg.contains(':')) seg.substringAfter(':') else seg
        binding.setExportDir.text = name.ifBlank { getString(R.string.settings_export_dir_chosen) }
    }

    // ---------- системные уведомления ----------

    /** Статус справа от кнопки «Разрешить»: «Разрешено» или «Запрещено». */
    private fun updateBackgroundUi() {
        val ok = BackgroundWork.allowed(this)
        val pal = AppTheme.palette()
        binding.setBgStatus.text = getString(if (ok) R.string.settings_bg_allowed else R.string.settings_bg_denied)
        binding.setBgStatus.setTextColor(if (ok) pal.ok else pal.accent)
    }

    /**
     * Блок точных будильников (Android 12+): показывается, когда расписание используется,
     * — с кнопкой перехода в системный экран разрешения и статусом.
     */
    private fun updateExactUi() {
        val used = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ScheduleAlarm.nextTrigger(this) > 0
        binding.setExactBlock.visibility = if (used) View.VISIBLE else View.GONE
        if (!used) return
        val ok = ScheduleAlarm.canExact(this)
        val pal = AppTheme.palette()
        binding.setExactStatus.text = getString(if (ok) R.string.settings_exact_granted else R.string.settings_exact_denied)
        binding.setExactStatus.setTextColor(if (ok) pal.ok else pal.accent)
    }

    /** Системный экран разрешения точных будильников (Android 12+). */
    private fun openExactAlarmSettings() {
        if (!ScheduleAlarm.openExactSettings(this)) {
            Toast.makeText(this, R.string.settings_err_sys_settings, Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateSysNotifLink() {
        val enabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        binding.setSysNotif.visibility = if (enabled) View.GONE else View.VISIBLE
    }

    private fun openSystemNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.settings_err_sys_settings, Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- выбор папки экспорта ----------

    private fun pickExportDir() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        startPicker(intent, REQ_DIR)
    }

    private fun startPicker(intent: Intent, requestCode: Int) {
        state.pickerActive = true
        try {
            startActivityForResult(intent, requestCode)
        } catch (e: Exception) {
            state.pickerActive = false
            Toast.makeText(this, R.string.settings_err_sys_picker, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        state.pickerActive = false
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
        val encrypt = binding.setEncrypt.isChecked
        val pw = binding.setPassword.text.toString()
        when (SettingsRules.exportError(encrypt, pw, binding.setPassword2.text.toString())) {
            SettingsRules.ExportError.PASS_SHORT -> {
                Toast.makeText(this, R.string.settings_export_pass_short, Toast.LENGTH_LONG).show()
                binding.setPassword.requestFocus()
                return
            }
            SettingsRules.ExportError.PASS_MISMATCH -> {
                Toast.makeText(this, R.string.settings_export_pass_mismatch, Toast.LENGTH_LONG).show()
                binding.setPassword2.requestFocus()
                return
            }
            null -> Unit
        }
        if (SettingsRules.needsDir(AppSettings.exportDir(this))) {
            Toast.makeText(this, R.string.settings_export_no_dir, Toast.LENGTH_SHORT).show()
            pickExportDir()
            return
        }
        when (SettingsRules.exportStep(encrypt, binding.setSshKeys.isChecked)) {
            SettingsRules.ExportStep.PLAIN_WARN -> ThemedDialog.Builder(this)
                .setTitle(R.string.settings_export_plain_title)
                .setMessage(R.string.settings_export_plain_msg)
                .setPositiveButton(R.string.settings_export_plain_save) { _, _ -> askFileName() }
                .setNegativeButton(R.string.common_cancel, null)
                .show()
            SettingsRules.ExportStep.KEYS_WARN -> ThemedDialog.Builder(this)
                .setTitle(R.string.settings_export_keys_title)
                .setMessage(R.string.settings_export_keys_msg)
                .setPositiveButton(R.string.settings_continue) { _, _ -> askFileName() }
                .setNegativeButton(R.string.common_cancel, null)
                .show()
            SettingsRules.ExportStep.NONE -> askFileName()
        }
    }

    private fun askFileName() {
        val encrypt = binding.setEncrypt.isChecked
        val edit = EditText(this)
        edit.setSingleLine(true)
        edit.setText(defaultFileName(encrypt))
        val box = FrameLayout(this)
        val pad = (20 * resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(edit)
        ThemedDialog.Builder(this)
            .setTitle(R.string.settings_export_file_name)
            .setView(box)
            .setPositiveButton(R.string.common_save) { _, _ ->
                val name = SettingsRules.exportFileName(
                    edit.text.toString(), encrypt, defaultFileName(encrypt)
                )
                doExport(
                    name, encrypt, encrypt && binding.setWithPasswords.isChecked,
                    encrypt && binding.setSshKeys.isChecked, binding.setSshAll.isChecked
                )
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun defaultFileName(encrypted: Boolean): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        return SettingsRules.defaultExportName(encrypted, stamp)
    }

    private fun doExport(
        fileName: String,
        encrypt: Boolean,
        withPasswords: Boolean,
        withKeys: Boolean,
        allKeys: Boolean
    ) {
        val dirUri = AppSettings.exportDir(this).toUri()
        val password = if (encrypt) binding.setPassword.text.toString().toCharArray() else null
        appScope.launch {
            try {
                BackupFiles.export(
                    this@SettingsActivity, dirUri, fileName, password, withPasswords, withKeys, allKeys
                )
                withContext(Dispatchers.Main) {
                    if (encrypt) clearPassword()
                    Toast.makeText(this@SettingsActivity, getString(R.string.settings_export_saved, fileName), Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                withContext(Dispatchers.Main) { showError(getString(R.string.settings_export_save_failed, msg)) }
            }
        }
    }

    // ---------- импорт ----------

    private fun pickImportFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        // Открываем папку последнего сохранения (если она была выбрана).
        val saved = AppSettings.exportDir(this)
        if (saved.isNotEmpty()) {
            try {
                val tree = saved.toUri()
                val dirDoc = DocumentsContract.buildDocumentUriUsingTree(
                    tree, DocumentsContract.getTreeDocumentId(tree)
                )
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, dirDoc)
            } catch (ignored: Exception) {
                // Папка откроется без перехода к последней — не критично.
            }
        }
        startPicker(intent, REQ_IMPORT_FILE)
    }

    private fun handleImportFile(uri: Uri) {
        appScope.launch {
            val opened = try {
                withContext(Dispatchers.IO) { BackupFiles.open(this@SettingsActivity, uri) }
            } catch (e: BackupFormatException) {
                withContext(Dispatchers.Main) { showError(e.message ?: Backup.NOT_BACKUP) }
                return@launch
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { showError(Backup.NOT_BACKUP) }
                return@launch
            }
            withContext(Dispatchers.Main) {
                when (opened) {
                    is BackupFiles.Opened.Plain -> showImportDialog(opened.data, encrypted = false)
                    is BackupFiles.Opened.Encrypted -> askImportPassword(opened.bytes)
                }
            }
        }
    }

    private fun askImportPassword(bytes: ByteArray) {
        val edit = EditText(this)
        edit.setSingleLine(true)
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        // Явно прячем ввод звёздочками: на части прошивок одного inputType мало.
        edit.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
        edit.hint = getString(R.string.settings_import_pass_hint)
        val box = FrameLayout(this)
        val pad = (20 * resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(edit)
        ThemedDialog.Builder(this)
            .setTitle(R.string.settings_import_enc_title)
            .setMessage(R.string.settings_import_enc_msg)
            .setView(box)
            .setPositiveButton(R.string.ssh_next) { _, _ ->
                val pw = edit.text.toString()
                if (pw.isEmpty()) {
                    Toast.makeText(this, R.string.settings_import_pass_empty, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                decryptAndParse(bytes, pw.toCharArray())
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun decryptAndParse(bytes: ByteArray, password: CharArray) {
        appScope.launch {
            val data = try {
                withContext(Dispatchers.IO) { BackupFiles.parseEncrypted(bytes, password) }
            } catch (e: BackupCrypto.BadPassword) {
                withContext(Dispatchers.Main) { showError(getString(R.string.backup_bad_password)) }
                return@launch
            } catch (e: BackupFormatException) {
                withContext(Dispatchers.Main) { showError(e.message ?: Backup.NOT_BACKUP) }
                return@launch
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { showError(e.message ?: Backup.NOT_BACKUP) }
                return@launch
            }
            withContext(Dispatchers.Main) { showImportDialog(data, encrypted = true) }
        }
    }

    private fun showImportDialog(data: Backup.Data, encrypted: Boolean) {
        val dialogBinding = DialogImportBinding.inflate(layoutInflater)
        val profilesGroup = dialogBinding.importProfilesGroup
        val profilesReplace = dialogBinding.importProfilesReplace
        val settingsReplace = dialogBinding.importSettingsReplace
        val warn = dialogBinding.importWarn
        val haveProfiles = ProfileStore.all().isNotEmpty()

        fun updateWarn() {
            val codes = SettingsRules.importWarnings(
                encrypted = encrypted,
                replace = profilesReplace.isChecked,
                hasPasswords = data.hasPasswords,
                profileCount = data.profiles.size,
                haveProfiles = haveProfiles
            )
            warn.text = codes.joinToString("\n\n") { getString(importWarnRes(it)) }
            warn.visibility = if (codes.isEmpty()) View.GONE else View.VISIBLE
        }

        profilesGroup.setOnCheckedChangeListener { _, _ -> updateWarn() }
        updateWarn()

        val dialog = ThemedDialog.Builder(this)
            .setTitle(R.string.settings_import_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.settings_import_apply) { _, _ ->
                doApply(data, profilesReplace.isChecked, settingsReplace.isChecked)
            }
            .setNegativeButton(R.string.common_cancel) { _, _ -> data.wipeSecrets() }
            .show()
        // Окно закрыли кнопкой «Назад» или касанием мимо — пароли копии затираются.
        // После «Импортировать» их затирает сам Backup.apply.
        dialog.setOnCancelListener { data.wipeSecrets() }
    }

    /** Строка ресурса для предупреждения импорта. */
    private fun importWarnRes(w: SettingsRules.ImportWarn): Int = when (w) {
        SettingsRules.ImportWarn.PLAIN -> R.string.settings_import_warn_plain
        SettingsRules.ImportWarn.PLAIN_REPLACE -> R.string.settings_import_warn_plain_replace
        SettingsRules.ImportWarn.NO_PASS -> R.string.settings_import_warn_no_pass
        SettingsRules.ImportWarn.REPLACE -> R.string.settings_import_warn_replace
        SettingsRules.ImportWarn.TRUST -> R.string.settings_import_warn_trust
    }

    private fun doApply(data: Backup.Data, replaceProfiles: Boolean, replaceSettings: Boolean) {
        appScope.launch {
            try {
                val res = Backup.apply(AndroidBackupStore(this@SettingsActivity), data, replaceProfiles, replaceSettings)
                withContext(Dispatchers.Main) {
                    bind()
                    ScheduleAlarm.reload(this@SettingsActivity)
                    var text = getString(R.string.settings_import_done, res.profiles)
                    if (res.passwordFailed.isNotEmpty()) {
                        text += getString(
                            R.string.settings_import_pass_warn,
                            res.passwordFailed.joinToString(", ")
                        )
                    }
                    Toast.makeText(this@SettingsActivity, text, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                withContext(Dispatchers.Main) { showError(getString(R.string.settings_import_failed, msg)) }
            }
        }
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
            tv.text = text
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
            t.text = title
            t.textSize = 15f
            t.setTextColor(pal.accent)
            row.addView(t)
            if (!where.isNullOrEmpty()) {
                val w = TextView(this)
                w.text = where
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
        label(getString(R.string.settings_restore_archives), 14f, pal.textPrimary, true, 4)
        var anyArchive = false
        for (p in profiles) {
            if (!p.encrypt) continue
            for (c in RestoreRunner.candidates(p)) {
                anyArchive = true
                val title = Links.title(p) + (if (p.active) "" else getString(R.string.settings_restore_inactive))
                val where = c.archiveDir + (if (c.local) "" else getString(R.string.settings_restore_server))
                item(title, where) { openRestoreProfile(p.id) }
            }
        }
        if (!anyArchive) {
            label(getString(R.string.settings_restore_no_archives),
                12f, pal.textSecondary, false, 4)
        }

        // 2. Другие пути из профилей: назначения и источники.
        class PathRow(val title: String, val where: String, val open: () -> Unit)
        val otherRows = ArrayList<PathRow>()
        val seen = HashSet<String>()
        fun addPath(p: Profile, title: String, path: String, remote: Boolean) {
            val key = (if (remote) "s|" else "l|") + path
            if (path.isBlank() || !seen.add(key)) return
            val where = path + (if (remote) getString(R.string.settings_restore_server) else "")
            otherRows.add(PathRow(title, where) { openRestoreAt(p.id, path, !remote) })
        }
        for (p in profiles) {
            val title = Links.title(p) + (if (p.active) "" else getString(R.string.settings_restore_inactive))
            val dest = p.destination.trim()
            if (dest.isNotEmpty()) {
                addPath(p, getString(R.string.settings_restore_at_dest, title), dest, SettingsRules.destOnServer(p.direction))
            }
            for (src in Links.sources(p)) {
                if (src.isBlank()) continue
                val remote = SettingsRules.sourceOnServer(p.direction, p.linkLeaderId.isNotEmpty())
                addPath(p, getString(R.string.settings_restore_at_source, title), src.trim(), remote)
            }
        }
        if (otherRows.isNotEmpty()) {
            label(getString(R.string.settings_restore_other), 14f, pal.textPrimary, true, 14)
            for (r in otherRows) item(r.title, r.where, r.open)
        }

        // 3. Папка на устройстве.
        label(getString(R.string.settings_restore_local), 14f, pal.textPrimary, true, 14)
        item(getString(R.string.restore_pick_folder), getString(R.string.settings_restore_pick_note), {
            pickRestoreFolder()
        })

        // 4. Подсказка.
        label(
            getString(R.string.settings_restore_hint),
            12f, pal.textSecondary, false, 14
        )

        val scroll = ScrollView(this)
        scroll.addView(box)
        dlg = ThemedDialog.Builder(this)
            .setTitle(R.string.settings_restore_title)
            .setView(scroll)
            .setNegativeButton(R.string.common_close, null)
            .show()
    }

    private fun hasStorageForRestore(): Boolean = Storage.hasAccess(this)

    /** Выбор папки на устройстве для поиска архива (без профиля). */
    private fun pickRestoreFolder() {
        if (!hasStorageForRestore()) {
            pendingRestoreFolder = true
            if (Storage.needsAllFiles()) {
                StoragePrompt.open(this) {
                    pendingRestoreFolder = false
                    Toast.makeText(this, R.string.settings_no_storage, Toast.LENGTH_LONG).show()
                }
            } else {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    REQ_RESTORE_STORAGE
                )
            }
            return
        }
        pendingRestoreFolder = false
        val start = Storage.startDir(this)
        BrowserDialog.show(
            activity = this,
            profile = Profile(id = "", name = "", direction = Direction.LOCAL),
            local = true,
            title = getString(R.string.settings_restore_folder),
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
            .setTitle(R.string.card_plate_error)
            .setMessage(text)
            .setPositiveButton(R.string.browser_got_it, null)
            .show()
    }

    companion object {
        private const val REQ_DIR = 101
        private const val REQ_LOCATION = 103
        private const val REQ_IMPORT_FILE = 102
        private const val REQ_RESTORE_STORAGE = 104
    }
}
