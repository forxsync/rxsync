package org.rxsync.ui

import android.view.View
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.sync.ScheduleAlarm

/** Настройки: выбор языка, блок «Внешний вид» и заполнение полей при открытии. */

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

/** Блок «Внешний вид»: тема, готовая тема, сброс и поправки. */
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

