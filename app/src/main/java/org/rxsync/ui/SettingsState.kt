package org.rxsync.ui

import androidx.lifecycle.ViewModel
import org.rxsync.data.Backup
import org.rxsync.data.Schedule

/** Состояние экрана настроек, переживающее пересоздание: расписание, акцент, тема, выбор папки. */
class SettingsState : ViewModel() {

    var schedRow: Schedule.Row = Schedule.Row()

    var uiAccent: Int = 0
    var uiChoice: Int = -1

    var pickerActive: Boolean = false

    /** Коды пунктов списка «Плитка в шторке»: первым пустой — все профили. */
    var tileIds: List<String> = emptyList()

    var pendingImportBytes: ByteArray? = null

    var pendingImport: Backup.Data? = null

    var pendingImportEncrypted: Boolean = false
}
