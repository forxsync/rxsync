package org.rxsync.ui

import android.app.Activity
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.util.Storage

/** Окно перед системными настройками на Android 11+: нужен доступ «Ко всем файлам». */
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

    fun openAllFiles(activity: Activity) {
        Storage.openAllFilesSettings(activity)
    }
}
