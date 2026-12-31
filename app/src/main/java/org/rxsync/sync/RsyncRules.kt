package org.rxsync.sync

import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.SshAuth
import org.rxsync.data.SshConfig
import org.rxsync.data.SshPaths

/**
 * Правила заполненности профиля для запуска синхронизации — без Android.
 * [RsyncRunner.validate] берёт первую проблему отсюда и переводит её в строку.
 */
internal object RsyncRules {

    /** Причина, по которой запуск невозможен. */
    enum class Error {
        FOLLOWER_DEST,
        NO_SOURCE,
        NO_DEST,
        NO_HOST,
        NO_RSYNC_PASS,
        SOURCE_SLASH,
        DEST_SLASH,
        SOURCE_NAME,
        NO_MODULE,
        ENCRYPT_DIRECTION,
        NO_ENC_PASS,
        NO_SSH_USER,
        NO_SSH_PASS,
        NO_KEY,
        KEY_MISSING,
        PATH_OUTSIDE
    }

    /** Проблема с уточнением (например, путь, вышедший за корень путей SSH). */
    data class Problem(val error: Error, val arg: String = "")

    /** Что есть у профиля из секретов и ключей. */
    data class Availability(
        val hasRsyncPassword: Boolean = false,
        val hasEncKey: Boolean = false,
        val hasEncPassword: Boolean = false,
        val hasSshPassword: Boolean = false,
        val hasSshKey: Boolean = false
    )

    /** Первая по порядку проблема профиля; null — всё готово к запуску. */
    fun firstProblem(profile: Profile, avail: Availability): Problem? {
        val srcs = Links.sources(profile)
        if (srcs.isEmpty()) {
            return Problem(if (Links.isFollower(profile)) Error.FOLLOWER_DEST else Error.NO_SOURCE)
        }
        if (profile.destination.isBlank()) return Problem(Error.NO_DEST)
        if (profile.direction != Direction.LOCAL && profile.host.isBlank()) return Problem(Error.NO_HOST)
        if (profile.direction != Direction.LOCAL && profile.protocol == Protocol.DAEMON &&
            profile.rsyncAuth == RsyncAuth.LOGIN && !avail.hasRsyncPassword
        ) return Problem(Error.NO_RSYNC_PASS)
        // Локальные пути должны быть полными: rsync запускается из папки приложения,
        // и относительный путь вроде "Download/APK" там не найдётся.
        if (profile.direction != Direction.FROM_SERVER) {
            if (srcs.any { !it.startsWith("/") }) return Problem(Error.SOURCE_SLASH)
        }
        if (profile.direction != Direction.TO_SERVER) {
            if (!profile.destination.startsWith("/")) return Problem(Error.DEST_SLASH)
        }
        // Источник на сервере в «С сервера на устройство» может быть корнем сервера («/»):
        // в назначении он получает подпапку root. У rsync-демона источник — модуль и путь
        // в нём, поэтому без имени модуля (один «/») запускать нечего.
        if (profile.direction == Direction.FROM_SERVER) {
            if (profile.protocol == Protocol.DAEMON &&
                srcs.any { RsyncArgs.modulePath(it).trim('/').isEmpty() }
            ) return Problem(Error.NO_MODULE)
            if (srcs.any { ArchivePaths.sourceName(it).isEmpty() }) return Problem(Error.SOURCE_NAME)
        } else if (srcs.any { ArchivePaths.baseName(it).isEmpty() }) {
            return Problem(Error.SOURCE_NAME)
        }
        if (profile.encrypt) {
            if (profile.direction == Direction.FROM_SERVER) return Problem(Error.ENCRYPT_DIRECTION)
            if (!avail.hasEncKey || !avail.hasEncPassword) return Problem(Error.NO_ENC_PASS)
        }
        if (profile.direction != Direction.LOCAL && profile.protocol == Protocol.SSH) {
            val conn = SshConfig.rsync(profile)
            if (conn.user.isEmpty()) return Problem(Error.NO_SSH_USER)
            if (conn.auth == SshAuth.PASSWORD) {
                if (!avail.hasSshPassword) return Problem(Error.NO_SSH_PASS)
            } else {
                if (conn.keyId.isEmpty()) return Problem(Error.NO_KEY)
                if (!avail.hasSshKey) return Problem(Error.KEY_MISSING)
            }
            val remotePaths = ArrayList<String>()
            if (profile.direction == Direction.FROM_SERVER) remotePaths.addAll(srcs)
            else remotePaths.add(profile.destination)
            for (p in remotePaths) {
                if (SshPaths.canonicalToRsync(conn.root, p) == null) {
                    return Problem(Error.PATH_OUTSIDE, p)
                }
            }
        }
        return null
    }
}
