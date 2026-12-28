package org.rxsync.data

/**
 * Правила переключения экранов редактора профиля (направление и сеть): какие настройки
 * показывает новый экран и какие экраны ещё хранят настройки. Только логика, без
 * Android-зависимостей, — проверяется юнит-тестами.
 */
object ProfileSlots {

    /** Сеть слота; у экрана «Только на устройстве» сети нет — возвращается его же ключ. */
    fun network(key: String): String =
        if (key == Profile.SLOT_LOCAL) Profile.SLOT_LOCAL else key.substringAfter('/', Network.LAN)

    /**
     * Настройки, которые надо показать на новом экране [newKey] при переходе со старого
     * [oldKey] (значения формы старого экрана — [old]):
     * - уже сохранённые (в этой сессии или в профиле) — [saved];
     * - «Только на устройстве» без сохранённых — умолчания;
     * - другой экран той же сети — подключение старого экрана (хост, порты, логины),
     *   но пути пустые: у каждого экрана свои;
     * - экран другой сети — умолчания для его направления и сети.
     */
    fun targetFor(newKey: String, oldKey: String, old: ProfileSlot, saved: ProfileSlot?): ProfileSlot = when {
        saved != null -> saved
        newKey == Profile.SLOT_LOCAL -> ProfileSlot()
        oldKey != Profile.SLOT_LOCAL && network(oldKey) == network(newKey) ->
            old.copy(sources = emptyList(), destination = "")
        else -> Profile.defaultSlot(newKey.substringBefore('/'), newKey.substringAfter('/', Network.LAN))
    }

    /**
     * Экраны, кроме текущего [currentKey], у которых есть настройки: сохранённые в профиле
     * ([saved]), открытые в этой сессии ([session]) или изменённые в ней ([touched]).
     */
    fun inactiveKeys(
        currentKey: String,
        saved: Set<String>,
        session: Set<String>,
        touched: Set<String>
    ): List<String> {
        val keys = LinkedHashSet<String>()
        keys.addAll(saved)
        keys.addAll(session)
        keys.addAll(touched)
        keys.remove(currentKey)
        return keys.sorted()
    }
}
