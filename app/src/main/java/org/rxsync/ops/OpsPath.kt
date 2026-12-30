package org.rxsync.ops

/**
 * Пути файловых операций: полные, с разделителем «/», без хвостовой косой черты
 * (кроме корня «/»). На устройстве это путь от корня памяти (например
 * `/storage/emulated/0/…`), на сервере — от корня сервера.
 */
object OpsPath {

    /** Убирает хвостовые косые черты. */
    fun trim(path: String): String {
        var p = path
        while (p.length > 1 && p.endsWith("/")) p = p.substring(0, p.length - 1)
        return p
    }

    /** Путь объекта [name] в папке [dir]. */
    fun join(dir: String, name: String): String = when {
        dir.isEmpty() || dir == "/" -> "/$name"
        dir.endsWith("/") -> dir + name
        else -> "$dir/$name"
    }

    /** Родительская папка. */
    fun parent(path: String): String {
        val p = trim(path)
        val i = p.lastIndexOf('/')
        return if (i <= 0) "/" else p.substring(0, i)
    }

    /** Имя последнего элемента пути. */
    fun name(path: String): String {
        val p = trim(path)
        return p.substring(p.lastIndexOf('/') + 1)
    }

    /** [path] — та же папка [dir] или лежит внутри неё. */
    fun isInside(path: String, dir: String): Boolean {
        val d = trim(dir)
        val p = trim(path)
        if (d == "/") return true
        return p == d || p.startsWith("$d/")
    }
}
