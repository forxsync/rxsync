package org.rxsync.sync

/**
 * Очередь профилей фоновой службы и её состояние: что запускать и когда останавливать
 * службу. Добавление в очередь, проверка пустоты и снятие отметки о работе идут под
 * одной блокировкой, чтобы профиль, добавленный в момент остановки, не терялся.
 * Без Android — проверяется юнит-тестом на JVM.
 */
class SyncQueue {

    private val ids = ArrayDeque<String>()

    /** Идёт ли работа очереди (работник запущен). */
    @Volatile
    var working: Boolean = false
        private set

    /** Номер последнего запуска службы: stopSelf с ним не остановит службу, если пришёл новый. */
    @Volatile
    var lastStartId: Int = 0
        private set

    /** Новый запуск службы: добавить [ids] и вернуть true, если надо запускать работника. */
    @Synchronized
    fun start(ids: List<String>, startId: Int): Boolean {
        lastStartId = startId
        this.ids.addAll(ids)
        if (!working && this.ids.isNotEmpty()) {
            working = true
            return true
        }
        return false
    }

    /** Служба не смогла уйти в фон: работу не начинаем, отметку о работе снимаем. */
    @Synchronized
    fun clearWorking() {
        working = false
    }

    /** Следующий профиль из очереди; null — очередь пуста. */
    @Synchronized
    fun poll(): String? = ids.removeFirstOrNull()

    /** Добавить профиль в конец очереди (ведомый пары после ведущего). */
    @Synchronized
    fun add(id: String) {
        ids.add(id)
    }

    /**
     * Очередь пуста: снять отметку о работе и вернуть номер последнего запуска для
     * stopSelf; null — в очереди ещё есть профили, работник продолжает.
     */
    @Synchronized
    fun finishIfEmpty(): Int? {
        if (ids.isNotEmpty()) return null
        working = false
        return lastStartId
    }

    /** Есть ли профили в очереди. */
    @Synchronized
    fun isEmpty(): Boolean = ids.isEmpty()

    /** Очистить очередь (предел времени службы). */
    @Synchronized
    fun clear() {
        ids.clear()
    }
}
