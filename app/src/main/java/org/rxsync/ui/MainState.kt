package org.rxsync.ui

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/** Состояние главного экрана при пересоздании: запуски, батч, порядок, отложенные действия. */
class MainState : ViewModel() {

    val running: MutableSet<String> = ConcurrentHashMap.newKeySet()

    val lines: MutableMap<String, String> = ConcurrentHashMap()

    var pendingFolder: Pair<String, Boolean>? = null

    var pendingStart: String? = null

    var pendingBatch = false

    var editMode = false

    var orderBeforeEdit: List<String> = emptyList()

    var batchActive = false

    @Volatile
    var batchCancelled = false

    @Volatile
    var batchCurrentId: String? = null

    var notifPromptChecked = false

    var bgPromptChecked = false

    @Volatile
    private var hostRef: WeakReference<MainActivity>? = null

    var host: MainActivity?
        get() = hostRef?.get()
        set(value) {
            hostRef = if (value == null) null else WeakReference(value)
        }

    /** Обновление экрана из фоновой задачи: попадает в текущий экран, в том числе в пересозданный
     * после поворота. */
    fun ui(block: (MainActivity) -> Unit) {
        val h = host ?: return
        if (h.isDestroyed) return
        h.uiScope.launch { if (host === h) block(h) }
    }
}
