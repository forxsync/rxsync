package org.rxsync.ui

import org.rxsync.data.Direction
import org.rxsync.data.ProfileSlot

/**
 * Чистые правила формы профиля, вынесенные из [EditProfileActivity]: направление
 * в спиннере, доступность шифрования, вход по паролю SSH, разбор полей ввода и
 * отпечаток сертификата FTP. Без Android — проверяются юнит-тестом на JVM.
 */
object ProfileForm {

    /**
     * Позиция направления в спиннере: у связанного профиля только «на сервер»
     * и «только на устройстве» (без «с сервера»).
     */
    fun dirPos(follower: Boolean, dir: String): Int = if (follower) {
        if (dir == Direction.LOCAL) 1 else 0
    } else when (dir) {
        Direction.FROM_SERVER -> 1
        Direction.LOCAL -> 2
        else -> 0
    }

    /** Направление по позиции спиннера (у связанного пунктов меньше). */
    fun dirAt(follower: Boolean, pos: Int): String = if (follower) {
        if (pos == 1) Direction.LOCAL else Direction.TO_SERVER
    } else when (pos) {
        1 -> Direction.FROM_SERVER
        2 -> Direction.LOCAL
        else -> Direction.TO_SERVER
    }

    /** Доступно ли шифрование: у связанного и у одиночного профиля; не для «С сервера». */
    fun encryptAllowed(follower: Boolean, hasFollower: Boolean, dir: String): Boolean {
        if (follower) return true
        if (hasFollower) return false
        return dir != Direction.FROM_SERVER
    }

    /**
     * Используется ли где-либо в профиле вход по паролю SSH: обзор SFTP
     * ([sftpAccess], вход по паролю [sshPassword]) или rsync через SSH ([protocolSsh]).
     * Для rsync через SSH можно взять вход SFTP-обзора ([useBrowseAuth]) — тогда
     * собственный вход rsync через SSH не считается.
     */
    fun usesSshPassword(
        sftpAccess: Boolean,
        sshPassword: Boolean,
        protocolSsh: Boolean,
        useBrowseAuth: Boolean,
        rsyncAuthPassword: Boolean
    ): Boolean {
        val browsePass = sftpAccess && sshPassword
        val useBrowse = sftpAccess && useBrowseAuth
        val rsyncPass = protocolSsh && !useBrowse && rsyncAuthPassword
        return browsePass || rsyncPass
    }

    /** Опции rsync из строки поля ввода: слова через пробел, пустые пропускаются. */
    fun options(text: String): List<String> = text.split(" ").filter { it.isNotBlank() }

    /** Пути-источники из многострочного поля: по строке, с обрезкой пробелов, пустые пропускаются. */
    fun sources(text: String): List<String> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** Путь к rsync на сервере: пустой — «rsync». */
    fun sshRsyncPath(path: String): String = path.ifEmpty { "rsync" }

    /**
     * Отпечаток сертификата FTP после сохранения: другой адрес или порт — другой
     * сервер, поэтому сохранённый отпечаток [current] больше не подходит и сбрасывается.
     */
    fun ftpFingerprint(old: ProfileSlot, cur: ProfileSlot, current: String): String =
        if (cur.host != old.host || cur.port != old.port ||
            cur.ftpPort != old.ftpPort || cur.ftpsPort != old.ftpsPort
        ) "" else current
}
