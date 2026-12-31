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

    const val RSYNC = "rsync"

    /** SMB/CIFS (SMB2/3): общие папки Windows и Samba, только локальная сеть. */
    const val SMB = "smb"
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
    var rsyncAuth: String = RsyncAuth.LOGIN,
    var protocol: String = Protocol.DAEMON,
    var ftpUser: String = "",
    var ftpPort: Int = 21,
    var ftpsPort: Int = 21,
    var ftpSecure: Boolean = true,
    var ftpCompatTls: Boolean = false,
    var smbPort: Int = 445,
    var smbDomain: String = "",
    var access: String = Access.FTPS,
    var sshPort: Int = 22,
    var sshUser: String = "",
    var sshAuth: String = SshAuth.KEY,
    var sshKeyId: String = "",
    var sshRsyncPath: String = "rsync",
    var sshRoot: String = "/",
    var rsyncSshUseBrowseLogin: Boolean = false,
    var rsyncSshUseBrowseAuth: Boolean = true,
    var rsyncSshPort: Int = 22,
    var rsyncSshUser: String = "",
    var rsyncSshAuth: String = SshAuth.KEY,
    var rsyncSshKeyId: String = "",
    var rsyncSshRoot: String = "/",
    var sshPassWarned: Boolean = false,
    var ftpFingerprint: String = "",
    var sources: List<String> = emptyList(),
    var destination: String = "",
    var options: List<String> = emptyList(),
    var optionsSet: Boolean = false,
    var deleteWarned: Boolean = false,
    var schedEnabled: Boolean = false,
    var schedOwn: Boolean = false,
    var schedRows: String = "",
    var active: Boolean = true,
    var lastStatus: String = "",
    var lastRun: Long = 0,
    var lastOk: Boolean = false,
    var lastStopped: Boolean = false,
    var lastOkRun: Long = 0,
    var lastFiles: Int = -1,
    var lastDeleted: Int = 0,
    var lastBytes: Long = -1,
    var linkLeaderId: String = "",
    var runAfterLeader: Boolean = true,
    var lastOkDest: String = "",
    var encrypt: Boolean = false,
    var deletePlain: Boolean = false,
    var plainWarn: Boolean = false,
    var plainDeleted: Int = 0,
    var slots: Map<String, ProfileSlot> = emptyMap()
) {
    companion object {
        val DEFAULT_OPTIONS = listOf("-v", "-r", "-t", "--no-perms")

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

        fun fromJson(o: JSONObject): Profile = ProfileJson.fromJson(o)
    }
}
