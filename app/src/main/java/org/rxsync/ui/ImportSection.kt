package org.rxsync.ui

import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.crypto.BackupCrypto
import org.rxsync.data.AndroidBackupStore
import org.rxsync.data.Backup
import org.rxsync.data.BackupFiles
import org.rxsync.data.BackupFormatException
import org.rxsync.util.appScope

/**
 * Импорт настроек и профилей из файла копии: открытие файла, пароль шифрованной
 * копии, окно подтверждения и применение. Файлы и разбор идут в фоновом потоке.
 */
class ImportSection(
    private val activity: SettingsActivity,
    private val state: SettingsState,
    private val showError: (String) -> Unit,
    private val onApplied: () -> Unit
) {

    /** Разобранный файл копии: открыть окно импорта или спросить пароль. */
    fun handleFile(uri: Uri) {
        appScope.launch {
            val opened = try {
                withContext(Dispatchers.IO) { BackupFiles.open(activity, uri) }
            } catch (e: BackupFormatException) {
                withContext(Dispatchers.Main) { showError(e.message ?: Backup.NOT_BACKUP) }
                return@launch
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { showError(Backup.NOT_BACKUP) }
                return@launch
            }
            withContext(Dispatchers.Main) {
                when (opened) {
                    is BackupFiles.Opened.Plain -> showDialog(opened.data, encrypted = false)
                    is BackupFiles.Opened.Encrypted -> askPassword(opened.bytes)
                }
            }
        }
    }

    /** Окно пароля шифрованной копии. */
    fun askPassword(bytes: ByteArray) {
        // Файл ждёт пароля в состоянии экрана: после поворота окно ввода создаётся заново.
        state.pendingImportBytes = bytes
        InputDialog.show(
            activity,
            CONFIRM_IMPORT_PASS,
            title = activity.getString(R.string.settings_import_enc_title),
            message = activity.getString(R.string.settings_import_enc_msg),
            hint = activity.getString(R.string.settings_import_pass_hint),
            password = true,
            emptyMessage = activity.getString(R.string.settings_import_pass_empty),
            positive = activity.getString(R.string.ssh_next),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    /** Подтверждение пароля из окна ввода. */
    fun onPasswordConfirm(positive: Boolean, text: String) {
        val bytes = state.pendingImportBytes
        state.pendingImportBytes = null
        if (!positive || bytes == null) return
        decryptAndParse(bytes, text.toCharArray())
    }

    /** Расшифровка и разбор копии с паролем. */
    fun decryptAndParse(bytes: ByteArray, password: CharArray) {
        appScope.launch {
            val data = try {
                withContext(Dispatchers.IO) { BackupFiles.parseEncrypted(bytes, password) }
            } catch (e: BackupCrypto.BadPassword) {
                withContext(Dispatchers.Main) { showError(activity.getString(R.string.backup_bad_password)) }
                return@launch
            } catch (e: BackupFormatException) {
                withContext(Dispatchers.Main) { showError(e.message ?: Backup.NOT_BACKUP) }
                return@launch
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { showError(e.message ?: Backup.NOT_BACKUP) }
                return@launch
            }
            withContext(Dispatchers.Main) { showDialog(data, encrypted = true) }
        }
    }

    /** Окно «Импорт настроек»: что заменять, и подтверждение. */
    fun showDialog(data: Backup.Data, encrypted: Boolean) {
        // Копия ждёт подтверждения в окне импорта: после поворота окно создаётся заново.
        state.pendingImport = data
        state.pendingImportEncrypted = encrypted
        ImportDialog.show(activity, CONFIRM_IMPORT)
    }

    /** Ответ окна импорта: применить копию или затереть её пароли. */
    fun onImportConfirm(positive: Boolean, extra: String?) {
        val data = state.pendingImport
        state.pendingImport = null
        state.pendingImportEncrypted = false
        if (data == null) return
        if (!positive) {
            // Окно закрыли отменой или кнопкой «Назад» — пароли копии затираются.
            data.wipeSecrets()
            return
        }
        val parts = extra.orEmpty().split("|")
        apply(data, parts.getOrNull(0) == "1", parts.getOrNull(1) == "1")
    }

    /** Применение копии: профили и настройки, затем обновление экрана. */
    fun apply(data: Backup.Data, replaceProfiles: Boolean, replaceSettings: Boolean) {
        appScope.launch {
            try {
                val res = Backup.apply(AndroidBackupStore(activity), data, replaceProfiles, replaceSettings)
                withContext(Dispatchers.Main) {
                    onApplied()
                    var text = activity.getString(R.string.settings_import_done, res.profiles)
                    if (res.passwordFailed.isNotEmpty()) {
                        text += activity.getString(
                            R.string.settings_import_pass_warn,
                            res.passwordFailed.joinToString(", ")
                        )
                    }
                    Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                withContext(Dispatchers.Main) { showError(activity.getString(R.string.settings_import_failed, msg)) }
            }
        }
    }

    companion object {
        const val CONFIRM_IMPORT_PASS = "settings:import_pass"
        const val CONFIRM_IMPORT = "settings:import"
    }
}
