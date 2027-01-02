package org.rxsync.sync

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.BatteryManager
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.ui.Str

/** Условия запуска синхронизации из общих настроек: сеть, зарядка, уровень заряда, экономия
 * трафика. Причина отказа — текст для сообщения или журнала профиля; null — запуск разрешён. */
object RunRule {

    enum class Block { CHARGE, BATTERY, DATA_SAVER, METERED }

    /** Первое невыполненное условие или null. [level] меньше 0 — уровень неизвестен, не проверяется. */
    fun block(
        chargeOnly: Boolean,
        charging: Boolean,
        minLevel: Int,
        level: Int,
        dataSaverRule: Boolean,
        dataSaver: Boolean,
        metered: Boolean
    ): Block? {
        if (chargeOnly && !charging) return Block.CHARGE
        if (minLevel in 1..100 && level in 0..100 && level < minLevel) return Block.BATTERY
        if (dataSaverRule && dataSaver) return Block.DATA_SAVER
        if (dataSaverRule && metered) return Block.METERED
        return null
    }

    fun denyReason(context: Context): String? {
        NetRule.denyReason(context)?.let { return it }
        val chargeOnly = AppSettings.chargeOnly(context)
        val minLevel = AppSettings.batteryMin(context)
        val dataRule = AppSettings.dataSaverRule(context)
        if (!chargeOnly && minLevel <= 0 && !dataRule) return null
        val app = context.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val dataSaver = cm?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        val metered = cm?.isActiveNetworkMetered == true
        val state = battery(app)
        val charging = state?.second == true
        val level = state?.first ?: -1
        return when (block(chargeOnly, charging, minLevel, level, dataRule, dataSaver, metered)) {
            Block.CHARGE -> Str.get(R.string.cond_err_charge)
            Block.BATTERY -> Str.get(R.string.cond_err_battery, minLevel)
            Block.DATA_SAVER -> Str.get(R.string.cond_err_data_saver)
            Block.METERED -> Str.get(R.string.cond_err_metered)
            null -> null
        }
    }

    /** Уровень заряда в процентах и идёт ли зарядка по последней системной сводке о батарее;
     * null — если система её не сообщает. */
    private fun battery(context: Context): Pair<Int, Boolean>? {
        val i = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (e: Exception) {
            null
        }
        if (i != null) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (level >= 0 && scale > 0) {
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                return level * 100 / scale to charging
            }
        }
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return null
        val cap = try {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        } catch (e: Exception) {
            -1
        }
        val charging = try {
            bm.isCharging
        } catch (e: Exception) {
            false
        }
        return if (cap in 0..100) cap to charging else null
    }
}
