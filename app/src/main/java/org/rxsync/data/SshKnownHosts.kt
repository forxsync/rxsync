package org.rxsync.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Доверенные ключи SSH-серверов (host key): общий список для всего приложения.
 * Хранится в приватной папке приложения (known_hosts.json); ключ записи — host:port.
 * Приватных данных здесь нет: только тип ключа и отпечаток SHA-256.
 */
object SshKnownHosts {
    private const val FILE_NAME = "known_hosts.json"
    private val lock = Any()
    private var file: File? = null
    private val entries = ArrayList<Entry>()

    data class Entry(
        val host: String,
        val port: Int,
        val type: String,
        val fingerprint: String,
        val addedAt: Long = System.currentTimeMillis()
    )

    private fun key(host: String, port: Int): String =
        host.trim().lowercase() + ":" + (if (port > 0) port else 22)

    fun init(context: Context) {
        synchronized(lock) {
            if (file != null) return
            file = File(context.applicationContext.filesDir, FILE_NAME)
            loadLocked()
        }
    }

    private fun ensureFile(context: Context) {
        if (file == null) init(context)
    }

    private fun loadLocked() {
        entries.clear()
        val f = file ?: return
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val host = o.optString("host", "")
                if (host.isEmpty()) continue
                entries.add(
                    Entry(
                        host = host,
                        port = o.optInt("port", 22),
                        type = o.optString("type", ""),
                        fingerprint = o.optString("fingerprint", ""),
                        addedAt = o.optLong("addedAt", 0)
                    )
                )
            }
        } catch (e: Exception) {
            f.renameTo(File(f.parentFile, FILE_NAME + ".bad"))
        }
    }

    private fun persistLocked() {
        val f = file ?: return
        val arr = JSONArray()
        for (e in entries) {
            val o = JSONObject()
            o.put("host", e.host)
            o.put("port", e.port)
            o.put("type", e.type)
            o.put("fingerprint", e.fingerprint)
            o.put("addedAt", e.addedAt)
            arr.put(o)
        }
        val tmp = File(f.parentFile, FILE_NAME + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(f)) {
            f.writeText(arr.toString())
            tmp.delete()
        }
    }

    fun get(context: Context, host: String, port: Int): Entry? = synchronized(lock) {
        ensureFile(context)
        val k = key(host, port)
        entries.firstOrNull { key(it.host, it.port) == k }
    }

    /** Сохраняет доверие к ключу сервера (заменяет прежнюю запись для этого host:port). */
    fun trust(context: Context, host: String, port: Int, type: String, fingerprint: String) {
        synchronized(lock) {
            ensureFile(context)
            val k = key(host, port)
            entries.removeAll { key(it.host, it.port) == k }
            entries.add(Entry(host.trim(), if (port > 0) port else 22, type, fingerprint))
            persistLocked()
        }
    }

    /** Сбрасывает доверие: при следующем подключении отпечаток спросят заново. */
    fun forget(context: Context, host: String, port: Int) {
        synchronized(lock) {
            ensureFile(context)
            val k = key(host, port)
            if (entries.removeAll { key(it.host, it.port) == k }) persistLocked()
        }
    }

    fun all(context: Context): List<Entry> = synchronized(lock) {
        ensureFile(context)
        ArrayList(entries)
    }

    /** Импорт: полная замена списка (перенос на другое устройство). */
    fun replaceAll(context: Context, list: List<Entry>) {
        synchronized(lock) {
            ensureFile(context)
            entries.clear()
            entries.addAll(list)
            persistLocked()
        }
    }

    /** Импорт с добавлением: добавляются только отсутствующие host:port, существующее доверие не трогаем. */
    fun mergeMissing(context: Context, list: List<Entry>) {
        synchronized(lock) {
            ensureFile(context)
            val existing = entries.map { key(it.host, it.port) }.toHashSet()
            var changed = false
            for (e in list) {
                val k = key(e.host, e.port)
                if (existing.contains(k)) continue
                entries.add(e)
                existing.add(k)
                changed = true
            }
            if (changed) persistLocked()
        }
    }
}
