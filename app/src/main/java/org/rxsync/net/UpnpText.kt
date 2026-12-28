package org.rxsync.net

import java.net.URI
import java.util.regex.Pattern

/**
 * Чистые правила чтения описания UPnP-устройства из локальной сети: какой адрес
 * описания можно запрашивать, какой запрос ему послать, где в ответе тело и как
 * взять из него имя устройства. Без Android — проверяются юнит-тестом на JVM.
 *
 * Само соединение открывает [NetDiscovery] обычным TCP-сокетом: системный
 * HttpURLConnection поднимает системный стек TLS даже для http-адреса и на части
 * прошивок Android 12 падает с AssertionError в фоновом потоке поиска.
 */
object UpnpText {

    private val FRIENDLY =
        Pattern.compile("<friendlyName>\\s*(.*?)\\s*</friendlyName>", Pattern.DOTALL)

    /**
     * Адрес описания UPnP, который можно запрашивать: только http и только
     * приватный адрес IPv4 (10.x, 172.16–31.x, 192.168.x). Иначе null.
     */
    fun safeLocation(location: String): String? {
        return try {
            val uri = URI(location.trim())
            if (!"http".equals(uri.scheme, ignoreCase = true)) return null
            val h = uri.host ?: return null
            val parts = h.split(".")
            if (parts.size != 4) return null
            val n = IntArray(4)
            for (i in 0 until 4) {
                if (parts[i].isEmpty() || parts[i].length > 3 || !parts[i].all { it.isDigit() }) return null
                n[i] = parts[i].toInt()
                if (n[i] > 255) return null
            }
            val private = n[0] == 10 ||
                (n[0] == 172 && n[1] in 16..31) ||
                (n[0] == 192 && n[1] == 168)
            if (!private) return null
            location.trim()
        } catch (e: Exception) {
            null
        }
    }

    /** Порт HTTP для адреса описания: указанный в адресе или 80. */
    fun port(uri: URI): Int = if (uri.port > 0) uri.port else 80

    /** Запрос описания по проверенному http-адресу: обычный GET без TLS, соединение закрывается после ответа. */
    fun request(uri: URI): String {
        val path = (uri.rawPath ?: "").ifEmpty { "/" }
        val query = uri.rawQuery
        val target = if (query != null) "$path?$query" else path
        val host = uri.host ?: ""
        val hostHeader = if (uri.port > 0 && uri.port != 80) "$host:${uri.port}" else host
        return "GET $target HTTP/1.0\r\n" +
            "Host: $hostHeader\r\n" +
            "Connection: close\r\n" +
            "\r\n"
    }

    /** Тело HTTP-ответа: всё после первой пустой строки; без заголовков — пустая строка. */
    fun body(raw: String): String {
        val end = raw.indexOf("\r\n\r\n")
        if (end >= 0) return raw.substring(end + 4)
        val lf = raw.indexOf("\n\n")
        if (lf >= 0) return raw.substring(lf + 2)
        return ""
    }

    /** Имя устройства из описания UPnP; при отсутствии — пустая строка. Не длиннее 64 знаков. */
    fun friendlyName(description: String): String {
        val m = FRIENDLY.matcher(description)
        return if (m.find()) (m.group(1) ?: "").trim().take(64) else ""
    }
}
