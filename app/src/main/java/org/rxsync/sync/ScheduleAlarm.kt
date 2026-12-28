package org.rxsync.sync

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import org.rxsync.data.AppSettings
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Schedule
import androidx.core.net.toUri

/**
 * Будильник синхронизации по расписанию: считает ближайший запуск (общее расписание
 * из настроек и своё расписание профилей), ставит системный будильник и определяет,
 * какие профили пора запускать.
 */
object ScheduleAlarm {

    const val ACTION_ALARM = "org.rxsync.app.SCHEDULE_ALARM"
    private const val REQUEST_CODE = 4242
    /** Повторный будильник после отказа системы запустить фоновую службу. */
    private const val REQUEST_CODE_RETRY = 4243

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

    /**
     * Можно ли ставить точные будильники. На Android 12 и новее для этого нужно системное
     * разрешение «Будильники и напоминания» (SCHEDULE_EXACT_ALARM), на более старых
     * версиях оно не требуется.
     */
    fun canExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.applicationContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return try {
            am.canScheduleExactAlarms()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Открывает системный экран, где Rxsync разрешают точные будильники (Android 12+).
     * false — экран на устройстве недоступен.
     */
    fun openExactSettings(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val candidates = arrayOf(
            Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                ("package:" + activity.packageName).toUri()
            ),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + activity.packageName).toUri())
        )
        for (intent in candidates) {
            try {
                activity.startActivity(intent)
                return true
            } catch (ignored: Exception) {
                // Это действие на устройстве недоступно — пробуем следующее.
            }
        }
        return false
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
            // Точный будильник — только с разрешения (Android 12+). Без него ставим неточный:
            // система выполнит его с задержкой, но запуск не потеряется — приёмник смотрит
            // расписание за последние 12 часов.
            if (canExact(app)) {
                try {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
                    return
                } catch (e: SecurityException) {
                    // Разрешение отняли между проверкой и вызовом — ставим неточный.
                }
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        } catch (e: Exception) {
            Diag.warn("ScheduleAlarm", e)
        }
    }

    /**
     * Повторная попытка через [at] (мс): ставится неточным будильником — он не требует
     * разрешения на точные будильники и срабатывает даже в режиме экономии энергии.
     * Приёмник тот же [ScheduleReceiver], он снова проверит, какие профили пора запускать.
     */
    fun scheduleRetry(context: Context, at: Long) {
        try {
            val app = context.applicationContext
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val i = Intent(app, ScheduleReceiver::class.java).setAction(ACTION_ALARM)
            val pi = PendingIntent.getBroadcast(
                app, REQUEST_CODE_RETRY, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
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
