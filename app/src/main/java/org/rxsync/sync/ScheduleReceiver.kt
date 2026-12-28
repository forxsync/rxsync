package org.rxsync.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.rxsync.data.AppSettings
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.ui.Notifier
import org.rxsync.app.R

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
                // Android 12+: пользователь выдал разрешение на точные будильники — ставим точный.
                android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                    ScheduleAlarm.reload(app)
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
            AppSettings.setScheduleRetryCount(context, 0)
            return
        }
        // Время срабатывания отмечаем только после того, как служба действительно
        // запущена: иначе при сбое старта запуск потерялся бы до следующего раза.
        when (SyncService.start(context, due.map { it.id })) {
            SyncStart.Result.STARTED -> {
                AppSettings.setScheduleLastFire(context, now)
                AppSettings.setScheduleRetryCount(context, 0)
            }
            SyncStart.Result.BLOCKED -> onBlocked(context, due, now)
            SyncStart.Result.FAILED, SyncStart.Result.EMPTY -> {}
        }
    }

    /**
     * Android 12+ не разрешила запустить фоновую службу из фонового будильника. Запуск
     * не отмечаем (он не потерян), пишем причину в журнал профиля и уведомление, а через
     * 15 минут ставим повторный будильник — не больше трёх раз подряд.
     */
    private fun onBlocked(context: Context, due: List<Profile>, now: Long) {
        val text = context.getString(R.string.schedule_blocked_note)
        for (p in due) {
            RsyncRunner.appendNote(context, p.id, text)
            Notifier.blocked(context, p, text)
        }
        val attempts = AppSettings.scheduleRetryCount(context) + 1
        AppSettings.setScheduleRetryCount(context, attempts)
        if (SyncStart.shouldRetry(attempts)) ScheduleAlarm.scheduleRetry(context, now + SyncStart.RETRY_DELAY_MS)
    }
}
