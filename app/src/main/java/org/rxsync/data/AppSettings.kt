package org.rxsync.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Настройки приложения (не профилей): уведомления, вид обзора папок, расписание, ограничение по
 * Wi-Fi и последняя папка экспорта резервной копии. */
object AppSettings {
    private const val PREFS = "rxsync_settings"
    private const val BROWSER_PREFS = "rxsync_browser"

    private const val K_NOTIFICATIONS_ENABLED = "notifications_enabled"
    private const val K_NOTIFICATIONS_SILENT = "notifications_silent"
    private const val K_EXPORT_DIR = "export_dir"

    private const val K_SCHEDULE_ENABLED = "schedule_enabled"
    private const val K_SCHEDULE_ROWS = "schedule_rows"
    private const val K_SCHEDULE_LAST_FIRE = "schedule_last_fire"
    private const val K_SCHEDULE_RETRY_COUNT = "schedule_retry_count"

    private const val K_WIFI_ONLY = "wifi_only"
    private const val K_WIFI_SSID_ONLY = "wifi_ssid_only"
    private const val K_WIFI_SSIDS = "wifi_ssids"

    private const val K_BG_PROMPT_SHOWN = "bg_prompt_shown"

    private const val K_NOTIF_PROMPT_SHOWN = "notif_prompt_shown"

    private const val K_TRASH_DAYS = "trash_days"
    private const val K_TRASH_WARN_OFF = "trash_delete_warn_off"
    private const val K_TRASH_WARNED = "trash_size_warned"

    private const val K_SHOW_FILES = "show_files"
    private const val K_HIDE_HIDDEN = "hide_hidden"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun browser(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(BROWSER_PREFS, Context.MODE_PRIVATE)

    fun notificationsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(K_NOTIFICATIONS_ENABLED, true)

    fun setNotificationsEnabled(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_NOTIFICATIONS_ENABLED, value) }
    }

    fun notificationsSilent(context: Context): Boolean =
        prefs(context).getBoolean(K_NOTIFICATIONS_SILENT, true)

    fun setNotificationsSilent(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_NOTIFICATIONS_SILENT, value) }
    }

    fun showFiles(context: Context): Boolean =
        browser(context).getBoolean(K_SHOW_FILES, true)

    fun setShowFiles(context: Context, value: Boolean) {
        browser(context).edit { putBoolean(K_SHOW_FILES, value) }
    }

    fun hideHidden(context: Context): Boolean =
        browser(context).getBoolean(K_HIDE_HIDDEN, true)

    fun setHideHidden(context: Context, value: Boolean) {
        browser(context).edit { putBoolean(K_HIDE_HIDDEN, value) }
    }

    fun scheduleEnabled(context: Context): Boolean =
        prefs(context).getBoolean(K_SCHEDULE_ENABLED, false)

    fun setScheduleEnabled(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_SCHEDULE_ENABLED, value) }
    }

    fun scheduleRows(context: Context): String =
        prefs(context).getString(K_SCHEDULE_ROWS, "") ?: ""

    fun setScheduleRows(context: Context, json: String) {
        prefs(context).edit { putString(K_SCHEDULE_ROWS, json) }
    }

    fun scheduleLastFire(context: Context): Long =
        prefs(context).getLong(K_SCHEDULE_LAST_FIRE, 0L)

    fun setScheduleLastFire(context: Context, value: Long) {
        prefs(context).edit { putLong(K_SCHEDULE_LAST_FIRE, value) }
    }

    fun scheduleRetryCount(context: Context): Int =
        prefs(context).getInt(K_SCHEDULE_RETRY_COUNT, 0)

    fun setScheduleRetryCount(context: Context, value: Int) {
        prefs(context).edit { putInt(K_SCHEDULE_RETRY_COUNT, value) }
    }

    fun wifiOnly(context: Context): Boolean =
        prefs(context).getBoolean(K_WIFI_ONLY, false)

    fun setWifiOnly(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_WIFI_ONLY, value) }
    }

    /** Ограничить запуск списком сетей Wi-Fi (действует при включённом [wifiOnly]). */
    fun wifiSsidOnly(context: Context): Boolean =
        prefs(context).getBoolean(K_WIFI_SSID_ONLY, false)

    fun setWifiSsidOnly(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_WIFI_SSID_ONLY, value) }
    }

    fun wifiSsids(context: Context): String =
        prefs(context).getString(K_WIFI_SSIDS, "") ?: ""

    fun setWifiSsids(context: Context, value: String) {
        prefs(context).edit { putString(K_WIFI_SSIDS, value) }
    }

    /** Показывали ли уже окно-предложение отключить оптимизацию батареи (один раз после установки). */
    fun bgPromptShown(context: Context): Boolean =
        prefs(context).getBoolean(K_BG_PROMPT_SHOWN, false)

    fun setBgPromptShown(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_BG_PROMPT_SHOWN, value) }
    }

    fun notifPromptShown(context: Context): Boolean =
        prefs(context).getBoolean(K_NOTIF_PROMPT_SHOWN, false)

    fun setNotifPromptShown(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_NOTIF_PROMPT_SHOWN, value) }
    }

    /** Условие запуска «только при зарядке». */
    fun chargeOnly(context: Context): Boolean = prefs(context).getBoolean("condChargeOnly", false)

    fun setChargeOnly(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean("condChargeOnly", value) }
    }

    /** Условие запуска «заряд не ниже, %»: 0 — не проверять. */
    fun batteryMin(context: Context): Int = prefs(context).getInt("condBatteryMin", 0).coerceIn(0, 100)

    fun setBatteryMin(context: Context, value: Int) {
        prefs(context).edit { putInt("condBatteryMin", value.coerceIn(0, 100)) }
    }

    /** Условие запуска «не запускать при экономии трафика». */
    fun dataSaverRule(context: Context): Boolean = prefs(context).getBoolean("condDataSaver", false)

    fun setDataSaverRule(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean("condDataSaver", value) }
    }

    /** Что запускает плитка быстрых настроек: код профиля; пусто — все профили. */
    fun tileProfile(context: Context): String = prefs(context).getString("tileProfile", "") ?: ""

    fun setTileProfile(context: Context, id: String) {
        prefs(context).edit { putString("tileProfile", id) }
    }

    /** Разрешить внешний запуск широковещательным Intent из других приложений (Tasker и подобные). */
    fun externalRun(context: Context): Boolean = prefs(context).getBoolean("externalRun", false)

    fun setExternalRun(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean("externalRun", value) }
    }

    /** Признак ярлыков: случайное значение, создаётся один раз и хранится в настройках. */
    fun shortcutToken(context: Context): String {
        val p = prefs(context)
        val cur = p.getString("shortcutToken", "") ?: ""
        if (cur.isNotEmpty()) return cur
        val token = java.util.UUID.randomUUID().toString().replace("-", "")
        p.edit { putString("shortcutToken", token) }
        return token
    }

    /** Предохранитель массового удаления: включён и порог числа удаляемых файлов. */
    fun deleteGuard(context: Context): Boolean = prefs(context).getBoolean("deleteGuard", true)

    fun setDeleteGuard(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean("deleteGuard", value) }
    }

    fun deleteGuardCount(context: Context): Int = prefs(context).getInt("deleteGuardCount", 50)

    fun setDeleteGuardCount(context: Context, count: Int) {
        prefs(context).edit { putInt("deleteGuardCount", count) }
    }

    fun trashDays(context: Context): Int =
        org.rxsync.ops.TrashRules.clampDays(prefs(context).getInt(K_TRASH_DAYS, org.rxsync.ops.TrashRules.DAYS_DEFAULT))

    fun setTrashDays(context: Context, days: Int) {
        prefs(context).edit { putInt(K_TRASH_DAYS, org.rxsync.ops.TrashRules.clampDays(days)) }
    }

    /** Не показывать предупреждение «Объекты нельзя будет восстановить» перед удалением навсегда. */
    fun trashDeleteWarnOff(context: Context): Boolean =
        prefs(context).getBoolean(K_TRASH_WARN_OFF, false)

    fun setTrashDeleteWarnOff(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_TRASH_WARN_OFF, value) }
    }

    /** Показывали ли уже предупреждение о размере корзины больше 1 ГБ для профиля [profileId]. */
    fun trashSizeWarned(context: Context, profileId: String): Boolean =
        prefs(context).getStringSet(K_TRASH_WARNED, emptySet())?.contains(profileId) == true

    fun setTrashSizeWarned(context: Context, profileId: String) {
        val cur = prefs(context).getStringSet(K_TRASH_WARNED, emptySet())?.toHashSet() ?: HashSet()
        cur.add(profileId)
        prefs(context).edit { putStringSet(K_TRASH_WARNED, cur) }
    }

    /** URI папки последнего сохранения резервной копии (дерево SAF); пусто — не выбирали. */
    fun exportDir(context: Context): String =
        prefs(context).getString(K_EXPORT_DIR, "") ?: ""

    fun setExportDir(context: Context, uri: String) {
        prefs(context).edit { putString(K_EXPORT_DIR, uri) }
    }
}
