package org.rxsync.ui

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/**
 * Состояние главного экрана, переживающее пересоздание экрана (поворот, смена темы,
 * крупный системный шрифт): идущие из экрана профили, батч, режим правки порядка,
 * отложенные действия после запроса доступа к памяти и уже заданные вопросы.
 */
class MainState : ViewModel() {

    /** Профили, которые сейчас идут из этого экрана (для карточки и кнопки «Стоп»). */
    val running: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Последняя строка хода профилей, идущих из этого экрана: «Запуск…», ход синхронизации
     * или «Остановка…». Хранится здесь, чтобы карточка показала её и после пересоздания
     * экрана (смена темы, поворот), а не только «Запуск…».
     */
    val lines: MutableMap<String, String> = ConcurrentHashMap()

    /** Профиль и сторона, ожидающие доступа к памяти для обзора папок. */
    var pendingFolder: Pair<String, Boolean>? = null

    /** Профиль, ожидающий доступа к памяти для запуска. */
    var pendingStart: String? = null

    /** Батч, ожидающий доступа к памяти. */
    var pendingBatch = false

    /** Режим правки порядка карточек (⋮ → «Изменить порядок карточек»). */
    var editMode = false

    /** Порядок карточек на момент входа в правку — для «Отмена». */
    var orderBeforeEdit: List<String> = emptyList()

    /** Батч: профили запускаются по очереди в одном потоке. */
    var batchActive = false

    @Volatile
    var batchCancelled = false

    @Volatile
    var batchCurrentId: String? = null

    /** Спрашивали ли уже разрешение на уведомления в этом запуске экрана. */
    var notifPromptChecked = false

    /** Предлагали ли уже экран «Работа в фоне» в этом запуске экрана. */
    var bgPromptChecked = false

    /**
     * Видимый сейчас экран (null, пока экран пересоздаётся). Ссылка слабая: экран и так
     * живёт, пока он на виду, а в закрытый экран обновление не попадёт ([ui]).
     */
    @Volatile
    private var hostRef: WeakReference<MainActivity>? = null

    var host: MainActivity?
        get() = hostRef?.get()
        set(value) {
            hostRef = if (value == null) null else WeakReference(value)
        }

    /**
     * Обновление экрана из фоновой задачи: попадает в текущий экран, в том числе
     * в пересозданный после поворота. Область экрана отменяется в [MainActivity.onDestroy],
     * поэтому в закрытый экран обновление не попадёт.
     */
    fun ui(block: (MainActivity) -> Unit) {
        val h = host ?: return
        if (h.isDestroyed) return
        h.uiScope.launch { if (host === h) block(h) }
    }
}
