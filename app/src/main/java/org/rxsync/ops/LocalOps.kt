package org.rxsync.ops

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import org.rxsync.app.R
import org.rxsync.ui.Str

/**
 * Файловые операции на устройстве: обычные файлы и папки памяти. Символические ссылки
 * не раскрываются: у ссылки [OpsEntry.link] равно true, а [OpsEntry.dir] — false.
 */
class LocalOps : FileOps {

    override fun list(path: String): List<OpsEntry> {
        val items = File(path).listFiles() ?: throw OpsException(Str.get(R.string.ops_err_list, path))
        return items.map { entry(it) }
    }

    override fun stat(path: String): OpsEntry? {
        val f = File(path)
        val link = Files.isSymbolicLink(f.toPath())
        if (!link && !f.exists()) return null
        return entry(f, link)
    }

    /** Запись каталога для файла [f]; [link] — символическая ссылка (по ней не переходим). */
    private fun entry(f: File, link: Boolean = Files.isSymbolicLink(f.toPath())): OpsEntry {
        val dir = !link && f.isDirectory
        return OpsEntry(f.name, dir, if (dir) -1L else if (link) 0L else f.length(), link)
    }

    override fun mkdir(path: String) {
        if (!File(path).mkdir()) throw OpsException(Str.get(R.string.ops_err_mkdir, path))
    }

    override fun delete(path: String, dir: Boolean) {
        // Удаление символической ссылки убирает саму ссылку, её цель остаётся.
        if (!File(path).delete()) throw OpsException(Str.get(R.string.ops_err_delete, path))
    }

    override fun rename(from: String, to: String) {
        if (!File(from).renameTo(File(to))) throw OpsException(Str.get(R.string.ops_err_rename, from))
    }

    override fun openRead(path: String): InputStream = try {
        FileInputStream(File(path))
    } catch (e: Exception) {
        throw OpsException(Str.get(R.string.ops_err_read, path))
    }

    override fun openWrite(path: String): OutputStream = try {
        FileOutputStream(File(path))
    } catch (e: Exception) {
        throw OpsException(Str.get(R.string.ops_err_write, path))
    }
}
