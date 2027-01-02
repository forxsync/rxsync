package org.rxsync.sync

/** Значения опций rsync с параметром: проверка записи размера и возраста файлов. */
internal object RsyncOptionValues {

    private val SIZE = Regex("""^\d+(\.\d+)?[kKmMgGtTpP]?(i?[bB])?$""")
    /** Опции, которым нужно значение: размер файла. */
    val VALUED: Set<String> = setOf("--max-size", "--min-size")

    /** Верно ли значение опции [flag]; для опций без значения — всегда верно. */
    fun valid(flag: String, value: String): Boolean {
        val v = value.trim()
        if (v.isEmpty()) return false
        return when (flag) {
            "--max-size", "--min-size" -> SIZE.matches(v)
            else -> true
        }
    }

    /** Аргумент rsync «опция=значение». */
    fun arg(flag: String, value: String): String = "$flag=${value.trim()}"
}
