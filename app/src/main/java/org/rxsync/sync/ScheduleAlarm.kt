package org.rxsync.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.rxsync.data.AppSettings
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Schedule

/**
 * Будильник синхронизации по расписанию: считает ближайший запуск (общее расписание
 * из настроек и своё расписание профилей), ставит системный будильник и определяет,
 * какие профили пора запускать.
 */
object ScheduleAlarm {

    const val ACTION_ALARM = "org.rxsync.app.SCHEDULE_ALARM"
    private const val REQUEST_CODE = 4242

    /** Общее время из настроек приложения (одно); пустое — ежедневно в 08:00. */
    fun generalRow(context: Context): Schedule.Row =
        Schedule.parse(AppSettings.scheduleRows(context)).first()

    /** Профили, которые вообще могут запускаться по расписанию (активные и с включённой галкой). */
    private fun scheduledProfiles(context: Context): List<Profile> =
        ProfileStore.all().filter { it.active && it.schedEnabled }

    /**
     * Участвует ли профиль в синхронизации по расписанию: включена галка у профиля,
     * профиль активен и либо у него своё расписание, либо включено общее.
     */
    fun usesSchedule(context: Context, profile: Profile): Boolean {
        if (!profile.active) return false
        // Связанный профиль запускается сам, без ручного старта: сразу после успешного
        // ведущего (галка «После успешного выполнения связанной задачи») — тогда это «Авто».
        if (profile.linkLeaderId.isNotEmpty() && profile.runAfterLeader) return true
        if (profile.schedEnabled) return profile.schedOwn || AppSettings.scheduleEnabled(context)
        return false
    }

    /** Ближайший запуск по расписанию (мс); 0 — запускать по расписанию нечего. */
    fun nextTrigger(context: Context): Long {
        ProfileStore.init(context)
        val now = System.currentTimeMillis()
        var best = 0L
        val profiles = scheduledProfiles(context)
        if (profiles.isEmpty()) return 0L

        if (AppSettings.scheduleEnabled(context) && profiles.any { !it.schedOwn }) {
            val t = Schedule.nextTime(Schedule.parse(AppSettings.scheduleRows(context)), now)
            if (t > 0) best = t
        }
        for (p in profiles) {
            if (!p.schedOwn) continue
            val t = Schedule.nextTime(Schedule.parse(p.schedRows), now)
            if (t > 0 && (best == 0L || t < best)) best = t
        }
        return best
    }

    /** Пересчитывает и ставит будильник на ближайший запуск (или снимает его). */
    fun reload(context: Context) {
        try {
            val app = context.applicationContext
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = alarmIntent(app)
            am.cancel(pi)
            val next = nextTrigger(app)
            if (next <= 0) return
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            } catch (e: SecurityException) {
                // Точные будильники запрещены системой — ставим обычный «с пробуждением».
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            }
        } catch (e: Exception) {
            Diag.warn("ScheduleAlarm", e)
        }
    }

    /** Снимает будильник (расписание выключено, профили удалены). */
    fun cancel(context: Context) {
        try {
            val app = context.applicationContext
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(alarmIntent(app))
        } catch (e: Exception) {
            Diag.warn("ScheduleAlarm", e)
        }
    }

    /**
     * Какие профили пора запускать: сработавшие строки расписания в интервале (from, to].
     * Берутся только активные и настроенные профили.
     */
    fun dueProfiles(context: Context, from: Long, to: Long): List<Profile> {
        ProfileStore.init(context)
        val globalOn = AppSettings.scheduleEnabled(context)
        val globalRows = Schedule.parse(AppSettings.scheduleRows(context))
        val globalDue = globalOn && Schedule.firedBetween(globalRows, from, to)
        val due = ArrayList<Profile>()
        for (p in ProfileStore.all()) {
            if (!p.active || !p.schedEnabled) continue
            if (RsyncRunner.validate(context, p) != null) continue
            val hit = if (p.schedOwn) {
                Schedule.firedBetween(Schedule.parse(p.schedRows), from, to)
            } else {
                globalDue
            }
            if (hit) due.add(p)
        }
        return due
    }

    private fun alarmIntent(context: Context): PendingIntent {
        val i = Intent(context, ScheduleReceiver::class.java).setAction(ACTION_ALARM)
        return PendingIntent.getBroadcast(
            context, REQUEST_CODE, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
