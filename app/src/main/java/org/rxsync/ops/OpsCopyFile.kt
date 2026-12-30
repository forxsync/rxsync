package org.rxsync.ops

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import org.rxsync.util.Io

/**
 * Копирует файл [srcPath] в [dest] (имя для строки хода — [name]); true — скопирован целиком;
 * недописанный файл назначения убирается (сбой или остановка). На той же стороне с одним
 * соединением (FTP/FTPS) две передачи сразу не идут: файл сначала читается во временный,
 * затем пишется в назначение.
 */
internal fun OpsEngine.copyFile(srcPath: String, dest: String, name: String): Boolean =
    if (src === dst && !src.dualStreams) copyFileStaged(srcPath, dest, name)
    else {
        var complete = false
        try {
            src.openRead(srcPath).use { inp ->
                dst.openWrite(dest).use { out -> complete = pump(inp, out, name, true) }
            }
        } catch (e: Exception) {
            rep.fail(srcPath, e)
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
        tmp = File.createTempFile("rxsync_op_", ".tmp")
        src.openRead(srcPath).use { inp ->
            tmp.outputStream().use { out -> complete = pump(inp, out, name, true) }
        }
        if (complete) {
            tmp.inputStream().use { inp ->
                dst.openWrite(dest).use { out -> complete = pump(inp, out, name, false) }
            }
        }
    } catch (e: Exception) {
        rep.fail(srcPath, e)
    } finally {
        if (tmp != null) tmp.delete()
        if (!complete) Io.close { dst.delete(dest, false) }
    }
    return complete
}

/**
 * Переливает [inp] в [out] по частям; [count] — считать байты и показывать ход.
 * true — поток дочитан до конца, false — остановка или отмена.
 */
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
