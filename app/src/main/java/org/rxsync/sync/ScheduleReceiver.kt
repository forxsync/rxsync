package org.rxsync.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.rxsync.data.AppSettings
import org.rxsync.data.Diag
import org.rxsync.data.ProfileStore

/**
 * Приём будильника расписания: находит профили, у которых наступило время, и запускает
 * их синхронизацию. После перезагрузки телефона, обновления приложения, смены времени
 * или часового пояса будильник ставится заново.
 */
class ScheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        try {
            when (intent?.action) {
                ScheduleAlarm.ACTION_ALARM -> fire(app)
                Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> ScheduleAlarm.reload(app)
            }
        } catch (e: Exception) {
            Diag.warn("ScheduleReceiver", e)
        }
    }

    private fun fire(context: Context) {
        ProfileStore.init(context)
        val now = System.currentTimeMillis()
        val last = AppSettings.scheduleLastFire(context)
        // Если расписание ещё не срабатывало или телефон был выключен, смотрим последние
        // 12 часов: так запуск не потеряется из-за режима экономии энергии.
        var from = if (last > 0) last else now - 12L * 3600L * 1000L
        if (from >= now) from = now - 60L * 1000L

        val due = ScheduleAlarm.dueProfiles(context, from, now)
        ScheduleAlarm.reload(context)
        if (due.isEmpty()) {
            AppSettings.setScheduleLastFire(context, now)
            return
        }
        // Время срабатывания отмечаем только после того, как служба действительно
        // запущена: иначе при сбое старта запуск потерялся бы до следующего раза.
        if (SyncService.start(context, due.map { it.id })) {
            AppSettings.setScheduleLastFire(context, now)
        }
    }
}
