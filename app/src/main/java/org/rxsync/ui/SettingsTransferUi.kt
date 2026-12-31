package org.rxsync.ui

import android.Manifest
import android.content.Intent
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.BackupFiles
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.util.Storage
import org.rxsync.util.appScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Настройки: экспорт профилей, ключей и настроек в файл и импорт из файла. */

// ---------- выбор папки экспорта ----------

internal fun SettingsActivity.pickExportDir() {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
    startPicker(intent, SettingsActivity.REQ_DIR)
}

internal fun SettingsActivity.startPicker(intent: Intent, requestCode: Int) {
    state.pickerActive = true
    try {
        startActivityForResult(intent, requestCode)
    } catch (e: Exception) {
        state.pickerActive = false
        Toast.makeText(this, R.string.settings_err_sys_picker, Toast.LENGTH_SHORT).show()
    }
}

// ---------- экспорт ----------

internal fun SettingsActivity.onExportClick() {
    val encrypt = export.encrypt
    val pw = export.password()
    when (SettingsRules.exportError(encrypt, pw, export.password2())) {
        SettingsRules.ExportError.PASS_SHORT -> {
            Toast.makeText(this, R.string.settings_export_pass_short, Toast.LENGTH_LONG).show()
            export.focusPassword()
            return
        }
        SettingsRules.ExportError.PASS_MISMATCH -> {
            Toast.makeText(this, R.string.settings_export_pass_mismatch, Toast.LENGTH_LONG).show()
            export.focusPassword2()
            return
        }
        null -> Unit
    }
    if (SettingsRules.needsDir(AppSettings.exportDir(this))) {
        Toast.makeText(this, R.string.settings_export_no_dir, Toast.LENGTH_SHORT).show()
        pickExportDir()
        return
    }
    when (SettingsRules.exportStep(encrypt, export.sshKeys)) {
        SettingsRules.ExportStep.PLAIN_WARN -> ConfirmDialog.show(
            this,
            SettingsActivity.CONFIRM_EXPORT_PLAIN,
            title = getString(R.string.settings_export_plain_title),
            message = getString(R.string.settings_export_plain_msg),
            positive = getString(R.string.settings_export_plain_save),
            negative = getString(R.string.common_cancel)
        )
        SettingsRules.ExportStep.KEYS_WARN -> ConfirmDialog.show(
            this,
            SettingsActivity.CONFIRM_EXPORT_KEYS,
            title = getString(R.string.settings_export_keys_title),
            message = getString(R.string.settings_export_keys_msg),
            positive = getString(R.string.settings_continue),
            negative = getString(R.string.common_cancel)
        )
        SettingsRules.ExportStep.NONE -> askFileName()
    }
}

internal fun SettingsActivity.askFileName() {
    val encrypt = export.encrypt
    InputDialog.show(
        this,
        SettingsActivity.CONFIRM_EXPORT_NAME,
        title = getString(R.string.settings_export_file_name),
        initial = defaultFileName(encrypt),
        positive = getString(R.string.common_save),
        negative = getString(R.string.common_cancel)
    )
}

internal fun SettingsActivity.defaultFileName(encrypted: Boolean): String {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
    return SettingsRules.defaultExportName(encrypted, stamp)
}

internal fun SettingsActivity.doExport(
    fileName: String,
    encrypt: Boolean,
    withPasswords: Boolean,
    withKeys: Boolean,
    allKeys: Boolean
) {
    val dirUri = AppSettings.exportDir(this).toUri()
    val password = if (encrypt) export.password().toCharArray() else null
    appScope.launch {
        try {
            BackupFiles.export(
                this@doExport, dirUri, fileName, password, withPasswords, withKeys, allKeys
            )
            withContext(Dispatchers.Main) {
                if (encrypt) export.clearPassword()
                Toast.makeText(this@doExport, getString(R.string.settings_export_saved, fileName), Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            withContext(Dispatchers.Main) { showError(getString(R.string.settings_export_save_failed, msg)) }
        }
    }
}

// ---------- импорт ----------

internal fun SettingsActivity.pickImportFile() {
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
    startPicker(intent, SettingsActivity.REQ_IMPORT_FILE)
}

internal fun SettingsActivity.hasStorageForRestore(): Boolean = Storage.hasAccess(this)

/** Выбор папки на устройстве для поиска архива (без профиля). */
internal fun SettingsActivity.pickRestoreFolder() {
    if (!hasStorageForRestore()) {
        pendingRestoreFolder = true
        if (Storage.needsAllFiles()) {
            StoragePrompt.show(this, SettingsActivity.CONFIRM_STORAGE)
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                SettingsActivity.REQ_RESTORE_STORAGE
            )
        }
        return
    }
    pendingRestoreFolder = false
    val start = Storage.startDir(this)
    BrowserDialog.show(
        activity = this,
        id = SettingsActivity.ID_BROWSER_RESTORE,
        profile = Profile(id = "", name = "", direction = Direction.LOCAL),
        local = true,
        title = getString(R.string.settings_restore_folder),
        startPath = start,
        switchLabel = null,
        otherPath = null,
        otherMissingMessage = ""
    )
}

internal fun SettingsActivity.updateDirLabel() {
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
