package org.rxsync.ops

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Корзина профиля: правила путей, имён папок по дате и списка удалённых объектов. Чистые
 * функции без Android — проверяются JVM-тестами. */
object TrashRules {

    /** Скрытая папка корзины в верхней папке обзора стороны. */
    const val FOLDER = ".rxsync-trash"

    /** Список удалённых объектов в папке даты: строки «исходный путь<TAB>путь в папке даты». */
    const val LIST = ".rxsync-list.txt"

    /** Срок хранения по умолчанию и пределы настройки, суток. */
    const val DAYS_DEFAULT = 30
    const val DAYS_MIN = 1
    const val DAYS_MAX = 30

    /** Размер корзины, после которого показывается предупреждение, байт. */
    const val WARN_SIZE = 1024L * 1024 * 1024

    private val DATE = Regex("""\d{2}-\d{2}-\d{4}""")

    /** Имя папки даты удаления: «дд-ММ-гггг» (местное время). */
    fun dateName(now: Long): String = SimpleDateFormat("dd-MM-yyyy", Locale.ROOT).format(Date(now))

    /** Начало суток папки даты «дд-ММ-гггг»; null — имя не подходит. */
    fun dateMillis(name: String): Long? {
        if (!DATE.matches(name)) return null
        return try {
            val f = SimpleDateFormat("dd-MM-yyyy", Locale.ROOT)
            f.isLenient = false
            f.parse(name)?.time
        } catch (e: Exception) {
            null
        }
    }

    /** Путь относительно верхней папки [root]: «Папка/файл.txt»; null — путь вне корня. */
    fun relative(root: String, path: String): String? {
        val r = OpsPath.trim(root)
        val p = OpsPath.trim(path)
        if (r == "/") return p.trimStart('/').ifEmpty { null }
        if (p == r) return null
        val prefix = "$r/"
        if (!p.startsWith(prefix)) return null
        return p.substring(prefix.length).ifEmpty { null }
    }

    /** Полный путь в корзине: «<root>/.rxsync-trash/<дата>/<путь в папке даты>». */
    fun inTrash(root: String, date: String, stored: String): String =
        OpsPath.join(OpsPath.join(OpsPath.join(root, FOLDER), date), stored.trim().trimStart('/'))

    /** Имя с номером копии: «a.txt» → «a (2).txt», папка «Папка» → «Папка (2)». */
    fun copyName(name: String, n: Int): String {
        if (n <= 1) return name
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) + " ($n)" + name.substring(dot) else "$name ($n)"
    }

    /** Путь в папке даты с номером копии для [rel]: «Папка/a.txt» → «Папка/a (2).txt». */
    fun copyPath(rel: String, n: Int): String {
        if (n <= 1) return rel
        val parent = OpsPath.parent("/$rel").trimStart('/')
        val name = copyName(OpsPath.name("/$rel"), n)
        return if (parent.isEmpty()) name else "$parent/$name"
    }

    /** Строки списка: пары «исходный путь» и «путь в папке даты». */
    fun parseList(text: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (line in text.split('\n')) {
            val t = line.trim('\r', ' ', '\t')
            if (t.isEmpty()) continue
            val i = t.indexOf('\t')
            if (i <= 0) continue
            val orig = t.substring(0, i).trim()
            val stored = t.substring(i + 1).trim()
            if (orig.isNotEmpty() && stored.isNotEmpty()) out.add(orig to stored)
        }
        return out
    }

    fun renderList(entries: List<Pair<String, String>>): String =
        entries.joinToString("") { "${it.first}\t${it.second}\n" }

    /** Срок хранения из настроек, приведённый к пределам 1–30 суток. */
    fun clampDays(days: Int): Int = when {
        days < DAYS_MIN -> DAYS_MIN
        days > DAYS_MAX -> DAYS_MAX
        else -> days
    }
}
