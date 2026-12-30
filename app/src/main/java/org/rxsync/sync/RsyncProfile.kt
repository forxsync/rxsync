package org.rxsync.sync

import android.content.Context
import org.rxsync.app.R
import org.rxsync.data.Direction
import org.rxsync.data.HostSpec
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshConfig
import org.rxsync.data.SshKeys
import org.rxsync.data.SshPaths

/**
 * Расчёт по профилю перед запуском rsync: команды и их спецификации, готовность
 * (пароли, ключи, диагностика сети) и проверка заполненности профиля.
 */
internal object RsyncProfile {

    /** Собирает команду rsync для одного источника (расчёт — в [RsyncArgs]). */
    fun buildArgs(
        rsyncPath: String,
        profile: Profile,
        source: String,
        target: String,
        extra: List<String> = emptyList()
    ): List<String> = RsyncArgs.buildArgs(rsyncPath, profile, source, target, extra)

    /** Разбивает профиль на отдельные запуски: по одному на каждую папку источника. */
    fun jobs(profile: Profile): List<RsyncRunner.Job> {
        val remote = profile.direction != Direction.LOCAL
        val fromServer = profile.direction == Direction.FROM_SERVER
        val ssh = remote && profile.protocol == Protocol.SSH
        val root = if (ssh) SshConfig.rsync(profile).root else "/"
        val prefix = RsyncArgs.hostPrefix(profile)
        val out = ArrayList<RsyncRunner.Job>()
        for (s in Links.sources(profile)) {
            // Имя источника: последняя папка пути, у корня сервера («/») — root.
            val name = ArchivePaths.sourceName(s)
            val src = if (fromServer) {
                if (ssh) {
                    remoteSpec(profile, root, s, true) ?: return emptyList()
                } else {
                    prefix + RsyncArgs.modulePath(s).trimEnd('/') + "/"
                }
            } else {
                s.trimEnd('/') + "/"
            }
            val dstPath = SshPaths.child(profile.destination, name)
            val dst = if (remote && !fromServer) {
                if (ssh) {
                    remoteSpec(profile, root, dstPath, true) ?: return emptyList()
                } else {
                    prefix + RsyncArgs.modulePath(dstPath) + "/"
                }
            } else {
                dstPath + "/"
            }
            out.add(RsyncRunner.Job(src, dst))
        }
        return out
    }

    /**
     * Спецификация удалённого пути для rsync через SSH: «host:/путь» от корня rsync-подключения.
     * IPv6-адрес — в квадратных скобках, иначе rsync обрежет его на первом двоеточии.
     */
    fun remoteSpec(profile: Profile, root: String, canonical: String, trailing: Boolean): String? {
        val rel = SshPaths.canonicalToRsync(root, canonical) ?: return null
        val spec = HostSpec.rsync(profile.host) + ":" + rel
        return if (trailing && rel != "/") "$spec/" else spec
    }

    /** Настроен ли rsync-демон: при входе по логину нужен сохранённый пароль, анонимный — без него. */
    fun daemonReady(context: Context, profile: Profile): Boolean =
        profile.rsyncAuth == RsyncAuth.ANONYMOUS || Secrets.hasRsyncPassword(context, profile.id)

    /** Настроена ли сетевая синхронизация настолько, чтобы показывать метку протокола на карточке. */
    fun configured(context: Context, profile: Profile): Boolean {
        if (profile.direction == Direction.LOCAL) return true
        return when (profile.protocol) {
            Protocol.SSH -> SshConfig.ready(context, profile, SshConfig.rsync(profile))
            else -> daemonReady(context, profile)
        }
    }

    /** Проверка заполненности профиля: null — всё готово, иначе причина, почему запуск невозможен. */
    fun validate(context: Context, profile: Profile): String? {
        val avail = RsyncRules.Availability(
            hasRsyncPassword = Secrets.hasRsyncPassword(context, profile.id),
            hasEncKey = Secrets.hasEncKey(context, profile.id),
            hasEncPassword = Secrets.hasEncPassword(context, profile.id),
            hasSshPassword = SshConfig.hasPassword(context, profile, SshConfig.rsync(profile)),
            hasSshKey = SshConfig.rsync(profile).keyId.let { it.isNotEmpty() && SshKeys.get(context, it) != null }
        )
        val problem = RsyncRules.firstProblem(profile, avail) ?: return null
        return when (problem.error) {
            RsyncRules.Error.FOLLOWER_DEST -> context.getString(R.string.rs_err_follower_dest)
            RsyncRules.Error.NO_SOURCE -> context.getString(R.string.rs_err_no_source)
            RsyncRules.Error.NO_DEST -> context.getString(R.string.rs_err_no_dest)
            RsyncRules.Error.NO_HOST -> context.getString(R.string.rs_err_no_host)
            RsyncRules.Error.NO_RSYNC_PASS -> context.getString(R.string.rs_err_no_rsync_pass)
            RsyncRules.Error.SOURCE_SLASH -> context.getString(R.string.rs_err_source_slash)
            RsyncRules.Error.DEST_SLASH -> context.getString(R.string.rs_err_dest_slash)
            RsyncRules.Error.SOURCE_NAME -> context.getString(R.string.rs_err_source_name)
            RsyncRules.Error.NO_MODULE -> context.getString(R.string.rs_err_no_module)
            RsyncRules.Error.ENCRYPT_DIRECTION -> context.getString(R.string.rs_err_encrypt_direction)
            RsyncRules.Error.NO_ENC_PASS -> context.getString(R.string.rs_err_no_enc_pass)
            RsyncRules.Error.NO_SSH_USER -> context.getString(R.string.rs_err_no_ssh_user)
            RsyncRules.Error.NO_SSH_PASS -> context.getString(R.string.rs_err_no_ssh_pass)
            RsyncRules.Error.NO_KEY -> context.getString(R.string.rs_err_no_key)
            RsyncRules.Error.KEY_MISSING -> context.getString(R.string.rs_err_key_missing)
            RsyncRules.Error.PATH_OUTSIDE -> context.getString(R.string.rs_err_path_outside, problem.arg)
        }
    }
}
