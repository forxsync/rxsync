package org.rxsync.ui

import androidx.lifecycle.ViewModel
import org.rxsync.data.Schedule

/**
 * Состояние экрана настроек, переживающее пересоздание экрана (смена языка, темы):
 * общее время расписания, выбранные акцент и тема на момент постройки экрана,
 * признак открытого системного выбора папки или файла.
 */
class SettingsState : ViewModel() {

    /** Общее время запуска (оно одно; разные расписания — у профилей, «Своё расписание»). */
    var schedRow: Schedule.Row = Schedule.Row()

    /** Акцент и выбранная тема на момент постройки экрана: при их смене экран пересоздаётся. */
    var uiAccent: Int = 0
    var uiChoice: Int = -1

    /** Открыт системный выбор папки/файла: пароль при уходе с экрана не стираем. */
    var pickerActive: Boolean = false
}
