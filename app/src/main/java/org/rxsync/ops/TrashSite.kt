package org.rxsync.ops

import android.content.Context
import org.rxsync.data.Access
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.data.SshConfig
import org.rxsync.data.SshPaths
import org.rxsync.net.SmbPaths
import org.rxsync.util.Storage

/** Где лежит корзина стороны профиля: на устройстве — в верхней папке общей памяти, на сервере — в
 * корне модуля или корня профиля, у SMB — в корне общей папки (шары). */
object TrashSite {

    /** Верхняя папка стороны для объекта с путём [serverPath] (путь на сервере, у SFTP — с корнем). */
    fun rootOf(app: Context, profile: Profile, local: Boolean, serverPath: String): String = when {
        local -> Storage.topDir(app)
        profile.access == Access.SFTP -> SshPaths.normalize(profile.sshRoot)
        profile.access == Access.SMB -> SmbPaths.ROOT + SmbPaths.shareOf(serverPath)
        else -> "/"
    }

    /** Все верхние папки стороны, где может лежать корзина. Сбой списка общих папок — ошибка. */
    fun rootsOf(app: Context, profile: Profile, local: Boolean, ops: FileOps): List<String> = when {
        local -> listOf(Storage.topDir(app))
        profile.access == Access.SFTP -> listOf(SshPaths.normalize(profile.sshRoot))
        profile.access == Access.SMB -> ops.list(SmbPaths.ROOT).filter { it.dir }.map { SmbPaths.ROOT + it.name }
        else -> listOf("/")
    }

    /** Папка даты для `--backup-dir` rsync под папку назначения [destPath]; null — путь вне корня корзины. */
    fun backupDir(app: Context, profile: Profile, destPath: String, now: Long): String? {
        val date = TrashRules.dateName(now)
        if (profile.direction != Direction.TO_SERVER) {
            val top = Storage.topDir(app)
            val rel = relUnder(top, destPath) ?: return null
            return joinDate(OpsPath.join(top, TrashRules.FOLDER), date, rel)
        }
        return serverBackupDir(profile, destPath, date)
    }

    /** То же для сервера: у rsync через SSH — от корня rsync-подключения, у демона — от корня модуля. */
    internal fun serverBackupDir(profile: Profile, destPath: String, date: String): String? {
        if (profile.protocol == Protocol.SSH) {
            val root = SshConfig.rsync(profile).root
            val trash = if (profile.access == Access.SFTP) {
                SshPaths.canonicalToRsync(root, SshPaths.normalize(profile.sshRoot)) ?: return null
            } else {
                "/"
            }
            val dest = SshPaths.canonicalToRsync(root, destPath) ?: return null
            val rel = relUnder(trash, dest) ?: return null
            return joinDate(OpsPath.join(trash, TrashRules.FOLDER), date, rel)
        }
        // rsync-демон: первая часть пути — имя модуля, «/» в --backup-dir — корень модуля.
        val parts = OpsPath.trim(destPath).trimStart('/').split('/')
        return joinDate("/" + TrashRules.FOLDER, date, parts.drop(1).joinToString("/"))
    }

    private fun joinDate(base: String, date: String, rel: String): String {
        val d = OpsPath.join(base, date)
        return if (rel.isEmpty()) d else OpsPath.join(d, rel)
    }

    private fun relUnder(root: String, path: String): String? {
        val r = OpsPath.trim(root)
        val p = OpsPath.trim(path)
        if (p == r) return ""
        if (r == "/") return p.trimStart('/')
        if (!p.startsWith("$r/")) return null
        return p.substring(r.length + 1)
    }
}
