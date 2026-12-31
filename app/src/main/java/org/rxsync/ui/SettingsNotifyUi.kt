package org.rxsync.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import android.view.View
import androidx.core.app.NotificationManagerCompat
import org.rxsync.app.R
import org.rxsync.sync.ScheduleAlarm

/** Настройки: системные уведомления, разрешение работы в фоне и точные будильники. */

    // ---------- системные уведомления ----------

    /** Статус справа от кнопки «Разрешить»: «Разрешено» или «Запрещено». */
    internal fun SettingsActivity.updateBackgroundUi() {
        val ok = BackgroundWork.allowed(this)
        val pal = AppTheme.palette()
        binding.setBgStatus.text = getString(if (ok) R.string.settings_bg_allowed else R.string.settings_bg_denied)
        binding.setBgStatus.setTextColor(if (ok) pal.ok else pal.accent)
    }

    /**
     * Блок точных будильников (Android 12+): показывается, когда расписание используется,
     * — с кнопкой перехода в системный экран разрешения и статусом.
     */
    internal fun SettingsActivity.updateExactUi() {
        val used = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ScheduleAlarm.nextTrigger(this) > 0
        binding.setExactBlock.visibility = if (used) View.VISIBLE else View.GONE
        if (!used) return
        val ok = ScheduleAlarm.canExact(this)
        val pal = AppTheme.palette()
        binding.setExactStatus.text = getString(if (ok) R.string.settings_exact_granted else R.string.settings_exact_denied)
        binding.setExactStatus.setTextColor(if (ok) pal.ok else pal.accent)
    }

    /** Системный экран разрешения точных будильников (Android 12+). */
    internal fun SettingsActivity.openExactAlarmSettings() {
        if (!ScheduleAlarm.openExactSettings(this)) {
            Toast.makeText(this, R.string.settings_err_sys_settings, Toast.LENGTH_SHORT).show()
        }
    }

    internal fun SettingsActivity.updateSysNotifLink() {
        val enabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        binding.setSysNotif.visibility = if (enabled) View.GONE else View.VISIBLE
    }

    internal fun SettingsActivity.openSystemNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.settings_err_sys_settings, Toast.LENGTH_SHORT).show()
        }
    }

