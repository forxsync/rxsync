package org.rxsync.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.View
import androidx.core.content.ContextCompat
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Schedule
import org.rxsync.sync.ScheduleAlarm

/** Настройки: общее расписание и связанные с ним профили. */

/** Строки расписания показываются, только когда синхронизация по расписанию включена. */
internal fun SettingsActivity.updateScheduleUi() {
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
internal fun SettingsActivity.updateWifiUi() {
    val on = binding.setWifiOnly.isChecked
    binding.setWifiBlock.visibility = if (on) View.VISIBLE else View.GONE
    val ssidOn = on && binding.setWifiSsidOnly.isChecked
    binding.setWifiSsidOnly.isEnabled = on
    binding.setWifiSsids.isEnabled = ssidOn
}

internal fun SettingsActivity.hasLocation(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

/** Профили, которые берут время из общих настроек («Как в общих настройках»). */
internal fun SettingsActivity.linkedProfiles(): List<Profile> =
    ProfileStore.all().filter { it.schedEnabled && !it.schedOwn }

internal fun SettingsActivity.profileNames(list: List<Profile>): String =
    SettingsRules.profileNames(list.map { it.name }, getString(R.string.ssh_no_name))

/** Отвязывает профили от общего расписания: их время сохраняется как «Своё расписание». */
internal fun SettingsActivity.detachLinked(list: List<Profile>) {
    val old = Schedule.format(listOf(state.schedRow))
    for (p in list) {
        p.schedOwn = true
        p.schedRows = old
        ProfileStore.save(p)
    }
}

/** Новое общее время: если от него зависят профили — сначала предупредить и сохранить их время. */
internal fun SettingsActivity.onGeneralRowChange(newRow: Schedule.Row) {
    if (newRow == state.schedRow) return
    val linked = linkedProfiles()
    if (linked.isEmpty()) {
        applyGeneralRow(newRow)
        return
    }
    ConfirmDialog.show(
        this,
        SettingsActivity.CONFIRM_SCHED_CHANGE,
        title = getString(R.string.settings_sched_change_title),
        message = getString(
            R.string.settings_sched_change_msg,
            profileNames(linked),
            Schedule.describeRow(this, state.schedRow),
            Schedule.describeRow(this, newRow)
        ),
        positive = getString(R.string.settings_continue),
        negative = getString(R.string.common_cancel),
        extra = Schedule.format(listOf(newRow))
    )
}

internal fun SettingsActivity.applyGeneralRow(row: Schedule.Row) {
    state.schedRow = row
    AppSettings.setScheduleRows(this, Schedule.format(listOf(row)))
    updateScheduleUi()
    ScheduleAlarm.reload(this)
}
