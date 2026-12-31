package org.rxsync.sync

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Schedule

/** Правила расписания: участие профиля, ближайший запуск, сработавшие строки, окно будильника. */
class ScheduleRulesTest {

    private fun at(hour: Int, minute: Int, day: Int = 15): Long {
        val c = Calendar.getInstance()
        c.set(2026, Calendar.DECEMBER, day, hour, minute, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun daily(hour: Int, minute: Int = 0) = Schedule.Row(weekly = false, hour = hour, minute = minute)

    @Test
    fun usesScheduleInactiveNever() {
        assertFalse(ScheduleRules.usesSchedule(false, true, true, true, false, false))
        assertFalse(ScheduleRules.usesSchedule(false, true, false, true, true, true))
    }

    @Test
    fun usesScheduleLinkedRunsAfterLeader() {
        // Связанный с галкой «После успешного выполнения связанной задачи» идёт за ведущим.
        assertTrue(ScheduleRules.usesSchedule(true, false, false, false, linked = true, runAfterLeader = true))
        assertFalse(ScheduleRules.usesSchedule(true, false, false, true, linked = true, runAfterLeader = false))
    }

    @Test
    fun usesScheduleOwnOrGlobal() {
        assertTrue(ScheduleRules.usesSchedule(true, true, true, false, false, false))
        assertTrue(ScheduleRules.usesSchedule(true, true, true, true, false, false))
        assertTrue(ScheduleRules.usesSchedule(true, true, false, true, false, false))
        assertFalse(ScheduleRules.usesSchedule(true, true, false, false, false, false))
        assertFalse(ScheduleRules.usesSchedule(true, false, true, true, false, false))
    }

    @Test
    fun nextTriggerNothingToDo() {
        assertEquals(0L, ScheduleRules.nextTrigger(at(10, 0), true, listOf(daily(8)), emptyList()))
    }

    @Test
    fun nextTriggerOwnRowsOnly() {
        val now = at(10, 0)
        val own = listOf(ScheduleRules.ProfileSchedule(true, listOf(daily(8))))
        assertEquals(Schedule.nextTime(listOf(daily(8)), now), ScheduleRules.nextTrigger(now, true, listOf(daily(7)), own))
    }

    @Test
    fun nextTriggerGlobalWhenProfileUsesIt() {
        val now = at(6, 0)
        val profiles = listOf(ScheduleRules.ProfileSchedule(false, emptyList()))
        assertEquals(Schedule.nextTime(listOf(daily(7)), now), ScheduleRules.nextTrigger(now, true, listOf(daily(7)), profiles))
        // Общее расписание выключено — профилю без своего расписания запускаться нечего.
        assertEquals(0L, ScheduleRules.nextTrigger(now, false, listOf(daily(7)), profiles))
    }

    @Test
    fun nextTriggerEarliestOfGlobalAndOwn() {
        val now = at(5, 0)
        val profiles = listOf(
            ScheduleRules.ProfileSchedule(false, emptyList()),
            ScheduleRules.ProfileSchedule(true, listOf(daily(6)))
        )
        // Общее в 07:00, своё в 06:00 — берётся более раннее.
        assertEquals(Schedule.nextTime(listOf(daily(6)), now), ScheduleRules.nextTrigger(now, true, listOf(daily(7)), profiles))
        // Общее в 04:00 (уже прошло — завтра), своё в 06:00 сегодня — берётся своё.
        val now2 = at(5, 0)
        assertEquals(Schedule.nextTime(listOf(daily(6)), now2), ScheduleRules.nextTrigger(now2, true, listOf(daily(4)), profiles))
    }

    @Test
    fun nextTriggerGlobalIgnoredWithoutGlobalUsers() {
        val now = at(5, 0)
        val own = listOf(ScheduleRules.ProfileSchedule(true, listOf(daily(9))))
        assertEquals(Schedule.nextTime(listOf(daily(9)), now), ScheduleRules.nextTrigger(now, true, listOf(daily(6)), own))
    }

    @Test
    fun dueOwnOrGlobal() {
        val from = at(7, 0)
        val to = at(9, 0)
        assertTrue(ScheduleRules.due(true, listOf(daily(8)), globalDue = false, from = from, to = to))
        assertFalse(ScheduleRules.due(true, listOf(daily(10)), globalDue = true, from = from, to = to))
        assertTrue(ScheduleRules.due(false, emptyList(), globalDue = true, from = from, to = to))
        assertFalse(ScheduleRules.due(false, listOf(daily(8)), globalDue = false, from = from, to = to))
    }

    @Test
    fun windowFromLastFireOrTwelveHours() {
        val now = at(10, 0)
        val twelve = 12L * 3600L * 1000L
        assertEquals(now - twelve, ScheduleRules.windowFrom(0, now))
        assertEquals(at(9, 0), ScheduleRules.windowFrom(at(9, 0), now))
    }

    @Test
    fun windowFromFutureMomentIsLastMinute() {
        val now = at(10, 0)
        assertEquals(now - 60_000L, ScheduleRules.windowFrom(at(12, 0), now))
        assertEquals(now - 60_000L, ScheduleRules.windowFrom(now, now))
    }
}
