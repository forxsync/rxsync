package org.rxsync.sync

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Ход фоновых запусков (по расписанию, службой) — чтобы карточка профиля на главном
 * экране показывала его так же, как ручной запуск. Состояние живёт только в памяти
 * процесса: пока экран не на виду, слушателей нет, и никакой работы не происходит.
 */
object RunBus {

    /** Ход профиля изменился: [line] — строка для карточки, null — запуск закончился. */
    interface Listener {
        fun onRunProgress(profileId: String, line: String?)
    }

    private val lines = ConcurrentHashMap<String, String>()
    private val lastNotify = ConcurrentHashMap<String, Long>()
    private val listeners = CopyOnWriteArraySet<Listener>()

    /** Строки хода всех идущих фоновых запусков — для показа после возврата на экран. */
    fun snapshot(): Map<String, String> = HashMap(lines)

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    /** Новая строка хода профиля. Слушателей дёргаем не чаще, чем раз в [NOTIFY_GAP_MS]. */
    fun update(profileId: String, line: String) {
        lines[profileId] = line
        val now = SystemClock.elapsedRealtime()
        val prev = lastNotify[profileId]
        if (prev != null && now - prev < NOTIFY_GAP_MS) return
        lastNotify[profileId] = now
        for (listener in listeners) listener.onRunProgress(profileId, line)
    }

    /** Запуск профиля закончился (в том числе с ошибкой или остановкой). */
    fun clear(profileId: String) {
        val had = lines.remove(profileId) != null
        lastNotify.remove(profileId)
        if (!had) return
        for (listener in listeners) listener.onRunProgress(profileId, null)
    }

    /** Карточка перерисовывается на каждую строку — чаще четырёх раз в секунду не нужно. */
    private const val NOTIFY_GAP_MS = 250L
}
