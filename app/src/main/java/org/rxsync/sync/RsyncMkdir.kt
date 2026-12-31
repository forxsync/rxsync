package org.rxsync.sync

import android.content.Context
import org.rxsync.app.R
import org.rxsync.data.Profile
import java.io.File

/** Новая папка на модуле rsync-демона: на модуль отправляется пустая папка, и принимающая сторона
 * создаёт её при передаче. */
internal object RsyncMkdir {

    /** Создаёт папку [name] в папке [parentPath] модуля; возвращает текст отказа или null. */
    fun create(context: Context, profile: Profile, parentPath: String, name: String): String? {
        RsyncBrowse.needLogin(context, profile, parentPath)?.let { return it }
        val rsync = Binaries.rsync(context)
            ?: return context.getString(R.string.browser_rsync_error)
        // Своя пустая папка на каждое создание: одновременные вызовы не пересекутся.
        val empty = File(context.cacheDir, "rsync_empty_" + System.nanoTime())
        try {
            if (!empty.mkdirs() && !empty.isDirectory) {
                return context.getString(R.string.browser_create_failed)
            }
        } catch (e: Exception) {
            return context.getString(R.string.browser_create_failed)
        }
        val target = RsyncList.join(parentPath, name)
        val args = RsyncList.mkdirArgs(rsync.absolutePath, profile, target, empty.absolutePath)
        val out = try {
            RsyncBrowse.exec(context, profile, args)
        } finally {
            // Пустая папка больше не нужна: убираем, чтобы кэш не рос.
            try {
                empty.delete()
            } catch (ignored: Exception) {
            }
        }
        if (out.code < 0) return context.getString(R.string.browser_rsync_error)
        val err = RsyncList.error(out.lines, out.code) ?: return null
        return if (RsyncList.readOnly(err)) context.getString(R.string.browser_rsync_readonly) else err
    }
}
