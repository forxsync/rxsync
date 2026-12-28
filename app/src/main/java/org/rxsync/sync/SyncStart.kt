package org.rxsync.sync

/**
 * Решение о запуске фоновой службы по расписанию и о повторе: без Android, чтобы его
 * можно было проверить юнит-тестом на JVM.
 */
object SyncStart {

    /** Чем кончилась попытка запустить службу. */
    enum class Result { STARTED, EMPTY, BLOCKED, FAILED }

    /** Почему система не дала запустить службу. */
    enum class Reason { BACKGROUND_NOT_ALLOWED, OTHER }

    /** Задержка перед повтором, если система не разрешила фоновую службу. */
    const val RETRY_DELAY_MS = 15L * 60L * 1000L

    /** Сколько раз подряд повторять попытку, прежде чем ждать следующего расписания. */
    const val MAX_ATTEMPTS = 3

    /**
     * Причина отказа запуска: система не разрешила запуск фоновой службы из фона
     * (Android 12+), в том числе когда исключение обёрнуто в другое.
     */
    fun reasonOf(e: Throwable): Reason {
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur.javaClass.simpleName == "ForegroundServiceStartNotAllowedException") {
                return Reason.BACKGROUND_NOT_ALLOWED
            }
            cur = cur.cause
            depth++
        }
        return Reason.OTHER
    }

    /** Ставить ли ещё один повтор: [attempts] — сколько повторов уже сделано. */
    fun shouldRetry(attempts: Int): Boolean = attempts in 0 until MAX_ATTEMPTS
}
