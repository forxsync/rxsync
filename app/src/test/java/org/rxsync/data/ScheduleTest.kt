package org.rxsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** Расписание: разбор и сохранение строк, ближайшее время, дни недели, переход через полночь. */
class ScheduleTest {

    /** Календарь в заданной точке: 2026-12-24 (четверг) 14:07:00. */
    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val c = Calendar.getInstance()
        c.set(year, month - 1, day, hour, minute, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun fields(t: Long): List<Int> {
        val c = Calendar.getInstance()
        c.timeInMillis = t
        return listOf(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
            c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.DAY_OF_WEEK)
        )
    }

    @Test
    fun parseEmptyOrBrokenGivesDailyDefault() {
        assertEquals(listOf(Schedule.Row(false, 8, 0, 1)), Schedule.parse(null))
        assertEquals(listOf(Schedule.Row(false, 8, 0, 1)), Schedule.parse(""))
        assertEquals(listOf(Schedule.Row(false, 8, 0, 1)), Schedule.parse("не json"))
        assertEquals(listOf(Schedule.Row(false, 8, 0, 1)), Schedule.parse("[]"))
    }

    @Test
    fun parseClampsAndDefaults() {
        val rows = Schedule.parse("""[{"weekly":true,"hour":99,"minute":-5,"day":0}]""")
        assertEquals(1, rows.size)
        assertTrue(rows[0].weekly)
        assertEquals(23, rows[0].hour)
        assertEquals(0, rows[0].minute)
        assertEquals(1, rows[0].day)
    }

    @Test
    fun formatAndParseRoundTrip() {
        val rows = listOf(
            Schedule.Row(false, 8, 0, 1),
            Schedule.Row(true, 10, 30, 7),
            Schedule.Row(true, 23, 59, 2)
        )
        val json = Schedule.format(rows)
        assertEquals(rows, Schedule.parse(json))
    }

    @Test
    fun dailyNextTimeSameDayOrNextDay() {
        val thursday = at(2026, 12, 24, 14, 7)
        // Ещё не наступило сегодня.
        val t1 = Schedule.nextTime(Schedule.Row(false, 18, 0), thursday)
        assertEquals(listOf(2026, 12, 24, 18, 0), fields(t1).subList(0, 5))
        // Уже прошло сегодня — переносится на завтра.
        val t2 = Schedule.nextTime(Schedule.Row(false, 8, 0), thursday)
        assertEquals(listOf(2026, 12, 25, 8, 0), fields(t2).subList(0, 5))
    }

    @Test
    fun dailyNextTimeExactlyNowMovesToTomorrow() {
        val now = at(2026, 12, 24, 8, 0)
        val t = Schedule.nextTime(Schedule.Row(false, 8, 0), now)
        assertEquals(listOf(2026, 12, 25, 8, 0), fields(t).subList(0, 5))
    }

    @Test
    fun dailyNextTimeAcrossMidnight() {
        val lateEvening = at(2026, 12, 24, 23, 50)
        val t = Schedule.nextTime(Schedule.Row(false, 0, 5), lateEvening)
        assertEquals(listOf(2026, 12, 25, 0, 5), fields(t).subList(0, 5))
    }

    @Test
    fun dailyNextTimeAcrossMonthAndYear() {
        val dec31 = at(2026, 12, 31, 23, 50)
        val t = Schedule.nextTime(Schedule.Row(false, 0, 5), dec31)
        assertEquals(listOf(2027, 1, 1, 0, 5), fields(t).subList(0, 5))
    }

    @Test
    fun weeklyNextTimeSameWeekdayLaterToday() {
        val thursday = at(2026, 12, 24, 14, 7)
        // Четверг — день 4.
        val t = Schedule.nextTime(Schedule.Row(true, 16, 0, 4), thursday)
        assertEquals(listOf(2026, 12, 24, 16, 0), fields(t).subList(0, 5))
    }

    @Test
    fun weeklyNextTimeSameWeekdayAlreadyPassedMovesAWeek() {
        val thursday = at(2026, 12, 24, 14, 7)
        val t = Schedule.nextTime(Schedule.Row(true, 10, 0, 4), thursday)
        assertEquals(listOf(2026, 12, 31, 10, 0), fields(t).subList(0, 5))
    }

    @Test
    fun weeklyNextTimeOtherDayOfWeek() {
        val thursday = at(2026, 12, 24, 14, 7)
        // Воскресенье — день 7, это ближайшее (через три дня).
        val sunday = fields(Schedule.nextTime(Schedule.Row(true, 9, 0, 7), thursday))
        assertEquals(listOf(2026, 12, 27, 9, 0), sunday.subList(0, 5))
        assertEquals(Calendar.SUNDAY, sunday[5])
        // Понедельник — день 1, через четыре дня.
        val monday = fields(Schedule.nextTime(Schedule.Row(true, 9, 0, 1), thursday))
        assertEquals(listOf(2026, 12, 28, 9, 0), monday.subList(0, 5))
        assertEquals(Calendar.MONDAY, monday[5])
        // Суббота — день 6, через два дня.
        val saturday = fields(Schedule.nextTime(Schedule.Row(true, 9, 0, 6), thursday))
        assertEquals(listOf(2026, 12, 26, 9, 0), saturday.subList(0, 5))
    }

    @Test
    fun earliestRowWinsInList() {
        val thursday = at(2026, 12, 24, 14, 7)
        val rows = listOf(
            Schedule.Row(true, 10, 0, 4),   // следующий четверг 10:00
            Schedule.Row(false, 18, 0),      // сегодня 18:00
            Schedule.Row(true, 9, 0, 7)      // воскресенье 9:00
        )
        val t = Schedule.nextTime(rows, thursday)
        assertEquals(listOf(2026, 12, 24, 18, 0), fields(t).subList(0, 5))
    }

    @Test
    fun nextTimeOfEmptyListIsZero() {
        assertEquals(0L, Schedule.nextTime(emptyList(), at(2026, 12, 24, 14, 7)))
    }

    @Test
    fun firedBetweenFindsDueRow() {
        val thursday = at(2026, 12, 24, 14, 7)
        val rows = listOf(Schedule.Row(false, 18, 0))
        assertTrue(Schedule.firedBetween(rows, thursday, at(2026, 12, 24, 18, 1)))
        assertFalse(Schedule.firedBetween(rows, thursday, at(2026, 12, 24, 17, 59)))
        assertFalse(Schedule.firedBetween(emptyList(), thursday, at(2026, 12, 25, 0, 0)))
    }

    @Test
    fun dayLabelsAndDescribe() {
        assertEquals("Пн", Schedule.dayLabel(1))
        assertEquals("Вс", Schedule.dayLabel(7))
        assertEquals("Вс", Schedule.dayLabel(99))
        assertEquals("Пн", Schedule.dayLabel(0))
        val rows = listOf(Schedule.Row(false, 8, 0), Schedule.Row(true, 10, 30, 1))
        assertEquals("08:00; Пн 10:30", Schedule.describe(rows))
    }
}
