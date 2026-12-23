package org.rxsync.ui

import java.util.Date

/** Форматирование размеров и дат для карточек профилей. */
object Fmt {
    /** Единицы размера: по-русски «ГБ/МБ/КБ/Б», на других языках — «GB/MB/KB/B». */
    private fun u(ru: String, en: String): String = if (Lang.active() == Lang.RU) ru else en

    fun bytes(n: Long): String = when {
        n >= 1L shl 30 -> String.format("%.1f " + u("ГБ", "GB"), n / 1073741824.0)
        n >= 100L shl 20 -> String.format("%.0f " + u("МБ", "MB"), n / 1048576.0)
        n >= 1L shl 20 -> String.format("%.1f " + u("МБ", "MB"), n / 1048576.0)
        n >= 1024 -> String.format("%.0f " + u("КБ", "KB"), n / 1024.0)
        else -> "$n " + u("Б", "B")
    }

    /** Дата в том же виде, что Date.toString(): "Thu Dec 17 13:03:10 GMT+04:00 2026". */
    fun date(ms: Long): String = Date(ms).toString()

    /** Дата и время коротко: «20.12.2026 23:16». */
    fun dateTime(ms: Long): String {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = ms
        return String.format(
            "%02d.%02d.%04d %02d:%02d",
            c.get(java.util.Calendar.DAY_OF_MONTH),
            c.get(java.util.Calendar.MONTH) + 1,
            c.get(java.util.Calendar.YEAR),
            c.get(java.util.Calendar.HOUR_OF_DAY),
            c.get(java.util.Calendar.MINUTE)
        )
    }

    /** Окончание слова по числу: 1 файл, 2 файла, 5 файлов. */
    fun files(n: Int): String {
        val a = Math.abs(n) % 100
        val b = a % 10
        val ru = when {
            a in 11..14 -> "файлов"
            b == 1 -> "файл"
            b in 2..4 -> "файла"
            else -> "файлов"
        }
        if (Lang.active() == Lang.RU) return ru
        if (Lang.active() == Lang.EN) return if (Math.abs(n) == 1) "file" else "files"
        return Tr.t("файлов")
    }

    /** «Передан 1 файл» / «Передано 2 файла» / «Передано 5 файлов». */
    fun transferred(files: Int): String {
        val word = if (one(files)) "Передан" else "Передано"
        val w = if (Lang.active() == Lang.RU) word else Tr.t(word)
        return "$w $files " + files(files)
    }

    /** «Зашифровано 2 файла» / «Зашифрован 1 файл» — итог шифрованного запуска. */
    fun encrypted(files: Int): String {
        val word = if (one(files)) "Зашифрован" else "Зашифровано"
        val w = if (Lang.active() == Lang.RU) word else Tr.t(word)
        return "$w $files " + files(files)
    }

    /** «Удалён 1 файл» / «Удалено 5 файлов» (без числа — для строки «Удалено ${n} / …»). */
    fun deletedWord(deleted: Int): String {
        val word = if (one(deleted)) "Удалён" else "Удалено"
        return if (Lang.active() == Lang.RU) word else Tr.t(word)
    }

    private fun one(n: Int): Boolean {
        val a = Math.abs(n) % 100
        return a % 10 == 1 && a != 11
    }
}
