package org.rxsync.ui

import android.view.View
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.ProfileStore
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.RunTileService
import org.rxsync.sync.ScheduleAlarm


/** Блок «Выбор языка» в самом верху настроек: «Как в системе», «Русский», «Китайский», «Английский». */
internal fun SettingsActivity.setupLanguage() {
    val title = binding.setLangTitle
    title.text = Lang.blockTitle()
    val spinner = binding.setLangSpinner
    spinner.adapter = AppTheme.spinnerAdapter(
        this, Lang.ORDER.map { Lang.itemLabel(it) }
    )
    val cur = LangPick.posOf(Lang.selected(this))
    spinner.setSelection(cur)
    spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
            val code = LangPick.codeAt(position) ?: return
            if (Lang.selected(this@setupLanguage) == code) return
            Lang.set(this@setupLanguage, code)
            AppTheme.refresh(this@setupLanguage)
            // Язык сменился — пересобираем экран целиком на новом языке.
            recreate()
        }
        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
    }
}

/** Плитка быстрых настроек: что она запускает — все профили или один выбранный. */
internal fun SettingsActivity.setupTile() {
    val items = ArrayList<String>()
    val codes = ArrayList<String>()
    items.add(getString(R.string.tile_all))
    codes.add("")
    val active = ProfileCards.batchItems(ProfileStore.all()) { RsyncRunner.validate(this, it) == null }
    for (p in active) {
        items.add(p.name)
        codes.add(p.id)
    }
    state.tileIds = codes
    val spinner = tileSpinner
    spinner.adapter = AppTheme.spinnerAdapter(this, items)
    spinner.setSelection(codes.indexOf(AppSettings.tileProfile(this)).coerceAtLeast(0))
    spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
            val code = codes.getOrNull(position) ?: return
            if (code == AppSettings.tileProfile(this@setupTile)) return
            AppSettings.setTileProfile(this@setupTile, code)
            RunTileService.requestUpdate(this@setupTile)
        }
        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
    }
}

internal fun SettingsActivity.rebuildAppearance() {
    val box = binding.setAppearanceBox
    AppearanceSettingsUi.build(this, box) { rebuild ->
        AppTheme.refresh(this)
        // Акцент или тема сменились: часть видов (галки, кнопки, шапка) уже создана
        // со старым цветом из разметки — пересоздаём экран целиком.
        if (rebuild && (AppTheme.palette().accent != state.uiAccent ||
                AppTheme.choice(this, AppTheme.resolvedKind(this)) != state.uiChoice)) {
            recreate()
            return@build
        }
        applyBackground()
        applyShadowsToContent()
        if (rebuild) {
            rebuildAppearance()
            applyShadowsToContent()
        }
    }
}

internal fun SettingsActivity.bind() {
    loading = true
    val notif = AppSettings.notificationsEnabled(this)
    binding.setNotifications.isChecked = notif
    binding.setSilent.isChecked = AppSettings.notificationsSilent(this)
    binding.setSilent.isEnabled = notif
    binding.setWifiOnly.isChecked = AppSettings.wifiOnly(this)
    binding.setWifiSsidOnly.isChecked = AppSettings.wifiSsidOnly(this)
    binding.setWifiSsids.setText(AppSettings.wifiSsids(this))
    binding.setChargeOnly.isChecked = AppSettings.chargeOnly(this)
    binding.setBatteryMin.setText(String.format(java.util.Locale.ROOT, "%d", AppSettings.batteryMin(this)))
    binding.setDataSaver.isChecked = AppSettings.dataSaverRule(this)
    binding.setTrashDays.setText(String.format(java.util.Locale.ROOT, "%d", AppSettings.trashDays(this)))
    externalRun.isChecked = AppSettings.externalRun(this)
    binding.setDeleteGuard.isChecked = AppSettings.deleteGuard(this)
    binding.setDeleteGuardCount.setText(String.format(java.util.Locale.ROOT, "%d", AppSettings.deleteGuardCount(this)))
    binding.setDeleteGuardCount.isEnabled = AppSettings.deleteGuard(this)
    binding.setSchedEnabled.isChecked = AppSettings.scheduleEnabled(this)
    state.schedRow = ScheduleAlarm.generalRow(this)
    loading = false
    updateWifiUi()
    updateScheduleUi()
    if (!notif) Notifier.cancelAll(this)
    export.update()
    updateDirLabel()
    updateSysNotifLink()
}

object SettingsTips {

    val ALL: List<InfoTipUi.Tip> = listOf(
        InfoTipUi.Tip(R.id.set_notifications, R.string.settings_notif_enable, R.string.tip_set_notifications_text),
        InfoTipUi.Tip(R.id.set_silent, R.string.settings_notif_silent, R.string.tip_set_silent_text),
        InfoTipUi.Tip(R.id.set_sched_enabled, R.string.settings_sched_enable, R.string.tip_set_sched_enabled_text),
        InfoTipUi.Tip(R.id.label_set_sched_rows, R.string.settings_sched_time, R.string.tip_label_set_sched_rows_text),
        InfoTipUi.Tip(R.id.label_set_trash_days, R.string.settings_trash_days, R.string.tip_set_trash_days_text),
        InfoTipUi.Tip(R.id.label_set_delete_guard_count, R.string.settings_delete_guard_count, R.string.tip_set_delete_guard_text),
        InfoTipUi.Tip(R.id.label_set_exact, R.string.settings_exact_title, R.string.tip_set_exact_text),
        InfoTipUi.Tip(R.id.set_wifi_only, R.string.settings_wifi_only, R.string.tip_set_wifi_only_text),
        InfoTipUi.Tip(R.id.set_wifi_ssid_only, R.string.settings_wifi_ssid_only, R.string.tip_set_wifi_ssid_only_text),
        InfoTipUi.Tip(R.id.set_wifi_ssids, R.string.tip_set_wifi_ssids_title, R.string.tip_set_wifi_ssids_text),
        InfoTipUi.Tip(R.id.set_charge_only, R.string.settings_charge_only, R.string.tip_set_charge_only_text),
        InfoTipUi.Tip(R.id.label_set_battery_min, R.string.settings_battery_min, R.string.tip_set_battery_min_text),
        InfoTipUi.Tip(R.id.set_data_saver, R.string.settings_data_saver, R.string.tip_set_data_saver_text),
        InfoTipUi.Tip(R.id.set_external_run, R.string.settings_external_allow, R.string.tip_set_external_text),
        InfoTipUi.Tip(R.id.label_set_tile_action, R.string.settings_tile_action, R.string.tip_set_tile_text),
        InfoTipUi.Tip(R.id.label_set_bg, R.string.settings_bg_title, R.string.tip_label_set_bg_text),
        InfoTipUi.Tip(R.id.set_encrypt, R.string.settings_export_encrypt, R.string.tip_set_encrypt_text),
        InfoTipUi.Tip(R.id.set_with_passwords, R.string.settings_export_include_passwords, R.string.tip_set_with_passwords_text),
        InfoTipUi.Tip(R.id.set_ssh_keys, R.string.settings_export_include_keys, R.string.tip_set_ssh_keys_text),
        InfoTipUi.Tip(R.id.set_ssh_all, R.string.settings_export_keys_all, R.string.tip_set_ssh_all_text),
        InfoTipUi.Tip(R.id.set_export_dir, R.string.tip_set_export_dir_title, R.string.tip_set_export_dir_text),
        InfoTipUi.Tip(R.id.set_import_title, R.string.settings_import_title, R.string.tip_set_import_title_text)
    )
}
