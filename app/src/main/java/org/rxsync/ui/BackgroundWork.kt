package org.rxsync.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import org.rxsync.data.Diag

/**
 * Работа приложения в фоне: Android по умолчанию ограничивает фоновые задачи
 * (экономия батареи), и синхронизация по расписанию может не сработать.
 * Здесь — проверка разрешения «не экономить батарею» и переход в системное окно,
 * где его выдают.
 */
object BackgroundWork {

    /** Разрешено ли приложению работать в фоне без ограничений батареи. */
    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Открывает системное окно, где приложению разрешают работу в фоне:
     * сначала — запрос «не оптимизировать батарею» для Rxsync, если он недоступен —
     * список приложений с такой настройкой, затем — экран приложения в системе.
     */
    @SuppressLint("BatteryLife")
    fun openAllowScreen(context: Context) {
        val candidates = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= 23) {
            candidates.add(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:" + context.packageName))
            )
            candidates.add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        candidates.add(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:" + context.packageName))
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
