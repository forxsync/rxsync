package org.rxsync.ui

import android.widget.Toast
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.ProfileStore
import org.rxsync.data.Schedule
import org.rxsync.sync.ScheduleAlarm

/** Настройки: ответы окон сообщений и подтверждений. */

    // ---------- ответы окон сообщений и подтверждений ----------

    internal fun SettingsActivity.onConfirm(id: String, action: String, extra: String?) {
        val positive = action == ConfirmDialog.ACTION_POSITIVE
        if (id.startsWith(ScheduleEditorUi.DAY_PREFIX) || id.startsWith(ScheduleEditorUi.TIME_PREFIX)) {
            onSchedulePicked(id, action, extra)
            return
        }
        when (id) {
            SettingsActivity.CONFIRM_STORAGE -> {
                if (positive) {
                    StoragePrompt.openAllFiles(this)
                } else {
                    pendingRestoreFolder = false
                    Toast.makeText(this, R.string.settings_no_storage, Toast.LENGTH_LONG).show()
                }
            }
            DecryptSection.CONFIRM_DECRYPT -> {
                if (action != ConfirmDialog.ACTION_SELECT) return
                decrypt.onSelect(extra)
            }
            SettingsActivity.CONFIRM_SCHED_OFF -> {
                if (positive) {
                    detachLinked(linkedProfiles())
                    AppSettings.setScheduleEnabled(this, false)
                    updateScheduleUi()
                    ScheduleAlarm.reload(this)
                } else {
                    // Окно закрыто без подтверждения: переключатель возвращается.
                    loading = true
                    binding.setSchedEnabled.isChecked = true
                    loading = false
                    updateScheduleUi()
                }
            }
            SettingsActivity.CONFIRM_SCHED_CHANGE -> {
                if (positive) {
                    val newRow = Schedule.parse(extra).firstOrNull() ?: return
                    detachLinked(linkedProfiles())
                    applyGeneralRow(newRow)
                } else {
                    updateScheduleUi()
                }
            }
            SettingsActivity.CONFIRM_EXPORT_PLAIN, SettingsActivity.CONFIRM_EXPORT_KEYS -> {
                if (positive) askFileName()
            }
            SettingsActivity.CONFIRM_EXPORT_NAME -> {
                if (!positive) return
                val encrypt = export.encrypt
                val name = SettingsRules.exportFileName(
                    extra.orEmpty(), encrypt, defaultFileName(encrypt)
                )
                doExport(
                    name, encrypt, export.withPasswords, export.sshKeys, export.sshAll
                )
            }
            ImportSection.CONFIRM_IMPORT_PASS -> {
                importUi.onPasswordConfirm(positive, extra.orEmpty())
            }
            ImportSection.CONFIRM_IMPORT -> {
                importUi.onImportConfirm(positive, extra)
            }
        }
    }

    /**
     * Выбор дня недели или времени в строке общего расписания (строка она одна).
     * Новое время или день идут тем же путём, что и правка строки: с предупреждением,
     * если от общего расписания зависят профили.
     */
    internal fun SettingsActivity.onSchedulePicked(id: String, action: String, extra: String?) {
        val row = state.schedRow
        if (id.startsWith(ScheduleEditorUi.DAY_PREFIX)) {
            if (action != ConfirmDialog.ACTION_SELECT) return
            if (ScheduleEditorUi.rowIndexOf(id, ScheduleEditorUi.DAY_PREFIX) != 0) return
            val which = extra?.toIntOrNull() ?: return
            onGeneralRowChange(row.copy(day = which + 1))
        } else {
            if (action != ConfirmDialog.ACTION_POSITIVE) return
            if (ScheduleEditorUi.rowIndexOf(id, ScheduleEditorUi.TIME_PREFIX) != 0) return
            val time = TimePickDialog.parse(extra) ?: return
            onGeneralRowChange(row.copy(hour = time.first, minute = time.second))
        }
    }

    internal fun SettingsActivity.showError(text: String) {
        ConfirmDialog.show(
            this,
            SettingsActivity.CONFIRM_ERROR,
            title = getString(R.string.card_plate_error),
            message = text,
            positive = getString(R.string.browser_got_it)
        )
    }

