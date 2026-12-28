package org.rxsync.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Настройки профиля для одного экрана: направление + сеть.
 * Для «Только на устройстве» сеть не различается, ключ — [Profile.SLOT_LOCAL].
 *
 * Верхние поля [Profile] всегда хранят текущий (последний сохранённый) экран,
 * а [Profile.slots] — настройки остальных экранов, если они задавались.
 * Название профиля и опции rsync — общие и в слот не входят.
 */
data class ProfileSlot(
    var host: String = "",
    var port: Int = 873,
    var rsyncUser: String = "",
    var rsyncAuth: String = RsyncAuth.LOGIN,
    var protocol: String = Protocol.DAEMON,
    var ftpUser: String = "",
    var ftpPort: Int = 21,
    var ftpsPort: Int = 21,
    var ftpSecure: Boolean = true,
    /** Режим совместимости FTPS: предлагать только устаревшие TLS 1.1/1.0. */
    var ftpCompatTls: Boolean = false,
    var access: String = Access.FTPS,
    var sshPort: Int = 22,
    var sshUser: String = "",
    var sshAuth: String = SshAuth.KEY,
    var sshKeyId: String = "",
    var sshRsyncPath: String = "rsync",
    var sshRoot: String = "/",
    /** Использовать SSH-логин (и порт) SFTP-обзора для rsync через SSH. */
    var rsyncSshUseBrowseLogin: Boolean = false,
    /** Использовать SSH-ключ/пароль SFTP-обзора для rsync через SSH. */
    var rsyncSshUseBrowseAuth: Boolean = true,
    var rsyncSshPort: Int = 22,
    var rsyncSshUser: String = "",
    var rsyncSshAuth: String = SshAuth.KEY,
    var rsyncSshKeyId: String = "",
    var rsyncSshRoot: String = "/",
    /** Отпечаток сертификата FTP-сервера (hex); пусто — ещё не доверяли. */
    var ftpFingerprint: String = "",
    var sources: List<String> = emptyList(),
    var destination: String = ""
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("host", host)
        o.put("port", port)
        o.put("rsyncUser", rsyncUser)
        o.put("rsyncAuth", rsyncAuth)
        o.put("protocol", protocol)
        o.put("ftpUser", ftpUser)
        o.put("ftpPort", ftpPort)
        o.put("ftpsPort", ftpsPort)
        o.put("ftpSecure", ftpSecure)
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
        o.put("rsyncSshPort", rsyncSshPort)
        o.put("rsyncSshUser", rsyncSshUser)
        o.put("rsyncSshAuth", rsyncSshAuth)
        o.put("rsyncSshKeyId", rsyncSshKeyId)
        o.put("rsyncSshRoot", rsyncSshRoot)
        o.put("ftpFingerprint", ftpFingerprint)
        o.put("sources", JSONArray(sources))
        o.put("destination", destination)
        // Совместимость с 0.8.1: старый общий флаг = оба новых включены.
        o.put("sshRsyncSame", rsyncSshUseBrowseLogin && rsyncSshUseBrowseAuth)
        return o
    }

    companion object {
        fun fromProfile(p: Profile): ProfileSlot = ProfileSlot(
            host = p.host,
            port = p.port,
            rsyncUser = p.rsyncUser,
            rsyncAuth = p.rsyncAuth,
            protocol = p.protocol,
            ftpUser = p.ftpUser,
            ftpPort = p.ftpPort,
            ftpsPort = p.ftpsPort,
            ftpSecure = p.ftpSecure,
            ftpCompatTls = p.ftpCompatTls,
            access = p.access,
            sshPort = p.sshPort,
            sshUser = p.sshUser,
            sshAuth = p.sshAuth,
            sshKeyId = p.sshKeyId,
            sshRsyncPath = p.sshRsyncPath,
            sshRoot = p.sshRoot,
            rsyncSshUseBrowseLogin = p.rsyncSshUseBrowseLogin,
            rsyncSshUseBrowseAuth = p.rsyncSshUseBrowseAuth,
            rsyncSshPort = p.rsyncSshPort,
            rsyncSshUser = p.rsyncSshUser,
            rsyncSshAuth = p.rsyncSshAuth,
            rsyncSshKeyId = p.rsyncSshKeyId,
            rsyncSshRoot = p.rsyncSshRoot,
            ftpFingerprint = p.ftpFingerprint,
            sources = p.sources,
            destination = p.destination
        )

        fun fromJson(o: JSONObject): ProfileSlot {
            val legacySame = o.optBoolean("sshRsyncSame", true)
            val useLogin = if (o.has("rsyncSshUseBrowseLogin")) o.optBoolean("rsyncSshUseBrowseLogin", false) else legacySame
            val useAuth = if (o.has("rsyncSshUseBrowseAuth")) o.optBoolean("rsyncSshUseBrowseAuth", true) else legacySame
            return ProfileSlot(
                host = o.optString("host", ""),
                port = o.optInt("port", 873),
                rsyncUser = o.optString("rsyncUser", ""),
                rsyncAuth = o.optString("rsyncAuth", RsyncAuth.LOGIN),
                protocol = o.optString("protocol", Protocol.DAEMON),
                ftpUser = o.optString("ftpUser", ""),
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
                rsyncSshUseBrowseLogin = useLogin,
                rsyncSshUseBrowseAuth = useAuth,
                rsyncSshPort = o.optInt("rsyncSshPort", 22),
                rsyncSshUser = o.optString("rsyncSshUser", ""),
                rsyncSshAuth = o.optString("rsyncSshAuth", SshAuth.KEY),
                rsyncSshKeyId = o.optString("rsyncSshKeyId", ""),
                rsyncSshRoot = o.optString("rsyncSshRoot", "/"),
                ftpFingerprint = o.optString("ftpFingerprint", ""),
                sources = o.optJSONArray("sources").toStringList(),
                destination = o.optString("destination", "")
            )
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            val out = ArrayList<String>(length())
            for (i in 0 until length()) out.add(optString(i))
            return out
        }
    }

    /** Переносит значения слота в верхние поля профиля (кроме имени, опций и статусов). */
    fun applyTo(p: Profile) {
        p.host = host
        p.port = port
        p.rsyncUser = rsyncUser
        p.rsyncAuth = rsyncAuth
        p.protocol = protocol
        p.ftpUser = ftpUser
        p.ftpPort = ftpPort
        p.ftpsPort = ftpsPort
        p.ftpSecure = ftpSecure
        p.ftpCompatTls = ftpCompatTls
        p.access = access
        p.sshPort = sshPort
        p.sshUser = sshUser
        p.sshAuth = sshAuth
        p.sshKeyId = sshKeyId
        p.sshRsyncPath = sshRsyncPath
        p.sshRoot = sshRoot
        p.rsyncSshUseBrowseLogin = rsyncSshUseBrowseLogin
        p.rsyncSshUseBrowseAuth = rsyncSshUseBrowseAuth
        p.rsyncSshPort = rsyncSshPort
        p.rsyncSshUser = rsyncSshUser
        p.rsyncSshAuth = rsyncSshAuth
        p.rsyncSshKeyId = rsyncSshKeyId
        p.rsyncSshRoot = rsyncSshRoot
        p.ftpFingerprint = ftpFingerprint
        p.sources = sources
        p.destination = destination
    }
}
