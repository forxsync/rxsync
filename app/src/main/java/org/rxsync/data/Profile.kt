package org.rxsync.data

import org.json.JSONArray
import org.json.JSONObject

/** Направление синхронизации. */
object Direction {
    const val TO_SERVER = "to_server"
    const val FROM_SERVER = "from_server"
    const val LOCAL = "local"
}

/** Тип доступа для обзора папок на сервере. */
object Access {
    const val FTP = "ftp"
    const val FTPS = "ftps"
    const val SFTP = "sftp"
}

/** Как входить в rsync-демон: по логину с паролем или анонимно (модуль без auth users). */
object RsyncAuth {
    const val LOGIN = "login"
    const val ANONYMOUS = "anonymous"
}

/** Протокол синхронизации с сервером. Пока используется только демон; SSH — в 0.8.1. */
object Protocol {
    const val DAEMON = "daemon"
    const val SSH = "ssh"
}

/** Как входить по SSH: по ключу или по паролю. */
object SshAuth {
    const val KEY = "key"
    const val PASSWORD = "password"
}

/** Сеть: локальная или интернет. */
object Network {
    const val LAN = "lan"
    const val INTERNET = "internet"
}

/** Профиль синхронизации. Хранится в profiles.json. Пароль — отдельно, в Secrets. */
data class Profile(
    val id: String,
    var name: String = "",
    var direction: String = Direction.TO_SERVER,
    var network: String = Network.LAN,
    var host: String = "",
    var port: Int = 873,
    var rsyncUser: String = "",
    /** Вход в rsync-демон: login (логин и пароль) или anonymous. */
    var rsyncAuth: String = RsyncAuth.LOGIN,
    /** Протокол синхронизации с сервером: daemon (rsync-демон) или ssh (rsync через SSH). */
    var protocol: String = Protocol.DAEMON,
    var ftpUser: String = "",
    /** Порт обычного FTP. */
    var ftpPort: Int = 21,
    /** Порт FTPS (AUTH TLS). */
    var ftpsPort: Int = 21,
    /** FTP поверх TLS (явный FTPS, AUTH TLS). Для SFTP не используется, см. access. */
    var ftpSecure: Boolean = true,
    /** Режим совместимости FTPS: предлагать только устаревшие TLS 1.1/1.0 (старые серверы). */
    var ftpCompatTls: Boolean = false,
    /** Тип доступа для обзора папок: ftp / ftps / sftp. Старые профили — по ftpSecure. */
    var access: String = Access.FTPS,
    /** Порт SSH (SFTP-обзор; позже — rsync через SSH). */
    var sshPort: Int = 22,
    /** Логин SSH. */
    var sshUser: String = "",
    /** Вход по SSH: key или password. */
    var sshAuth: String = SshAuth.KEY,
    /** id выбранного ключа из SshKeys; пусто — ключ не выбран. */
    var sshKeyId: String = "",
    /** Путь к rsync на сервере (для rsync через SSH; по умолчанию rsync). */
    var sshRsyncPath: String = "rsync",
    /** Корень путей SFTP-подключения: реальный путь сервера, который SFTP видит как «/». */
    var sshRoot: String = "/",
    /** Использовать SSH-логин (и порт) SFTP-обзора для rsync через SSH. */
    var rsyncSshUseBrowseLogin: Boolean = false,
    /** Использовать SSH-ключ/пароль SFTP-обзора для rsync через SSH. */
    var rsyncSshUseBrowseAuth: Boolean = true,
    /** Порт SSH отдельного подключения для rsync через SSH. */
    var rsyncSshPort: Int = 22,
    /** Логин SSH отдельного подключения для rsync. */
    var rsyncSshUser: String = "",
    /** Вход по SSH для rsync: key или password. */
    var rsyncSshAuth: String = SshAuth.KEY,
    /** id ключа SSH для rsync. */
    var rsyncSshKeyId: String = "",
    /** Корень путей rsync-подключения. */
    var rsyncSshRoot: String = "/",
    /** Показывалось предупреждение о входе по паролю SSH в интернете. */
    var sshPassWarned: Boolean = false,
    /** Отпечаток SHA-256 сертификата FTP-сервера (hex); пусто — ещё не доверяли. */
    var ftpFingerprint: String = "",
    var sources: List<String> = emptyList(),
    var destination: String = "",
    var options: List<String> = emptyList(),
    /** Набор опций rsync уже задавался пользователем (иначе подставляются умолчания). */
    var optionsSet: Boolean = false,
    /** Предупреждение о --delete уже показывалось. */
    var deleteWarned: Boolean = false,
    /** Профиль участвует в синхронизации по расписанию (по умолчанию выключено). */
    var schedEnabled: Boolean = false,
    /** Своё расписание профиля (иначе — общее из настроек приложения). */
    var schedOwn: Boolean = false,
    /** Строки своего расписания (JSON, см. [Schedule]); пусто — ежедневно в 08:00. */
    var schedRows: String = "",
    /** Профиль активен: деактивированный нельзя запустить, батч и расписание его пропускают. */
    var active: Boolean = true,
    /** Последний итог синхронизации: живёт в том же profiles.json, что и сам профиль. */
    var lastStatus: String = "",
    /** Время последнего запуска (мс), 0 — ещё не запускался. */
    var lastRun: Long = 0,
    /** Последний запуск завершился без ошибок. */
    var lastOk: Boolean = false,
    /** Последний запуск остановлен пользователем. */
    var lastStopped: Boolean = false,
    /** Время последнего успешного запуска (мс), 0 — успешных не было. */
    var lastOkRun: Long = 0,
    /** Итоги последнего запуска для плашки на карточке. */
    var lastFiles: Int = -1,
    var lastDeleted: Int = 0,
    var lastBytes: Long = -1,
    /**
     * Связанный (транзитный) профиль: id ведущего профиля; пусто — профиль обычный.
     * Источник ведомого — всегда текущее назначение ведущего.
     */
    var linkLeaderId: String = "",
    /** Запускать связанный профиль после успешного выполнения ведущего. */
    var runAfterLeader: Boolean = true,
    /** Назначение, с которым связанный профиль последний раз успешно завершился (для «сменил назначение»). */
    var lastOkDest: String = "",
    /** Шифровать архив (транзитное шифрование): данные уезжают в <назначение>/Encrypted. */
    var encrypt: Boolean = false,
    /** Удалять незашифрованные данные на устройстве после успешной зашифрованной отправки. */
    var deletePlain: Boolean = false,
    /** На карточке: остались незашифрованные данные после сбоя/остановки шифрованного запуска. */
    var plainWarn: Boolean = false,
    /** Ведущий пары: сколько незашифрованных файлов на устройстве удалил связанный за последний запуск. */
    var plainDeleted: Int = 0,
    /** Настройки других направлений и сетей этого профиля (ключ — см. [slotKey]). */
    var slots: Map<String, ProfileSlot> = emptyMap()
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("name", name)
        o.put("direction", direction)
        o.put("network", network)
        o.put("host", host)
        o.put("port", port)
        o.put("rsyncUser", rsyncUser)
        o.put("rsyncAuth", rsyncAuth)
        o.put("protocol", protocol)
        o.put("ftpUser", ftpUser)
        o.put("ftpPort", ftpPort)
        o.put("ftpsPort", ftpsPort)
        o.put("ftpSecure", access == Access.FTPS)
        o.put("ftpCompatTls", ftpCompatTls)
        o.put("access", access)
        o.put("sshPort", sshPort)
        o.put("sshUser", sshUser)
        o.put("sshAuth", sshAuth)
        o.put("sshKeyId", sshKeyId)
        o.put("sshRsyncPath", sshRsyncPath)
        o.put("sshRoot", sshRoot)
        o.put("rsyncSshUseBrowseLogin", rsyncSshUseBrowseLogin)
        o.put("rsyncSshUseBrowseAuth", rsyncSshUseBrowseAuth)
        // Совместимость с 0.8.1: старый общий флаг = оба новых включены.
        o.put("sshRsyncSame", rsyncSshUseBrowseLogin && rsyncSshUseBrowseAuth)
        o.put("rsyncSshPort", rsyncSshPort)
        o.put("rsyncSshUser", rsyncSshUser)
        o.put("rsyncSshAuth", rsyncSshAuth)
        o.put("rsyncSshKeyId", rsyncSshKeyId)
        o.put("rsyncSshRoot", rsyncSshRoot)
        o.put("sshPassWarned", sshPassWarned)
        o.put("ftpFingerprint", ftpFingerprint)
        o.put("sources", JSONArray(sources))
        o.put("destination", destination)
        o.put("options", JSONArray(options))
        o.put("optionsSet", optionsSet)
        o.put("deleteWarned", deleteWarned)
        o.put("schedEnabled", schedEnabled)
        o.put("schedOwn", schedOwn)
        o.put("schedRows", schedRows)
        o.put("active", active)
        o.put("lastStatus", lastStatus)
        o.put("lastRun", lastRun)
        o.put("lastOk", lastOk)
        o.put("lastStopped", lastStopped)
        o.put("lastOkRun", lastOkRun)
        o.put("lastFiles", lastFiles)
        o.put("lastDeleted", lastDeleted)
        o.put("lastBytes", lastBytes)
        o.put("linkLeaderId", linkLeaderId)
        o.put("runAfterLeader", runAfterLeader)
        o.put("lastOkDest", lastOkDest)
        o.put("encrypt", encrypt)
        o.put("deletePlain", deletePlain)
        o.put("plainWarn", plainWarn)
        o.put("plainDeleted", plainDeleted)
        val sl = JSONObject()
        for ((k, v) in slots) sl.put(k, v.toJson())
        o.put("slots", sl)
        return o
    }

    companion object {
        /** Опции rsync по умолчанию. */
        val DEFAULT_OPTIONS = listOf("-v", "-r", "-t", "--no-perms")

        /** Ключ слота «Только на устройстве»: сеть для него не различается. */
        const val SLOT_LOCAL = "local"

        /** Ключ слота настроек: направление/сеть, для локального — просто local. */
        fun slotKey(direction: String, network: String): String =
            if (direction == Direction.LOCAL) SLOT_LOCAL else direction + "/" + network

        /** Настройки нового (ещё не заданного) экрана: для интернета — SFTP и Rsync (SSH), для LAN — FTP/FTPS и демон. */
        fun defaultSlot(direction: String, network: String): ProfileSlot {
            val slot = ProfileSlot()
            if (direction != Direction.LOCAL && network == Network.INTERNET) {
                slot.access = Access.SFTP
                slot.ftpSecure = true
                slot.protocol = Protocol.SSH
            }
            return slot
        }

        fun fromJson(o: JSONObject): Profile = Profile(
            id = o.optString("id"),
            name = o.optString("name"),
            direction = o.optString("direction", Direction.TO_SERVER),
            network = o.optString("network", Network.LAN),
            host = o.optString("host"),
            port = o.optInt("port", 873),
            rsyncUser = o.optString("rsyncUser"),
            rsyncAuth = o.optString("rsyncAuth", RsyncAuth.LOGIN),
            protocol = o.optString("protocol", Protocol.DAEMON),
            ftpUser = o.optString("ftpUser"),
            ftpPort = o.optInt("ftpPort", 21),
            ftpsPort = if (o.has("ftpsPort")) o.optInt("ftpsPort", 21) else o.optInt("ftpPort", 21),
            ftpSecure = o.optBoolean("ftpSecure", true),
            ftpCompatTls = o.optBoolean("ftpCompatTls", false),
            access = o.optString("access", if (o.optBoolean("ftpSecure", true)) Access.FTPS else Access.FTP),
            sshPort = o.optInt("sshPort", 22),
            sshUser = o.optString("sshUser", ""),
            sshAuth = o.optString("sshAuth", SshAuth.KEY),
            sshKeyId = o.optString("sshKeyId", ""),
            sshRsyncPath = o.optString("sshRsyncPath", "rsync"),
            sshRoot = o.optString("sshRoot", "/"),
            rsyncSshUseBrowseLogin = legacyUseBrowseLogin(o),
            rsyncSshUseBrowseAuth = legacyUseBrowseAuth(o),
            rsyncSshPort = o.optInt("rsyncSshPort", 22),
            rsyncSshUser = o.optString("rsyncSshUser", ""),
            rsyncSshAuth = o.optString("rsyncSshAuth", SshAuth.KEY),
            rsyncSshKeyId = o.optString("rsyncSshKeyId", ""),
            rsyncSshRoot = o.optString("rsyncSshRoot", "/"),
            sshPassWarned = o.optBoolean("sshPassWarned", false),
            ftpFingerprint = o.optString("ftpFingerprint", ""),
            sources = o.optJSONArray("sources").toStringList(),
            destination = o.optString("destination"),
            options = o.optJSONArray("options").toStringList(),
            optionsSet = o.optBoolean("optionsSet", false),
            deleteWarned = o.optBoolean("deleteWarned", false),
            // Старые профили со своим расписанием считались участвующими в расписании.
            schedEnabled = o.optBoolean("schedEnabled", o.optBoolean("schedOwn", false)),
            schedOwn = o.optBoolean("schedOwn", false),
            schedRows = o.optString("schedRows", ""),
            active = o.optBoolean("active", true),
            lastStatus = o.optString("lastStatus", ""),
            lastRun = o.optLong("lastRun", 0),
            lastOk = o.optBoolean("lastOk", legacyOk(o)),
            lastStopped = o.optBoolean("lastStopped", legacyStopped(o)),
            lastOkRun = o.optLong("lastOkRun", 0),
            lastFiles = o.optInt("lastFiles", -1),
            lastDeleted = o.optInt("lastDeleted", 0),
            lastBytes = o.optLong("lastBytes", -1),
            linkLeaderId = o.optString("linkLeaderId", ""),
            runAfterLeader = o.optBoolean("runAfterLeader", true),
            lastOkDest = o.optString("lastOkDest", ""),
            encrypt = o.optBoolean("encrypt", false),
            deletePlain = o.optBoolean("deletePlain", false),
            plainWarn = o.optBoolean("plainWarn", false),
            plainDeleted = o.optInt("plainDeleted", 0),
            slots = parseSlots(o.optJSONObject("slots"))
        )

        /** Старые версии хранили один флаг sshRsyncSame вместо двух; по умолчанию он был true. */
        private fun legacyUseBrowseLogin(o: JSONObject): Boolean =
            if (o.has("rsyncSshUseBrowseLogin")) o.optBoolean("rsyncSshUseBrowseLogin", false)
            else o.optBoolean("sshRsyncSame", true)

        private fun legacyUseBrowseAuth(o: JSONObject): Boolean =
            if (o.has("rsyncSshUseBrowseAuth")) o.optBoolean("rsyncSshUseBrowseAuth", true)
            else o.optBoolean("sshRsyncSame", true)

        private fun parseSlots(o: JSONObject?): Map<String, ProfileSlot> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, ProfileSlot>()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = o.optJSONObject(k) ?: continue
                out[k] = ProfileSlot.fromJson(v)
            }
            return out
        }

        /** Файлы версии 0.6.0 и раньше хранили только текст итога — восстанавливаем по нему флаги. */
        private fun legacyOk(o: JSONObject): Boolean {
            if (o.has("lastRun")) return false
            val s = o.optString("lastStatus", "")
            return s == "Нет изменений" || s.startsWith("Готово")
        }

        private fun legacyStopped(o: JSONObject): Boolean {
            if (o.has("lastRun")) return false
            return o.optString("lastStatus", "") == "Остановлено"
        }
    }
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) out.add(optString(i))
    return out
}
