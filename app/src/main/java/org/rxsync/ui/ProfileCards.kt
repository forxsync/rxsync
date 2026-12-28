package org.rxsync.ui

import org.rxsync.data.Direction
import org.rxsync.data.Profile

/**
 * Чистые правила карточек профилей и списка на главном экране: стороны папок,
 * состав батча, номер нового профиля, вид плашки итога. Без Android —
 * проверяются юнит-тестом на JVM.
 */
object ProfileCards {

    /** День в миллисекундах и порог «давно не запускался» — неделя. */
    const val DAY_MS = 24L * 60 * 60 * 1000
    const val OUTDATED_MS = 7L * DAY_MS

    /** Сторона папки на устройстве: «Только на устройстве» — обе, «С сервера» — назначение, иначе источник. */
    fun sideLocal(direction: String, isSource: Boolean): Boolean = when (direction) {
        Direction.LOCAL -> true
        Direction.FROM_SERVER -> !isSource
        else -> isSource
    }

    /**
     * Профили для батча: активные, прошедшие проверку [valid] и не связанные —
     * связанный профиль идёт в батче вместе с ведущим, а не отдельно.
     */
    fun batchItems(profiles: List<Profile>, valid: (Profile) -> Boolean): List<Profile> =
        profiles.filter { it.active && it.linkLeaderId.isEmpty() && valid(it) }

    /**
     * Первый свободный номер имени профиля: имя с номером [nameOf] уже занято —
     * берётся следующий. После удаления профилей имена не повторяются.
     */
    fun nextFreeNumber(used: Set<String>, nameOf: (Int) -> String): Int {
        var n = 1
        while (used.contains(nameOf(n))) n++
        return n
    }

    /** Вид плашки итога на карточке; текст по нему подбирает экран. */
    enum class Plate { NEVER, STOPPED, ERROR, OUTDATED, OK }

    /**
     * Вид плашки: ещё не запускался; остановлен; ошибка; успешно, но давно (> недели);
     * просто успешно. Время [now] — для проверки «давно».
     */
    fun plateKind(p: Profile, now: Long): Plate = when {
        p.lastRun == 0L && p.lastStatus.isEmpty() -> Plate.NEVER
        p.lastStopped -> Plate.STOPPED
        !p.lastOk -> Plate.ERROR
        p.lastOkRun > 0 && now - p.lastOkRun > OUTDATED_MS -> Plate.OUTDATED
        else -> Plate.OK
    }

    /** Сколько полных дней прошло с последнего успешного запуска. */
    fun outdatedDays(p: Profile, now: Long): Int =
        ((now - p.lastOkRun) / DAY_MS).toInt()
}
