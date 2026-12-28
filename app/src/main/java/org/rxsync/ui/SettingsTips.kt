package org.rxsync.ui

import org.rxsync.app.R

/** Пояснения к пунктам экрана «Настройки» (значок «i» у названия пункта). */
object SettingsTips {

    val ALL: List<InfoTipUi.Tip> = listOf(
        InfoTipUi.Tip(R.id.set_notifications, R.string.settings_notif_enable, R.string.tip_set_notifications_text),
        InfoTipUi.Tip(R.id.set_silent, R.string.settings_notif_silent, R.string.tip_set_silent_text),
        InfoTipUi.Tip(R.id.set_sched_enabled, R.string.settings_sched_enable, R.string.tip_set_sched_enabled_text),
        InfoTipUi.Tip(R.id.label_set_sched_rows, R.string.settings_sched_time, R.string.tip_label_set_sched_rows_text),
        InfoTipUi.Tip(R.id.label_set_exact, R.string.settings_exact_title, R.string.tip_set_exact_text),
        InfoTipUi.Tip(R.id.set_wifi_only, R.string.settings_wifi_only, R.string.tip_set_wifi_only_text),
        InfoTipUi.Tip(R.id.set_wifi_ssid_only, R.string.settings_wifi_ssid_only, R.string.tip_set_wifi_ssid_only_text),
        InfoTipUi.Tip(R.id.set_wifi_ssids, R.string.tip_set_wifi_ssids_title, R.string.tip_set_wifi_ssids_text),
        InfoTipUi.Tip(R.id.label_set_bg, R.string.settings_bg_title, R.string.tip_label_set_bg_text),
        InfoTipUi.Tip(R.id.set_encrypt, R.string.settings_export_encrypt, R.string.tip_set_encrypt_text),
        InfoTipUi.Tip(R.id.set_with_passwords, R.string.settings_export_include_passwords, R.string.tip_set_with_passwords_text),
        InfoTipUi.Tip(R.id.set_ssh_keys, R.string.settings_export_include_keys, R.string.tip_set_ssh_keys_text),
        InfoTipUi.Tip(R.id.set_ssh_all, R.string.settings_export_keys_all, R.string.tip_set_ssh_all_text),
        InfoTipUi.Tip(R.id.set_export_dir, R.string.tip_set_export_dir_title, R.string.tip_set_export_dir_text),
        InfoTipUi.Tip(R.id.set_import_title, R.string.settings_import_title, R.string.tip_set_import_title_text)
    )
}
