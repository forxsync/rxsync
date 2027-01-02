package org.rxsync.ui

import android.content.Context
import org.rxsync.app.R

/** Форматирование размеров, дат и окончаний слов для карточек и итогов запусков. */
object Fmt {

    fun bytes(ctx: Context, n: Long): String = when {
        n >= 1L shl 30 -> ctx.getString(R.string.size_gb, n / 1073741824.0)
        n >= 100L shl 20 -> ctx.getString(R.string.size_mb0, n / 1048576.0)
        n >= 1L shl 20 -> ctx.getString(R.string.size_mb, n / 1048576.0)
        n >= 1024 -> ctx.getString(R.string.size_kb0, n / 1024.0)
        else -> ctx.getString(R.string.size_bytes, n)
    }

    fun dateTime(ms: Long): String {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = ms
        // Locale.ROOT: цифры даты и времени всегда арабские, без настройки языка системы.
        return String.format(
            java.util.Locale.ROOT,
            "%02d.%02d.%04d %02d:%02d",
            c.get(java.util.Calendar.DAY_OF_MONTH),
            c.get(java.util.Calendar.MONTH) + 1,
            c.get(java.util.Calendar.YEAR),
            c.get(java.util.Calendar.HOUR_OF_DAY),
            c.get(java.util.Calendar.MINUTE)
        )
    }

    /** День недели на языке приложения: «Воскресенье», «Sunday», «星期日». Пусто — если дата вне календаря. */
    fun weekday(ctx: Context, ms: Long): String {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = ms
        val days = ctx.resources.getStringArray(R.array.weekdays)
        val i = c.get(java.util.Calendar.DAY_OF_WEEK) - 1
        return days.getOrElse(i) { "" }
    }

    fun files(ctx: Context, n: Int): String =
        ctx.resources.getQuantityString(R.plurals.fmt_files, n, n)

    fun transferred(ctx: Context, files: Int): String =
        ctx.resources.getQuantityString(R.plurals.fmt_transferred, files, files)

    /** Предпросмотр: «К передаче: 6 файлов». */
    fun wouldTransfer(ctx: Context, files: Int): String =
        ctx.resources.getQuantityString(R.plurals.fmt_would_transfer, files, files)

    /** Предпросмотр: «К удалению: 2 файла». */
    fun wouldDelete(ctx: Context, files: Int): String =
        ctx.resources.getQuantityString(R.plurals.fmt_would_delete, files, files)

    fun encrypted(ctx: Context, files: Int): String =
        ctx.resources.getQuantityString(R.plurals.fmt_encrypted, files, files)

    fun deleted(ctx: Context, files: Int): String =
        ctx.resources.getQuantityString(R.plurals.fmt_deleted_files, files, files)

    /** Строка для итога запуска: «удалено 2 файла» (со строчной буквы, как «передано …»). */
    fun deletedLower(ctx: Context, files: Int): String =
        deleted(ctx, files).replaceFirstChar { it.lowercase() }
}
