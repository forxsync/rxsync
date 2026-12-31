package org.rxsync.ops

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import org.rxsync.app.R
import org.rxsync.ui.Str
import org.rxsync.util.Io
import org.rxsync.util.Storage

/** Копирует файл [srcPath] в [dest] (имя для строки хода — [name]); true — скопирован целиком;
 * недописанный файл назначения убирается (сбой или остановка). */
internal fun OpsEngine.copyFile(srcPath: String, dest: String, name: String): Boolean =
    if (src === dst && !src.dualStreams) copyFileStaged(srcPath, dest, name)
    else {
        var pumped = false
        var complete = false
        try {
            src.openRead(srcPath).use { inp ->
                dst.openWrite(dest).use { out -> pumped = pump(inp, out, name, true) }
            }
            // Копия полная только после того, как оба потока закрылись без ошибок.
            complete = pumped
        } catch (e: Exception) {
            // Остановка — не сбой: исключение могло прийти от закрытия потока (FTP).
            if (!cancelled()) rep.fail(srcPath, e)
        } finally {
            if (!complete) Io.close { dst.delete(dest, false) }
        }
        complete
    }

/** Копия файла через временный файл: одно соединение не ведёт чтение и запись сразу. */
private fun OpsEngine.copyFileStaged(srcPath: String, dest: String, name: String): Boolean {
    var tmp: File? = null
    var complete = false
    try {
        tmp = newTempFile(srcPath)
        src.openRead(srcPath).use { inp ->
            tmp.outputStream().use { out -> complete = pump(inp, out, name, true) }
        }
        if (complete) {
            complete = false
            tmp.inputStream().use { inp ->
                dst.openWrite(dest).use { out -> complete = pump(inp, out, name, false) }
            }
        }
    } catch (e: Exception) {
        if (!cancelled()) rep.fail(srcPath, e)
    } finally {
        if (tmp != null) tmp.delete()
        if (!complete) Io.close { dst.delete(dest, false) }
    }
    return complete
}

/** Временный файл для копии через буфер: в каталоге [OpsEngine.tmpDir] (кэш приложения), если он
 * задан, с проверкой свободного места; иначе — системный временный файл. */
private fun OpsEngine.newTempFile(srcPath: String): File {
    val dir = tmpDir ?: return File.createTempFile("rxsync_op_", ".tmp")
    if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
        throw OpsException(Str.get(R.string.ops_err_mkdir, dir.name))
    }
    val size = try {
        src.stat(srcPath)?.size ?: -1L
    } catch (e: Exception) {
        -1L
    }
    if (size > 0 && Storage.freeBytes(dir) < size) throw OpsException(Str.get(R.string.ops_err_no_space))
    return File.createTempFile("rxsync_op_", ".tmp", dir)
}

/** Переливает [inp] в [out] по частям; [count] — считать байты и показывать ход. true — поток
 * дочитан до конца, false — остановка или отмена. */
private fun OpsEngine.pump(inp: InputStream, out: OutputStream, name: String, count: Boolean): Boolean {
    val buf = ByteArray(BUFFER)
    while (!cancelled()) {
        val n = inp.read(buf)
        if (n < 0) return true
        out.write(buf, 0, n)
        if (count) {
            rep.addBytes(n)
            rep.report(name)
        }
    }
    return false
}

private const val BUFFER = 64 * 1024
