package org.rxsync.ui

import androidx.lifecycle.ViewModel
import java.lang.ref.WeakReference
import org.rxsync.crypto.TransitCrypto
import org.rxsync.sync.ArchiveNode
import org.rxsync.sync.FoundArchive
import org.rxsync.sync.RestoreSessions

/** Состояние окна «Просмотр архива», переживающее пересоздание экрана: открытый архив и дерево,
 * текущая папка, поиск, отметки, ход выборочного восстановления. */
class ArchiveViewState : ViewModel() {

    var found: FoundArchive? = null
    var tree: ArchiveNode? = null

    var path = ""
    var query = ""
    val selected = HashSet<String>()
    var picking = false

    var loading = true
    var seq = 0

    var running = false
    var stopping = false
    var status = ""
    var progressPercent = 0
    var progressText = ""
    var progressName = ""
    var finishStatus: String? = null
    var finishToast = false

    /** Ожидание доступа к памяти: 1 — обзор папки устройства для восстановления. */
    var pendingPick = 0

    /** Сторона, которую сейчас показывает обзор папки назначения: true — устройство. */
    var browserDestLocal = true

    var sessions: RestoreSessions? = null

    @Volatile
    private var hostRef: WeakReference<ArchiveViewActivity>? = null

    var host: ArchiveViewActivity?
        get() = hostRef?.get()
        set(value) {
            hostRef = if (value == null) null else WeakReference(value)
        }

    override fun onCleared() {
        found?.dataKey?.let { TransitCrypto.wipe(it) }
        found = null
        tree = null
    }

    companion object {
        const val PICK_NONE = 0
        const val PICK_DEVICE = 1
    }
}
