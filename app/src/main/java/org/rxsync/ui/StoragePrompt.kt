package org.rxsync.ui

import android.app.Activity
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.util.Storage

/**
 * Окно перед переходом в системные настройки на Android 11 и новее: нужен доступ
 * «Ко всем файлам». Ответ приходит экрану в слушатель [ConfirmDialog.listen];
 * утвердительный — открыть системный экран ([openAllFiles]).
 */
object StoragePrompt {

    /** Показывает объяснение; ответ приходит экрану в его слушатель [ConfirmDialog.listen]. */
    fun show(activity: FragmentActivity, id: String, resultKey: String = ConfirmDialog.RESULT) {
        ConfirmDialog.show(
            activity,
            id,
            title = activity.getString(R.string.storage_all_files_title),
            message = activity.getString(R.string.storage_all_files_msg),
            positive = activity.getString(R.string.storage_all_files_open),
            negative = activity.getString(R.string.common_cancel),
            resultKey = resultKey
        )
    }

    /** Открывает системный экран «Доступ ко всем файлам». */
    fun openAllFiles(activity: Activity) {
        Storage.openAllFilesSettings(activity)
    }
}
