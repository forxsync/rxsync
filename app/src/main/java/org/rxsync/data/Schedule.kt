package org.rxsync.data

import android.content.Context
import org.rxsync.app.R
import java.util.Calendar
import org.json.JSONArray
import org.json.JSONObject

/**
 * Расписание синхронизации: список строк «ежедневно / еженедельно + время (+ день недели)».
 * Строки хранятся строкой JSON как в общих настройках приложения, так и в своём расписании профиля.
 */
object Schedule {

    /** Одна строка расписания. [day]: 1 — понедельник … 7 — воскресенье (для еженедельной строки). */
    data class Row(
        val weekly: Boolean = false,
        val hour: Int = 8,
        val minute: Int = 0,
        val day: Int = 1
    )

    /** Короткие названия дней недели (ресурсы): 1 — понедельник … 7 — воскресенье. */
    private val DAY_IDS = intArrayOf(
        R.string.sched_day_1, R.string.sched_day_2, R.string.sched_day_3, R.string.sched_day_4,
        R.string.sched_day_5, R.string.sched_day_6, R.string.sched_day_7
    )

    /** Названия дней в описании строки: «по понедельникам». */
    private val DAY_FULL_IDS = intArrayOf(
        R.string.sched_day_full_1, R.string.sched_day_full_2, R.string.sched_day_full_3,
        R.string.sched_day_full_4, R.string.sched_day_full_5, R.string.sched_day_full_6,
        R.string.sched_day_full_7
    )

    /** Короткие названия дней недели для списка выбора: 1 → «Пн». */
    fun dayLabels(ctx: Context): Array<String> = Array(7) { ctx.getString(DAY_IDS[it]) }

    /** Короткие названия дней недели для строки описания без экрана (русские). */
    private val DAY_SHORT = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

    /** Короткое название дня недели: 1 → «Пн». */
    fun dayLabel(ctx: Context, day: Int): String =
        ctx.getString(DAY_IDS[(day - 1).coerceIn(0, DAY_IDS.size - 1)])

    /** Описание строки словами: «каждый день в 08:00» или «по понедельникам в 10:30». */
    fun describeRow(ctx: Context, row: Row): String {
        val time = String.format(java.util.Locale.US, "%02d:%02d", row.hour, row.minute)
        return if (row.weekly) ctx.getString(
            R.string.sched_row_weekly,
            ctx.getString(DAY_FULL_IDS[(row.day - 1).coerceIn(0, DAY_FULL_IDS.size - 1)]),
            time
        ) else ctx.getString(R.string.sched_row_daily, time)
    }

    /** Разбирает сохранённое расписание; пустое или битое — одна строка «ежедневно в 08:00». */
    fun parse(json: String?): MutableList<Row> {
        val rows = ArrayList<Row>()
        val text = json?.trim().orEmpty()
        if (text.isNotEmpty()) {
            try {
                val arr = JSONArray(text)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    rows.add(
                        Row(
                            weekly = o.optBoolean("weekly", false),
                            hour = o.optInt("hour", 8).coerceIn(0, 23),
                            minute = o.optInt("minute", 0).coerceIn(0, 59),
                            day = o.optInt("day", 1).coerceIn(1, 7)
                        )
                    )
                }
            } catch (e: Exception) {
                Diag.warn("Schedule", e)
                rows.clear()
            }
        }
        if (rows.isEmpty()) rows.add(Row())
        return rows
    }

    /** Сохраняет расписание в строку JSON. */
    fun format(rows: List<Row>): String {
        val arr = JSONArray()
        for (r in rows) {
            val o = JSONObject()
            o.put("weekly", r.weekly)
            o.put("hour", r.hour.coerceIn(0, 23))
            o.put("minute", r.minute.coerceIn(0, 59))
            o.put("day", r.day.coerceIn(1, 7))
            arr.put(o)
        }
        return arr.toString()
    }

    /** Ближайшее время срабатывания строки после момента [from] (мс). */
    fun nextTime(row: Row, from: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = from
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.set(Calendar.HOUR_OF_DAY, row.hour.coerceIn(0, 23))
        c.set(Calendar.MINUTE, row.minute.coerceIn(0, 59))
        if (row.weekly) {
            // В Calendar: 1 — воскресенье, 2 — понедельник, … 7 — суббота.
            val target = if (row.day >= 7) Calendar.SUNDAY else row.day + 1
            val current = c.get(Calendar.DAY_OF_WEEK)
            c.add(Calendar.DAY_OF_MONTH, (target - current + 7) % 7)
            if (c.timeInMillis <= from) c.add(Calendar.DAY_OF_MONTH, 7)
        } else if (c.timeInMillis <= from) {
            c.add(Calendar.DAY_OF_MONTH, 1)
        }
        return c.timeInMillis
    }

    /** Ближайшее срабатывание любой строки после [from]; 0 — строк нет. */
    fun nextTime(rows: List<Row>, from: Long): Long {
        var best = 0L
        for (r in rows) {
            val t = nextTime(r, from)
            if (best == 0L || t < best) best = t
        }
        return best
    }

    /** Было ли срабатывание строк в интервале (from, to]. */
    fun firedBetween(rows: List<Row>, from: Long, to: Long): Boolean {
        if (rows.isEmpty()) return false
        val t = nextTime(rows, from)
        return t > 0 && t <= to
    }

    /** Короткое описание строк для подсказок: «08:00; Пн 10:30». */
    fun describe(rows: List<Row>): String {
        val parts = ArrayList<String>()
        for (r in rows) {
            val time = String.format(java.util.Locale.US, "%02d:%02d", r.hour, r.minute)
            parts.add(if (r.weekly) "${DAY_SHORT[(r.day - 1).coerceIn(0, 6)]} $time" else time)
        }
        return parts.joinToString("; ")
    }
}
