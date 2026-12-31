package org.rxsync.ops

/** Пути файловых операций: полные, с разделителем «/», без хвостовой косой черты (кроме «/»). */
object OpsPath {

    fun trim(path: String): String {
        var p = path
        while (p.length > 1 && p.endsWith("/")) p = p.substring(0, p.length - 1)
        return p
    }

    fun join(dir: String, name: String): String = when {
        dir.isEmpty() || dir == "/" -> "/$name"
        dir.endsWith("/") -> dir + name
        else -> "$dir/$name"
    }

    fun parent(path: String): String {
        val p = trim(path)
        val i = p.lastIndexOf('/')
        return if (i <= 0) "/" else p.substring(0, i)
    }

    fun name(path: String): String {
        val p = trim(path)
        return p.substring(p.lastIndexOf('/') + 1)
    }

    fun isInside(path: String, dir: String): Boolean {
        val d = trim(dir)
        val p = trim(path)
        if (d == "/") return true
        return p == d || p.startsWith("$d/")
    }
}
