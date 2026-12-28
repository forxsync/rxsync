package org.rxsync.ui

import android.app.Activity
import org.rxsync.app.R
import org.rxsync.util.Storage

/**
 * Окно перед переходом в системные настройки на Android 11 и новее: обычные разрешения
 * на память не дают доступа к папкам в общей памяти, нужно системное разрешение
 * «Доступ ко всем файлам».
 */
object StoragePrompt {

    /** Показывает объяснение и открывает системный экран; [onCancel] — если нажали «Отмена». */
    fun open(activity: Activity, onCancel: () -> Unit = {}) {
        ThemedDialog.Builder(activity)
            .setTitle(R.string.storage_all_files_title)
            .setMessage(R.string.storage_all_files_msg)
            .setPositiveButton(R.string.storage_all_files_open) { _, _ ->
                Storage.openAllFilesSettings(activity)
            }
            .setNegativeButton(R.string.common_cancel) { _, _ -> onCancel() }
            .show()
    }
}
