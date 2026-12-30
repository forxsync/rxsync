package org.rxsync.sync

import android.content.Context
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets

/**
 * Запросы к rsync-демону для окна обзора: список папки и создание папки. Одно соединение —
 * один запуск rsync, постоянной сессии у демона нет. Кэша нет: каждый переход читает сервер заново.
 */
internal object RsyncBrowse {

    /** Вывод rsync и код выхода; [code] равен -1, если запустить не удалось. */
    class Out(val code: Int, val lines: List<String>)

    /** Запускает rsync с паролем демона (для входа по логину) и собирает вывод. */
    fun exec(context: Context, profile: Profile, args: List<String>): Out {
        val pass = if (profile.rsyncAuth == RsyncAuth.ANONYMOUS) CharArray(0)
            else Secrets.rsyncPassword(context, profile.id)
        val lines = ArrayList<String>()
        return try {
            val process = RsyncProcess.start(
                args,
                context.filesDir,
                if (pass.isNotEmpty()) String(pass) else null
            )
            RsyncProcess.readLines(process, { false }) { lines.add(it) }
            Out(process.waitFor(), lines)
        } catch (e: Exception) {
            Diag.warn("RsyncBrowse", e)
            Out(-1, lines)
        } finally {
            KeystoreSecret.wipe(pass)
        }
    }

    /**
     * Чего не хватает для входа по логину: без сохранённого пароля rsync запросил бы его
     * у пользователя (в приложении ввода нет, запрос повис бы). Список модулей («/»)
     * этого не требует. null — всё есть.
     */
    fun needLogin(context: Context, profile: Profile, path: String): String? {
        if (path == RsyncList.ROOT) return null
        if (profile.rsyncAuth == RsyncAuth.ANONYMOUS) return null
        if (Secrets.hasRsyncPassword(context, profile.id)) return null
        return context.getString(R.string.browser_rsync_need_login)
    }

    /** Запрашивает список модулей (путь «/») или содержимое папки модуля. */
    fun list(context: Context, profile: Profile, path: String): RsyncList.Result {
        needLogin(context, profile, path)?.let { return RsyncList.Result(emptyList(), emptyList(), it) }
        val rsync = Binaries.rsync(context)
            ?: return RsyncList.Result(emptyList(), emptyList(), context.getString(R.string.browser_rsync_error))
        val out = exec(context, profile, RsyncList.args(rsync.absolutePath, profile, path))
        val err = if (out.code < 0) context.getString(R.string.browser_rsync_error)
            else RsyncList.error(out.lines, out.code)
        if (err != null) return RsyncList.Result(emptyList(), emptyList(), err)
        if (path == RsyncList.ROOT) {
            val mods = RsyncList.parseModules(out.lines).sortedBy { it.lowercase() }
            return RsyncList.Result(mods, emptyList(), null)
        }
        val (dirs, files) = RsyncList.parseDir(out.lines)
        return RsyncList.Result(
            dirs.sortedBy { it.lowercase() },
            files.sortedBy { it.first.lowercase() },
            null
        )
    }
}
