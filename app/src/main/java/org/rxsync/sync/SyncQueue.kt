package org.rxsync.sync

/** Очередь профилей фоновой службы и её состояние: что запускать и когда останавливать службу. */
class SyncQueue {

    private val ids = ArrayDeque<String>()

    /** Профили, пришедшие внешним запуском: для них действует свой порядок предохранителя. */
    private val external = HashSet<String>()

    @Volatile
    var working: Boolean = false
        private set

    @Volatile
    var lastStartId: Int = 0
        private set

    /** Новый запуск службы: добавить [ids] и вернуть true, если надо запускать работника.
     * [external] — профили запущены внешним запросом (широковещательный Intent). */
    @Synchronized
    fun start(ids: List<String>, startId: Int, external: Boolean = false): Boolean {
        lastStartId = startId
        this.ids.addAll(ids)
        if (external) this.external.addAll(ids)
        if (!working && this.ids.isNotEmpty()) {
            working = true
            return true
        }
        return false
    }

    @Synchronized
    fun clearWorking() {
        working = false
    }

    @Synchronized
    fun poll(): String? = ids.removeFirstOrNull()

    /** Признак внешнего запуска профиля [id]; снимается при первом обращении. */
    @Synchronized
    fun takeExternal(id: String): Boolean = external.remove(id)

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
        external.clear()
    }
}
