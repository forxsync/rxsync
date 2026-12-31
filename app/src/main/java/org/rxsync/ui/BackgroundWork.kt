package org.rxsync.ui

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri

/** Работа приложения в фоне: Android по умолчанию ограничивает фоновые задачи (экономия батареи), и
 * синхронизация по расписанию может не сработать. */
object BackgroundWork {

    /** Разрешено ли приложению работать в фоне без ограничений батареи. */
    fun allowed(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (e: Exception) {
            false
        }
    }

    /** Открывает системный список приложений для «оптимизации батареи»: прямой запрос требует
     * отдельного разрешения и не показывается. */
    fun openAllowScreen(context: Context) {
        val candidates = ArrayList<Intent>()
        candidates.add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        candidates.add(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(("package:" + context.packageName).toUri())
        )
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (ignored: Exception) {
                // Это действие недоступно — пробуем следующее.
            }
        }
    }
}
