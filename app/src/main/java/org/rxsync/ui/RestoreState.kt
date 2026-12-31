package org.rxsync.ui

import androidx.lifecycle.ViewModel
import java.io.File
import java.lang.ref.WeakReference
import org.rxsync.crypto.TransitCrypto
import org.rxsync.sync.FoundArchive

/** Состояние экрана восстановления, переживающее пересоздание экрана: найденные архивы и выбранный
 * из них, папка назначения, ход поиска и восстановления, журнал. */
class RestoreState : ViewModel() {

    val found = ArrayList<FoundArchive>()

    val autoFound = ArrayList<FoundArchive>()
    var selected: FoundArchive? = null

    var destLocal = true
    var destDeviceDir: File? = null
    var destServerPath: String? = null

    var pendingPick = PICK_NONE

    var pendingExtraDir: String? = null

    var sourceFolder: String? = null
    var sourceLocal = true

    var keyPrompt = false

    var scanning = false
    var running = false
    var scanSeq = 0
    val logText = StringBuilder()

    var spinFrame = 0
    var progressPercent = 0
    var progressText = ""

    var progressName = ""

    var progressDownload = -1
    var progressDecrypt = 0
    var progressShown = false

    var sessions: org.rxsync.sync.RestoreSessions? = null

    @Volatile
    private var hostRef: WeakReference<RestoreActivity>? = null

    var host: RestoreActivity?
        get() = hostRef?.get()
        set(value) {
            hostRef = if (value == null) null else WeakReference(value)
        }

    var stopping = false

    var finishStatus: String? = null

    var finishToast = false

    var browserSourceLocal = true

    var browserDestLocal = true

    override fun onCleared() {
        wipe(found)
        wipe(autoFound)
        selected = null
    }

    fun wipe(list: MutableList<FoundArchive>) {
        for (f in list) {
            f.dataKey?.let { TransitCrypto.wipe(it) }
            f.dataKey = null
            f.manifest = null
        }
    }

    companion object {
        const val PICK_NONE = 0
        const val PICK_DEST = 1
        const val PICK_SOURCE = 2
    }
}
