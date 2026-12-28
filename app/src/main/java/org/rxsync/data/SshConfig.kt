package org.rxsync.data

import android.content.Context

/**
 * Два SSH-подключения профиля:
 *  - [browse] — для обзора папок по SFTP;
 *  - [rsync] — для rsync через SSH (по умолчанию те же настройки, что у обзора,
 *    если включён переключатель «Использовать SSH-настройки обзора для rsync»).
 *
 * Адрес сервера и доверие к ключу сервера (known_hosts по паре host:port) — общие.
 */
object SshConfig {

    /** Какой пароль брать из Secrets: обзора (sshpass_) или rsync (rsshpass_). */
    const val PASS_BROWSE = 0
    const val PASS_RSYNC = 1

    data class Conn(
        val host: String,
        val port: Int,
        val user: String,
        val auth: String,
        val keyId: String,
        /** Корень путей подключения (реальный путь сервера, соответствующий его «/»). */
        val root: String,
        val passKind: Int
    )

    /** SSH-подключение для SFTP-обзора. */
    fun browse(profile: Profile): Conn = Conn(
        host = HostSpec.bare(profile.host),
        port = if (profile.sshPort > 0) profile.sshPort else 22,
        user = profile.sshUser.trim(),
        auth = profile.sshAuth,
        keyId = profile.sshKeyId,
        root = SshPaths.normalize(profile.sshRoot),
        passKind = PASS_BROWSE
    )

    /**
     * SSH-подключение для rsync.
     * При обзоре по SFTP логин/порт и ключ/пароль можно брать из обзора независимо:
     *  - «SSH-логин SFTP-обзора» → логин и порт обзора;
     *  - «SSH-ключи/пароль SFTP-обзора» → способ входа, ключ и пароль обзора.
     * Если оба включены — это то же подключение, что и обзор (вместе с его корнем путей).
     */
    fun rsync(profile: Profile): Conn {
        val sftp = profile.access == Access.SFTP
        val useLogin = sftp && profile.rsyncSshUseBrowseLogin
        val useAuth = sftp && profile.rsyncSshUseBrowseAuth
        if (useLogin && useAuth) return browse(profile)
        val b = browse(profile)
        return Conn(
            host = HostSpec.bare(profile.host),
            port = if (useLogin) b.port else if (profile.rsyncSshPort > 0) profile.rsyncSshPort else 22,
            user = if (useLogin) b.user else profile.rsyncSshUser.trim(),
            auth = if (useAuth) b.auth else profile.rsyncSshAuth,
            keyId = if (useAuth) b.keyId else profile.rsyncSshKeyId,
            root = SshPaths.normalize(profile.rsyncSshRoot),
            passKind = if (useAuth) PASS_BROWSE else PASS_RSYNC
        )
    }

    fun password(context: Context, profile: Profile, conn: Conn): CharArray =
        if (conn.passKind == PASS_RSYNC) Secrets.rsyncSshPassword(context, profile.id)
        else Secrets.sshPassword(context, profile.id)

    fun hasPassword(context: Context, profile: Profile, conn: Conn): Boolean =
        if (conn.passKind == PASS_RSYNC) Secrets.hasRsyncSshPassword(context, profile.id)
        else Secrets.hasSshPassword(context, profile.id)

    fun setPassword(context: Context, profile: Profile, conn: Conn, value: CharArray) {
        if (conn.passKind == PASS_RSYNC) Secrets.setRsyncSshPassword(context, profile.id, value)
        else Secrets.setSshPassword(context, profile.id, value)
    }

    /** Настроено ли SSH-подключение настолько, чтобы можно было подключаться. */
    fun ready(context: Context, profile: Profile, conn: Conn): Boolean {
        if (conn.host.isEmpty() || conn.user.isEmpty()) return false
        return if (conn.auth == SshAuth.PASSWORD) hasPassword(context, profile, conn)
        else conn.keyId.isNotEmpty() && SshKeys.get(context, conn.keyId) != null
    }
}
