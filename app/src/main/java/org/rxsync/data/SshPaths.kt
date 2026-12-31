package org.rxsync.data

/**
 * Пути на сервере в единой системе координат.
 *
 * В профиле пути источника и назначения хранятся каноническими — абсолютными путями
 * сервера. У каждого SSH-подключения есть необязательный «корень» (path_root): реальный
 * путь сервера, который подключение видит как свой «/» (например, chroot у SFTP-пользователя
 * или папка rrsync у rsync-пользователя). Обзор показывает путь в пространстве имён
 * подключения, rsync получает путь относительно корня своего подключения.
 */
object SshPaths {

    /** Приводит путь к виду «/a/b»: без «//», «.» и «..», без хвостового «/», всегда от корня. */
    fun normalize(path: String): String {
        val src = path.trim()
        if (src.isEmpty()) return "/"
        val parts = ArrayList<String>()
        for (p in src.split('/')) {
            when (p) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(p)
            }
        }
        return if (parts.isEmpty()) "/" else "/" + parts.joinToString("/")
    }

    /** Путь из обзора (в пространстве имён подключения) → канонический путь сервера. */
    fun browseToCanonical(root: String, browse: String): String {
        val r = normalize(root)
        val b = normalize(browse)
        if (r == "/") return b
        if (b == "/") return r
        return r + b
    }

    /**
     * Путь окна обзора → путь для запроса к SFTP. Пустая строка — домашний каталог
     * пользователя: при корне «/» так и остаётся, при своём корне открывается сам корень
     * (окно показывает его как «/»).
     */
    fun browseToSftp(root: String, browse: String): String {
        val r = normalize(root)
        if (browse.isEmpty()) return if (r == "/") "" else r
        return browseToCanonical(r, browse)
    }

    /** Канонический путь → путь в пространстве имён подключения (для обзора). Вне корня — «/». */
    fun canonicalToBrowse(root: String, canonical: String): String {
        val r = normalize(root)
        val c = normalize(canonical)
        if (r == "/") return c
        if (c == r) return "/"
        if (c.startsWith("$r/")) return c.substring(r.length)
        return "/"
    }

    /**
     * Канонический путь → путь для rsync-подключения: «/» — сам корень, «/sub» — подпапка.
     * null — путь вне корня rsync-пользователя.
     */
    fun canonicalToRsync(root: String, canonical: String): String? {
        val r = normalize(root)
        val c = normalize(canonical)
        if (r == "/") return c
        if (c == r) return "/"
        if (c.startsWith("$r/")) return c.substring(r.length)
        return null
    }

    /** Канонический путь внутри [base]: base + / + name. */
    fun child(base: String, name: String): String =
        normalize(normalize(base).trimEnd('/') + "/" + name)

    /** Последний компонент пути: «/a/b/» → «b», «/» → «». */
    fun name(path: String): String {
        val n = normalize(path)
        if (n == "/") return ""
        return n.substringAfterLast('/')
    }
}
