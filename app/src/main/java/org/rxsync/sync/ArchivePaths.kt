package org.rxsync.sync

import java.io.File

/**
 * Проверки путей и имён из индекса архива перед распаковкой. Индекс мог быть
 * подделан, поэтому всё, что приходит из него, считается недоверенным.
 */
object ArchivePaths {

    /** Путь из индекса безопасен для записи в выбранную папку? (только относительный, без «..»). */
    fun safeRelative(path: String): Boolean {
        if (path.isEmpty() || path.startsWith("/") || path.contains('\u0000')) return false
        for (part in path.split('/')) {
            if (part.isEmpty() || part == "." || part == "..") return false
        }
        return true
    }

    /** Имя объекта: простое имя файла без «/», обратной косой черты, «..» и NUL. */
    fun safeObjectName(obj: String): Boolean =
        obj.isNotEmpty() && obj != "." && obj != ".." &&
            !obj.contains('/') && !obj.contains('\\') && !obj.contains('\u0000')

    /**
     * Файл [out] не выходит каноническим путём за папку [root] (корень, уже canonical).
     * Сравнение построчное по разделителю: «/data/a» не считается частью «/data/ab».
     */
    fun insideRoot(out: File, root: File): Boolean {
        val path = try {
            out.canonicalPath
        } catch (e: Exception) {
            return false
        }
        val base = root.path.trimEnd(File.separatorChar)
        return path == base || path.startsWith(base + File.separatorChar)
    }

    /** Имя последней папки пути: "/storage/Download" → "Download", "Backup/Test/APK" → "APK". */
    fun baseName(path: String): String =
        path.trim().trimEnd('/').substringAfterLast('/').trim()

    /** Имя папки для источника-корня сервера: у «/» своего имени нет. */
    const val ROOT_NAME = "root"

    /** Путь — корень: «/», «//» и тому подобное; пустая строка корнем не считается. */
    fun isRoot(path: String): Boolean {
        val t = path.trim()
        return t.isNotEmpty() && t.trim('/').isEmpty()
    }

    /**
     * Имя источника для подпапки назначения и шифрованного архива: как [baseName],
     * но у корня сервера («/») — [ROOT_NAME], иначе остаётся пустым.
     */
    fun sourceName(path: String): String {
        val n = baseName(path)
        if (n.isNotEmpty()) return n
        return if (isRoot(path)) ROOT_NAME else ""
    }
}
