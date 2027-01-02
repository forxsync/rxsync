package org.rxsync.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.CheckBox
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
import org.rxsync.data.AppSettings
import org.rxsync.data.BackupFiles
import org.rxsync.util.Storage
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Schedule
import org.rxsync.sync.ScheduleAlarm
import org.rxsync.util.appScope
import androidx.core.net.toUri

/** Экран «Настройки»: уведомления и экспорт/импорт настроек приложения и профилей. */
class SettingsActivity : ThemedActivity(), BrowserHost {

    internal lateinit var binding: ActivitySettingsBinding

    /** Секция «Экспорт настроек и профилей»: шифрование, пароль, ключи SSH в файле. */
    internal lateinit var export: ExportSection
    /** Импорт настроек и профилей из файла копии: файл, пароль, подтверждение, применение. */
    internal lateinit var importUi: ImportSection
    internal lateinit var decrypt: DecryptSection

    internal var loading = false

    /** Список «Плитка в шторке: что запускать» из раздутого блока «Внешний запуск». */
    internal lateinit var tileSpinner: ThemedSpinner

    /** Галка «Разрешить внешний запуск» из раздутого блока «Внешний запуск». */
    internal lateinit var externalRun: CheckBox

    internal lateinit var state: SettingsState

    override fun imeInsetEnabled(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ProfileStore.init(this)
        state = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory())
            .get(SettingsState::class.java)
        ConfirmDialog.listen(this) { id, action, extra -> onConfirm(id, action, extra) }

        binding.setBgAllow.setOnClickListener { BackgroundWork.openAllowScreen(this) }
        binding.setExactAllow.setOnClickListener { openExactAlarmSettings() }
        exactWasAllowed = ScheduleAlarm.canExact(this)

        state.schedRow = ScheduleAlarm.generalRow(this)

        export = ExportSection(binding)
        importUi = ImportSection(
            activity = this,
            state = state,
            showError = { showError(it) },
            onApplied = {
                bind()
                ScheduleAlarm.reload(this)
            }
        )
        decrypt = DecryptSection(
            activity = this,
            openProfile = { id -> openRestoreProfile(id) },
            openAt = { id, path, local -> openRestoreAt(id, path, local) },
            pickFolder = { pickRestoreFolder() }
        )
        // Пароль не восстанавливается из сохранённого состояния (поворот экрана и т.п.).
        export.disablePasswordSave()

        binding.settingsClose.setOnClickListener { finish() }
        // Блок «Внешний запуск» раздувается сразу: подсказка «i» ставится на его подпись.
        binding.setExternalStub.inflate()
        tileSpinner = findViewById(R.id.set_tile_spinner)
        externalRun = findViewById(R.id.set_external_run)
        setupLanguage()
        setupTile()

        InfoTipUi.attach(this, SettingsTips.ALL)

        loading = true
        export.resetDefaults()
        loading = false

        setupSwitches()

        binding.setExportDir.setOnClickListener { pickExportDir() }
        binding.setExportPick.setOnClickListener { pickExportDir() }
        binding.setExportBtn.setOnClickListener { onExportClick() }
        binding.setImportPick.setOnClickListener { pickImportFile() }
        binding.setRestoreRow.setOnClickListener { decrypt.show() }

        state.uiAccent = AppTheme.palette().accent
        state.uiChoice = AppTheme.choice(this, AppTheme.resolvedKind(this))
        bind()
        rebuildAppearance()
        // Блок «Внешний вид» создан после общего прохода по теме — перекрашиваем добавленные виды.
        applyShadowsToContent()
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
                if (uri != null) importUi.handleFile(uri)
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

    internal var pendingRestoreFolder = false

    internal var exactWasAllowed = true

    override fun onStop() {
        super.onStop()
        if (!state.pickerActive) export.clearPassword()
        normalizeTrashDaysField()
        normalizeDeleteGuardField()
        normalizeBatteryMinField()
    }

    override fun onDestroy() {
        super.onDestroy()
        export.clearPassword()
    }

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

    override fun onBrowserPick(id: String, path: String) {
        if (id != SettingsActivity.ID_BROWSER_RESTORE) return
        startActivity(
            Intent(this, RestoreActivity::class.java)
                .putExtra(RestoreActivity.EXTRA_DIR, path)
                .putExtra(RestoreActivity.EXTRA_LOCAL, true)
        )
    }

    override fun onBrowserSwitch(id: String, path: String) {}

    override fun onBrowserClosed(id: String) {}

    override fun onBrowserFingerprint(id: String, fingerprint: String) {}

    internal fun openRestoreProfile(profileId: String) {
        startActivity(
            Intent(this, RestoreActivity::class.java)
                .putExtra(RestoreActivity.EXTRA_PROFILE_ID, profileId)
        )
    }

    /** Восстановление с поиском в конкретной папке профиля (устройство или сервер). */
    internal fun openRestoreAt(profileId: String, path: String, local: Boolean) {
        startActivity(
            Intent(this, RestoreActivity::class.java)
                .putExtra(RestoreActivity.EXTRA_PROFILE_ID, profileId)
                .putExtra(RestoreActivity.EXTRA_DIR, path)
                .putExtra(RestoreActivity.EXTRA_LOCAL, local)
        )
    }

    companion object {
        internal const val ID_BROWSER_RESTORE = "settings:restore"
        internal const val CONFIRM_SCHED_OFF = "settings:sched_off"
        internal const val CONFIRM_SCHED_CHANGE = "settings:sched_change"
        internal const val CONFIRM_EXPORT_PLAIN = "settings:export_plain"
        internal const val CONFIRM_EXPORT_KEYS = "settings:export_keys"
        internal const val CONFIRM_EXPORT_NAME = "settings:export_name"
        internal const val CONFIRM_ERROR = "settings:error"
        internal const val CONFIRM_STORAGE = "settings:storage"
        internal const val REQ_DIR = 101
        internal const val REQ_LOCATION = 103
        internal const val REQ_IMPORT_FILE = 102
        internal const val REQ_RESTORE_STORAGE = 104
    }
}
