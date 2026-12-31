package org.rxsync.net

/** Пути обзора по SMB: корень «/» — список общих папок, «/шара» — начало шары, «/шара/папка» — внутри
 * шары. Чистые функции, проверяются юнит-тестом. */
internal object SmbPaths {

    const val ROOT = "/"

    /** Адрес сервера без пробелов; у адреса IPv6 снимаются квадратные скобки. */
    fun normalizeHost(host: String?): String {
        var h = host?.trim().orEmpty()
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length - 1)
        return h
    }

    fun isRoot(path: String): Boolean = path.isEmpty() || path == ROOT

    /** «/шара/папка» → шара «шара» и папка «папка» (с обратными слешами для SMB); у корня — пустые
     * строки. */
    fun split(path: String): Pair<String, String> {
        if (isRoot(path)) return "" to ""
        val parts = path.trim('/').split('/')
        val share = parts.firstOrNull().orEmpty()
        val inner = parts.drop(1).filter { it.isNotEmpty() }.joinToString("\\")
        return share to inner
    }

    /** Путь внутри шары: «/шара/папка/имя» → «папка\\имя» (пустой у корня шары). */
    fun inner(path: String): String = split(path).second

    /** Имя шары в пути окна. */
    fun shareOf(path: String): String = split(path).first

    /** Обе папки внутри одной общей папки (имена шар без учёта регистра). */
    fun sameShare(a: String, b: String): Boolean =
        shareOf(a).equals(shareOf(b), ignoreCase = true)

    /** Путь окна к объекту в папке [dir]: у корня — «/имя», иначе «папка/имя». */
    fun join(dir: String, name: String): String =
        if (isRoot(dir)) ROOT + name else dir.trimEnd('/') + "/" + name

    /** Родительская папка в обзоре: «/шара/папка» → «/шара», «/шара» → «/». */
    fun parentOf(path: String): String {
        val p = path.trimEnd('/')
        if (p.isEmpty() || p == ROOT) return ROOT
        val cut = p.lastIndexOf('/')
        return if (cut <= 0) ROOT else p.substring(0, cut)
    }
}
