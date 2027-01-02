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

/** Где лежит корзина стороны профиля: на устройстве — в верхней папке общей памяти, у сервера —
 * в папке профиля (назначение или верхняя папка источников) либо в папке, заданной в профиле. */
object TrashSite {

    /** Верхняя папка стороны: у устройства — общая память, у сервера — папка корзины профиля.
     * null — у профиля нет серверной корзины (только на устройстве, rsync-демон, папка не задана). */
    fun rootOf(app: Context, profile: Profile, local: Boolean): String? =
        if (local) Storage.topDir(app) else serverRootOf(profile)

    fun serverRootOf(profile: Profile): String? = serverRoot(
        profile.direction, profile.access, profile.sshRoot,
        profile.destination, profile.sources, profile.trashDir
    )

    /** Папка корзины на сервере: задана явно ([trashDir]) или папка профиля — назначение для
     * «С устройства на сервер», верхняя папка источников для «С сервера на устройство». */
    fun serverRoot(
        direction: String,
        access: String,
        sshRoot: String,
        destination: String,
        sources: List<String>,
        trashDir: String
    ): String? {
        if (direction == Direction.LOCAL || access == Access.RSYNC) return null
        val set = trashDir.trim()
        if (set.isNotEmpty()) {
            return if (access == Access.SFTP) SshPaths.browseToCanonical(sshRoot, set)
            else SshPaths.normalize(set)
        }
        val base = (if (direction == Direction.TO_SERVER) destination.trim() else topOfSources(sources)).orEmpty()
        if (base.isEmpty()) return null
        return if (access == Access.SFTP) SshPaths.browseToCanonical(sshRoot, base)
        else SshPaths.normalize(base)
    }

    /** Верхняя папка источников: у одного источника — он сам, у нескольких — их общий путь. */
    fun topOfSources(sources: List<String>): String? {
        val paths = sources.map { it.trim() }.filter { it.isNotEmpty() }.map { SshPaths.normalize(it) }
        if (paths.isEmpty()) return null
        var common = parts(paths[0])
        for (p in paths.drop(1)) {
            val other = parts(p)
            var n = 0
            while (n < common.size && n < other.size && common[n] == other[n]) n++
            common = common.subList(0, n)
        }
        return if (common.isEmpty()) "/" else "/" + common.joinToString("/")
    }

    private fun parts(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }

    /** Корни корзины стороны: папка корзины профиля, затем прежние места корзины, где она ещё есть:
     * у сервера до 0.9.4 — корень входа, у SMB — корень каждой общей папки. */
    fun rootsOf(app: Context, profile: Profile, local: Boolean, ops: FileOps): List<String> {
        if (local) return listOf(Storage.topDir(app))
        val out = ArrayList<String>()
        serverRootOf(profile)?.let { out.add(it) }
        for (r in legacyRoots(profile, ops, out)) if (r !in out) out.add(r)
        return out
    }

    /** Прежние места корзины, где она ещё есть; уже известные папки ([skip]) не проверяются. */
    private fun legacyRoots(profile: Profile, ops: FileOps, skip: List<String>): List<String> {
        val roots = when (profile.access) {
            Access.SFTP -> listOf(SshPaths.normalize(profile.sshRoot))
            Access.SMB -> try {
                ops.list(SmbPaths.ROOT).filter { it.dir }.map { SmbPaths.ROOT + it.name }
            } catch (e: Exception) {
                emptyList()
            }
            else -> listOf("/")
        }
        return roots.filter { it !in skip }.filter { TrashOps.exists(ops, it) }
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

    /** То же для сервера: папка даты в корзине профиля; путь — от корня модуля или подключения rsync. */
    internal fun serverBackupDir(profile: Profile, destPath: String, date: String): String? {
        val root = serverRootOf(profile) ?: return null
        val rel = relUnder(root, destPath) ?: return null
        val trashCanon = OpsPath.join(root, TrashRules.FOLDER)
        if (profile.protocol == Protocol.SSH) {
            val rsyncRoot = SshConfig.rsync(profile).root
            val trash = SshPaths.canonicalToRsync(rsyncRoot, trashCanon) ?: return null
            return joinDate(trash, date, rel)
        }
        // rsync-демон: первая часть пути — имя модуля, «/» в --backup-dir — корень модуля.
        val inModule = OpsPath.trim(trashCanon).trimStart('/').substringAfter('/', "")
        return joinDate("/$inModule", date, rel)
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
