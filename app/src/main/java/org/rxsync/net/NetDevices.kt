package org.rxsync.net

import java.net.URI
import java.util.regex.Pattern

/** Чистые правила поиска устройств в сети: слияние нескольких служб одного адреса в одну строку,
 * выбор имени и порта службы, разбор ответа SSDP. Без Android — проверяются юнит-тестом на JVM. */
object NetDevices {

    /** Найденное устройство: имя, адрес, порт службы (если есть) и виды служб (FTP, SMB, UPnP). */
    class Device(val name: String, val host: String, val port: Int, val kind: String) {
        val caption: String
            get() {
                val address = if (port > 0) "$host:$port" else host
                return "$name\n$address · $kind"
            }
    }

    /** Поля ответа SSDP, которые нужны поиску: SERVER и LOCATION. */
    class Ssdp(val server: String, val location: String)

    private val CIFS_SUFFIX = Pattern.compile("\\s*\\(CIFS\\)\\s*$", Pattern.CASE_INSENSITIVE)

    fun cleanName(raw: String): String {
        var n = raw.trim()
        // Строка вида «DESKTOP-1: user@example.com:» — часть после «: » не имя.
        val colon = n.indexOf(": ")
        if (colon >= 0) n = n.substring(0, colon).trim()
        n = n.trimEnd(':').trim()
        val br = n.indexOf('[')
        if (br > 0) n = n.substring(0, br).trim()
        n = CIFS_SUFFIX.matcher(n).replaceAll("").trim()
        return n
    }

    /** Поля SERVER и LOCATION из ответа SSDP; имя поля без учёта регистра. */
    fun parseSsdp(text: String): Ssdp {
        var server = ""
        var location = ""
        for (line in text.split("\r\n", "\n")) {
            val i = line.indexOf(':')
            if (i <= 0) continue
            val key = line.substring(0, i).trim().uppercase()
            val value = line.substring(i + 1).trim()
            when (key) {
                "SERVER" -> server = value
                "LOCATION" -> location = value
            }
        }
        return Ssdp(server, location)
    }

    /** Имя устройства из ответа SSDP, пока описание не прочитано: строка SERVER не длиннее 48
     * знаков, иначе запасное имя ([fallback]). */
    fun fallbackName(server: String, fallback: String): String = server.take(48).ifEmpty { fallback }

    /** Хост из проверенной ссылки на описание; пусто или ошибка разбора — адрес отправителя [from]. */
    fun hostOf(location: String?, from: String): String {
        if (location.isNullOrEmpty()) return from
        return try {
            val h = URI(location).host
            if (h.isNullOrEmpty()) from else h
        } catch (ignored: Exception) {
            from
        }
    }

    /** Одно устройство может объявлять несколько служб (например, NAS: _smb._tcp на 445 и
     * _workstation._tcp на 9) и отвечать ещё и по SSDP. */
    class Found {

        private class Item(val host: String) {
            var name: String = ""
            var nameFromMdns: Boolean = false
            val kinds: LinkedHashSet<String> = LinkedHashSet()
            var port: Int = -1
        }

        private val items = LinkedHashMap<String, Item>()

        /** Добавить службу; [fromMdns] — имя взято из mDNS (имя устройства). */
        fun add(rawName: String, host: String, port: Int, kind: String, fromMdns: Boolean) {
            val f = items.getOrPut(host) { Item(host) }
            val n = cleanName(rawName)
            if (n.isNotEmpty()) {
                if (f.name.isEmpty()) {
                    f.name = n
                    f.nameFromMdns = fromMdns
                } else if (fromMdns && !f.nameFromMdns) {
                    // Имя из mDNS (имя устройства) лучше строки SERVER из SSDP.
                    f.name = n
                    f.nameFromMdns = true
                } else if (f.nameFromMdns && fromMdns && n.length < f.name.length &&
                    f.name.startsWith(n, ignoreCase = true)
                ) {
                    // «nas-00-00-00» короче и точнее, чем «nas-00-00-00 (CIFS)».
                    f.name = n
                }
            }
            f.kinds.add(kind)
            // Порт 9 (NetBIOS discard у _workstation._tcp) и 1900 (SSDP) — не порт службы.
            if (port > 0 && port != 9 && port != 1900 && f.port < 0) f.port = port
        }

        fun snapshot(): List<Device> = items.values.map {
            Device(it.name.ifEmpty { it.host }, it.host, it.port, it.kinds.joinToString(", "))
        }

        /** Адреса найденных устройств, у которых ещё нет вида [kind] (например, «SMB»). */
        fun hostsWithout(kind: String): List<String> =
            items.values.filter { !it.kinds.contains(kind) }.map { it.host }
    }
}
