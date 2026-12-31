package org.rxsync.sync

/** Очередь профилей фоновой службы и её состояние: что запускать и когда останавливать службу. */
class SyncQueue {

    private val ids = ArrayDeque<String>()

    @Volatile
    var working: Boolean = false
        private set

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

    @Synchronized
    fun poll(): String? = ids.removeFirstOrNull()

    /** Добавить профиль в конец очереди (ведомый пары после ведущего). */
    @Synchronized
    fun add(id: String) {
        ids.add(id)
    }

    /** Очередь пуста: снять отметку о работе и вернуть номер последнего запуска для stopSelf; null
     * — в очереди ещё есть профили, работник продолжает. */
    @Synchronized
    fun finishIfEmpty(): Int? {
        if (ids.isNotEmpty()) return null
        working = false
        return lastStartId
    }

    @Synchronized
    fun isEmpty(): Boolean = ids.isEmpty()

    @Synchronized
    fun clear() {
        ids.clear()
    }
}
