package org.rxsync.sync

import org.rxsync.ops.TrashRules

/** Правила отбора файлов для rsync: маски путей из профиля, их проверка и автоматические
 * исключения служебных объектов приложения. */
internal object RsyncFilters {

    /** Служебные объекты приложения: корзина и скрытые имена замены. Исключаются всегда. */
    val AUTO: List<String> = listOf(TrashRules.FOLDER, "*.rxsync-part-*", "*.rxsync-old-*")

    enum class Error { DASH, CONTROL, EMPTY, LONG }

    const val MAX_LEN = 255

    /** Строки списка правил без пробелов по краям; пустые отбрасываются. */
    fun lines(text: String): List<String> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** Маска правила: после «+» у правила-включения, иначе вся строка. */
    fun mask(line: String): String {
        val t = line.trim()
        return if (t.startsWith("+")) t.substring(1).trim() else t
    }

    /** Правило-включение начинается с «+»: файл, подходящий под маску, не исключается. */
    fun include(line: String): Boolean = line.trim().startsWith("+")

    /** Ошибка в строке правила; null — правило верное. */
    fun error(line: String): Error? {
        val t = line.trim()
        if (t.startsWith("-")) return Error.DASH
        if (t.any { it.code < 0x20 || it.code == 0x7f }) return Error.CONTROL
        val m = mask(t)
        if (m.isEmpty()) return Error.EMPTY
        if (m.length > MAX_LEN) return Error.LONG
        return null
    }

    /** Аргумент rsync для правила: «--exclude=маска» или «--include=маска». */
    fun arg(line: String): String =
        (if (include(line)) "--include=" else "--exclude=") + mask(line)

    /** Аргументы rsync для списка правил профиля; неверные строки пропускаются. */
    fun args(filters: List<String>): List<String> =
        filters.map { it.trim() }.filter { it.isNotEmpty() && error(it) == null }.map { arg(it) }

    /** Служебное имя приложения: папка корзины и скрытые имена замены. */
    fun service(name: String): Boolean =
        name == TrashRules.FOLDER ||
            (name.contains(".rxsync-part-") && name.substringAfterLast('.').startsWith("rxsync-part-")) ||
            (name.contains(".rxsync-old-") && name.substringAfterLast('.').startsWith("rxsync-old-"))

    private fun glob(pattern: String, text: String): Boolean {
        val sb = StringBuilder("^")
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '*' && i + 1 < pattern.length && pattern[i + 1] == '*' -> {
                    sb.append(".*")
                    i++
                }
                c == '*' -> sb.append("[^/]*")
                c == '?' -> sb.append("[^/]")
                else -> sb.append(Regex.escape(c.toString()))
            }
            i++
        }
        sb.append("$")
        return Regex(sb.toString()).matches(text)
    }

    /** Подходит ли путь [rel] (от папки-источника, через «/») под маску rsync [mask]. */
    fun matches(rel: String, mask: String): Boolean {
        val raw = mask.trim()
        if (raw.isEmpty()) return false
        val leading = raw.startsWith("/")
        val dirOnly = raw.endsWith("/")
        val m = raw.removePrefix("/").trimEnd('/')
        if (m.isEmpty()) return false
        // Маска с «/» (кроме завершающей) сверяется с путём, иначе — с именем компонента.
        val anchored = leading || m.contains("/")
        val parts = rel.split("/")
        if (dirOnly) {
            val parents = parts.dropLast(1)
            if (leading) return glob(m, parents.joinToString("/"))
            for (i in parents.indices) {
                val sub = parents.subList(i, parents.size).joinToString("/")
                if ((if (anchored) sub else parents[i]).let { glob(m, it) }) return true
            }
            return false
        }
        if (leading) return glob(m, parts.joinToString("/"))
        if (!anchored) return glob(m, parts.last())
        for (i in parts.indices) {
            val sub = parts.subList(i, parts.size).joinToString("/")
            if (glob(m, sub)) return true
        }
        return false
    }

    /** Проходит ли файл отбор: служебные объекты исключены всегда, затем правила по порядку
     * (первое совпавшее главное), затем ограничения размера из опций профиля. */
    fun pick(rel: String, size: Long, rules: List<String>, options: List<String>): Boolean {
        val parts = rel.split("/")
        if (parts.any { service(it) }) return false
        for (line in rules) {
            val t = line.trim()
            if (t.isEmpty() || error(t) != null) continue
            if (matches(rel, mask(t))) return include(t)
        }
        val lim = Limits.of(options)
        if (lim.maxSize >= 0 && size > lim.maxSize) return false
        if (lim.minSize >= 0 && size < lim.minSize) return false
        return true
    }

    /** Ограничения размера из опций профиля «--max-size=…» и «--min-size=…». */
    class Limits(val maxSize: Long, val minSize: Long) {
        companion object {
            fun of(options: List<String>): Limits {
                var maxSize = -1L
                var minSize = -1L
                for (o in options) {
                    val t = o.trim()
                    val i = t.indexOf('=')
                    if (i <= 0) continue
                    val flag = t.substring(0, i)
                    val v = t.substring(i + 1)
                    when (flag) {
                        "--max-size" -> maxSize = bytes(v)
                        "--min-size" -> minSize = bytes(v)
                    }
                }
                return Limits(maxSize, minSize)
            }

            /** Размер rsync: число с суффиксом K/M/G/T/P (двоичные) и необязательным iB/B. */
            fun bytes(v: String): Long {
                val s = v.trim().let { if (RsyncOptionValues.valid("--max-size", it)) it else return -1L }
                val i = s.indexOfFirst { it.isLetter() }
                val num = (if (i < 0) s else s.substring(0, i)).toDoubleOrNull() ?: return -1L
                val unit = if (i < 0) "" else s.substring(i, i + 1).uppercase()
                val mult = when (unit) {
                    "K" -> 1024L
                    "M" -> 1024L * 1024
                    "G" -> 1024L * 1024 * 1024
                    "T" -> 1024L * 1024 * 1024 * 1024
                    "P" -> 1024L * 1024 * 1024 * 1024 * 1024
                    else -> 1L
                }
                return (num * mult).toLong()
            }
        }
    }
}
