package org.rxsync.sync

import org.rxsync.data.Schedule

/**
 * Чистые правила синхронизации по расписанию: какие профили в ней участвуют, когда
 * ближайший запуск, какие профили пора запускать и с какого момента смотреть
 * сработавшие строки. Без Android — проверяются юнит-тестом на JVM.
 */
object ScheduleRules {

    /** Строки расписания профиля: своё ([own]) или общее приложения. */
    class ProfileSchedule(val own: Boolean, val rows: List<Schedule.Row>)

    /**
     * Участвует ли профиль в синхронизации по расписанию: у профиля включена галка,
     * профиль активен и либо у него своё расписание, либо включено общее. Связанный
     * профиль с галкой «После успешного выполнения связанной задачи» идёт сразу за
     * ведущим — это «Авто».
     */
    fun usesSchedule(
        active: Boolean,
        schedEnabled: Boolean,
        schedOwn: Boolean,
        globalOn: Boolean,
        linked: Boolean,
        runAfterLeader: Boolean
    ): Boolean {
        if (!active) return false
        if (linked && runAfterLeader) return true
        if (schedEnabled) return schedOwn || globalOn
        return false
    }

    /**
     * Ближайший запуск по расписанию (мс); 0 — запускать нечего. [profiles] — активные
     * профили с включённой галкой: общее расписание берётся, только если оно включено
     * и есть хотя бы один такой профиль без своего расписания; своё — у каждого.
     */
    fun nextTrigger(
        now: Long,
        globalOn: Boolean,
        globalRows: List<Schedule.Row>,
        profiles: List<ProfileSchedule>
    ): Long {
        if (profiles.isEmpty()) return 0L
        var best = 0L
        if (globalOn && profiles.any { !it.own }) {
            val t = Schedule.nextTime(globalRows, now)
            if (t > 0) best = t
        }
        for (p in profiles) {
            if (!p.own) continue
            val t = Schedule.nextTime(p.rows, now)
            if (t > 0 && (best == 0L || t < best)) best = t
        }
        return best
    }

    /** Пора ли запускать профиль: по своему расписанию ([ownRows]) или по общему ([globalDue]). */
    fun due(own: Boolean, ownRows: List<Schedule.Row>, globalDue: Boolean, from: Long, to: Long): Boolean =
        if (own) Schedule.firedBetween(ownRows, from, to) else globalDue

    /**
     * С какого момента смотреть сработавшие строки при срабатывании будильника: от
     * прошлого срабатывания, а если его не было (или время сбито) — последние 12 часов;
     * момент в будущем — последняя минута.
     */
    fun windowFrom(lastFire: Long, now: Long): Long {
        var from = if (lastFire > 0) lastFire else now - 12L * 3600L * 1000L
        if (from >= now) from = now - 60L * 1000L
        return from
    }
}
