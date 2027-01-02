package org.rxsync.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.rxsync.data.Diag

/** Немедленный будильник для запуска извне: система не разрешает приёмнику трансляции самой
 * запустить фоновую службу (Android 12 и новее), а по будильнику — разрешает. */
object RunAlarm {

    const val ACTION = "org.rxsync.app.RUN_ALARM"
    const val EXTRA_IDS = "ids"
    private const val REQUEST_CODE = 4245
    private const val DELAY_MS = 1000L

    fun schedule(context: Context, ids: List<String>) {
        try {
            val app = context.applicationContext
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val i = Intent(app, RunReceiver::class.java)
                .setAction(ACTION)
                .putStringArrayListExtra(EXTRA_IDS, ArrayList(ids))
            val pi = PendingIntent.getBroadcast(
                app, REQUEST_CODE, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val at = System.currentTimeMillis() + DELAY_MS
            if (ScheduleAlarm.canExact(app)) {
                try {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                    return
                } catch (e: SecurityException) {
                    // Разрешение отняли между проверкой и вызовом — ставим неточный.
                }
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: Exception) {
            Diag.warn("RunAlarm", e)
        }
    }
}
