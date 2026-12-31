package org.rxsync.ops

import org.rxsync.app.R
import org.rxsync.ui.Str

/**
 * Удаление объекта целиком: файл, пустая папка или папка со всем содержимым.
 * Символические ссылки не раскрываются: удаляется сама ссылка, её цель остаётся.
 * Сбой любого объекта передаётся в [onFail], обход продолжается; остановка прекращает
 * удаление (что не успели — остаётся).
 */
internal object OpsRemove {

    /** Удаляет [path] ([dir] — папка, как её показал обзор). true — удалено целиком и без сбоев. */
    fun tree(
        ops: FileOps,
        path: String,
        dir: Boolean,
        cancelled: () -> Boolean,
        onFail: (String, Exception) -> Unit
    ): Boolean {
        // Папка из обзора может оказаться символической ссылкой: удаляем только ссылку.
        if (dir && linkOf(ops, path)) return unlink(ops, path, onFail)
        return remove(ops, path, dir, cancelled, onFail, 0)
    }

    /** Ссылка ли это по данным драйвера (по ссылке не переходим); ошибка — не ссылка. */
    private fun linkOf(ops: FileOps, path: String): Boolean = try {
        ops.stat(path)?.link == true
    } catch (e: Exception) {
        false
    }

    /** Удаление файла или символической ссылки: у ссылки убирается сама ссылка. */
    private fun unlink(ops: FileOps, path: String, onFail: (String, Exception) -> Unit): Boolean = try {
        ops.delete(path, false)
        true
    } catch (e: Exception) {
        onFail(path, e)
        false
    }

    /** Удаление папки [path] с содержимым; [depth] — вложенность от начала обхода. */
    private fun remove(
        ops: FileOps,
        path: String,
        dir: Boolean,
        cancelled: () -> Boolean,
        onFail: (String, Exception) -> Unit,
        depth: Int
    ): Boolean {
        if (!dir) return unlink(ops, path, onFail)
        if (depth > MAX_DEPTH) {
            onFail(path, OpsException(Str.get(R.string.ops_err_deep, path)))
            return false
        }
        val entries = try {
            ops.list(path)
        } catch (e: Exception) {
            onFail(path, e)
            return false
        }
        var ok = true
        for (e in entries) {
            if (cancelled()) return false
            val child = OpsPath.join(path, e.name)
            val made = if (e.link) unlink(ops, child, onFail)
            else remove(ops, child, e.dir, cancelled, onFail, depth + 1)
            if (!made) ok = false
        }
        if (!ok) return false
        return try {
            ops.delete(path, true)
            true
        } catch (e: Exception) {
            onFail(path, e)
            false
        }
    }

    private const val MAX_DEPTH = 64
}
