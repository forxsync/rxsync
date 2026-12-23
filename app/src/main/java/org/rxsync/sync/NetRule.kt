package org.rxsync.sync

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import androidx.core.content.ContextCompat
import org.rxsync.data.AppSettings

/**
 * Ограничение запуска синхронизации по сети: «Синхронизировать только по Wi-Fi» и
 * «Только указанные SSID» из общих настроек. Проверяется перед ручным запуском,
 * батчем и запуском по расписанию.
 */
object NetRule {

    /** Разбирает список сетей из настроек: через запятую, точку с запятой или по одной в строке. */
    fun parseSsids(raw: String): List<String> =
        raw.split('\n', '\r', ',', ';').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * Можно ли сейчас запускать синхронизацию. null — можно; иначе готовый текст причины
     * (полное предложение) для сообщения на экране или записи в журнал.
     */
    fun denyReason(context: Context): String? {
        if (!AppSettings.wifiOnly(context)) return null
        if (!isWifi(context)) {
            return "Синхронизация разрешена только по Wi-Fi, а телефон сейчас подключён не к Wi-Fi."
        }
        if (!AppSettings.wifiSsidOnly(context)) return null
        val allowed = parseSsids(AppSettings.wifiSsids(context))
        if (allowed.isEmpty()) {
            return "Список сетей Wi-Fi для синхронизации пуст: укажите сети в общих настройках."
        }
        val current = currentSsid(context)
            ?: return "Не удалось определить имя сети Wi-Fi: проверьте разрешение на геолокацию и что геолокация включена."
        if (allowed.none { it == current }) {
            return "Сеть Wi-Fi «$current» не входит в список разрешённых."
        }
        return null
    }

    /** Есть ли сейчас активное подключение с транспортом Wi-Fi (мобильная сеть не подходит). */
    private fun isWifi(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /**
     * Текущее имя сети Wi-Fi без кавычек; null — если сеть не Wi-Fi, нет разрешения
     * на геолокацию (Android требует его для чтения имени сети) или имя недоступно.
     */
    @Suppress("DEPRECATION")
    private fun currentSsid(context: Context): String? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return null
        val raw = try {
            wm.connectionInfo?.ssid
        } catch (e: SecurityException) {
            null
        } ?: return null
        val ssid = raw.trim().trim('"')
        // Android возвращает «<unknown ssid>», если имя сети недоступно.
        if (ssid.isEmpty() || ssid == "<unknown ssid>") return null
        return ssid
    }
}
