package org.rxsync.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Настройки приложения (не профилей): уведомления, вид обзора папок,
 * расписание, ограничение по Wi-Fi и последняя папка экспорта резервной копии.
 * Хранятся в приватных SharedPreferences; секретов здесь нет.
 */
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

    /** Предложение отключить экономию батареи уже показывали при запуске приложения. */
    private const val K_BG_PROMPT_SHOWN = "bg_prompt_shown"

    /** Просьба разрешить уведомления (Android 13+) уже показывалась. */
    private const val K_NOTIF_PROMPT_SHOWN = "notif_prompt_shown"

    private const val K_SHOW_FILES = "show_files"
    private const val K_HIDE_HIDDEN = "hide_hidden"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun browser(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(BROWSER_PREFS, Context.MODE_PRIVATE)

    // ---------- Уведомления ----------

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

    // ---------- Обзор папок (те же ключи, что использует BrowserDialog) ----------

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

    // ---------- Синхронизация по расписанию (общее расписание) ----------

    fun scheduleEnabled(context: Context): Boolean =
        prefs(context).getBoolean(K_SCHEDULE_ENABLED, false)

    fun setScheduleEnabled(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_SCHEDULE_ENABLED, value) }
    }

    /** Строки общего расписания (JSON, см. [Schedule]); пусто — ежедневно в 08:00. */
    fun scheduleRows(context: Context): String =
        prefs(context).getString(K_SCHEDULE_ROWS, "") ?: ""

    fun setScheduleRows(context: Context, json: String) {
        prefs(context).edit { putString(K_SCHEDULE_ROWS, json) }
    }

    /** Время последнего срабатывания расписания (мс), 0 — ещё не срабатывало. */
    fun scheduleLastFire(context: Context): Long =
        prefs(context).getLong(K_SCHEDULE_LAST_FIRE, 0L)

    fun setScheduleLastFire(context: Context, value: Long) {
        prefs(context).edit { putLong(K_SCHEDULE_LAST_FIRE, value) }
    }

    /** Сколько повторов подряд уже сделано после отказа системы запустить службу. */
    fun scheduleRetryCount(context: Context): Int =
        prefs(context).getInt(K_SCHEDULE_RETRY_COUNT, 0)

    fun setScheduleRetryCount(context: Context, value: Int) {
        prefs(context).edit { putInt(K_SCHEDULE_RETRY_COUNT, value) }
    }

    // ---------- Ограничение запуска по сети ----------

    /** Запускать синхронизацию только при подключении к Wi-Fi. */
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

    /** Список имён сетей Wi-Fi в том виде, как его ввёл пользователь. */
    fun wifiSsids(context: Context): String =
        prefs(context).getString(K_WIFI_SSIDS, "") ?: ""

    fun setWifiSsids(context: Context, value: String) {
        prefs(context).edit { putString(K_WIFI_SSIDS, value) }
    }

    // ---------- Работа в фоне ----------

    /** Показывали ли уже окно-предложение отключить оптимизацию батареи (один раз после установки). */
    fun bgPromptShown(context: Context): Boolean =
        prefs(context).getBoolean(K_BG_PROMPT_SHOWN, false)

    fun setBgPromptShown(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_BG_PROMPT_SHOWN, value) }
    }

    // ---------- Уведомления в системе ----------

    /** Показывали ли уже просьбу разрешить уведомления (один раз после установки). */
    fun notifPromptShown(context: Context): Boolean =
        prefs(context).getBoolean(K_NOTIF_PROMPT_SHOWN, false)

    fun setNotifPromptShown(context: Context, value: Boolean) {
        prefs(context).edit { putBoolean(K_NOTIF_PROMPT_SHOWN, value) }
    }

    // ---------- Экспорт настроек ----------

    /** URI папки последнего сохранения резервной копии (дерево SAF); пусто — не выбирали. */
    fun exportDir(context: Context): String =
        prefs(context).getString(K_EXPORT_DIR, "") ?: ""

    fun setExportDir(context: Context, uri: String) {
        prefs(context).edit { putString(K_EXPORT_DIR, uri) }
    }
}
