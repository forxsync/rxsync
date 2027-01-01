package org.rxsync.ui

import android.content.Context
import android.widget.Toast
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import org.rxsync.app.R
import org.rxsync.data.Diag
import org.rxsync.data.SshPaths
import org.rxsync.sync.RestoreRunner
import org.rxsync.util.Storage
import org.rxsync.util.appScope

/** Окно просмотра архива: выбор папки назначения и выборочное восстановление отмеченных файлов. */

internal fun ArchiveViewActivity.destPrefs() = getSharedPreferences("rxsync_restore", Context.MODE_PRIVATE)

internal fun ArchiveViewActivity.savedDevice(): String? =
    destPrefs().getString("dest_device_${profile.id}", null)?.takeIf { path ->
        try {
            File(path).isDirectory
        } catch (e: Exception) {
            false
        }
    }

internal fun ArchiveViewActivity.savedServer(): String? =
    destPrefs().getString("dest_server_${profile.id}", null)?.takeIf { it.isNotBlank() }

/** Умолчание папки на устройстве — /Download/Rxsync, без доступа к общей памяти — своя папка. */
internal fun ArchiveViewActivity.defaultDevice(): String {
    val root = Storage.publicRoot(this)
    return if (Storage.hasAccess(this) && root.isNotEmpty()) File(root, "Download/Rxsync").absolutePath
    else Storage.appDir(this).absolutePath
}

internal fun ArchiveViewActivity.saveDest(local: Boolean, path: String) {
    try {
        destPrefs().edit {
            putString("dest_side_${profile.id}", if (local) "device" else "server")
            if (local) putString("dest_device_${profile.id}", path)
            else putString("dest_server_${profile.id}", path)
        }
    } catch (e: Exception) {
        Diag.warn("ArchiveViewActivity", e)
    }
}

/** Доступ к папкам общей памяти; false — показан запрос, продолжим в onResume или по ответу. */
internal fun ArchiveViewActivity.ensureStorage(what: Int): Boolean {
    if (Storage.hasAccess(this)) return true
    state.pendingPick = what
    if (Storage.needsAllFiles()) StoragePrompt.show(this, ArchiveViewActivity.CONFIRM_STORAGE)
    else Storage.requestLegacy(this, ArchiveViewActivity.REQ_STORAGE)
    return false
}

internal fun ArchiveViewActivity.hasStorage(): Boolean = Storage.hasAccess(this)

private fun ArchiveViewActivity.needSelection(): Boolean {
    if (state.selected.isEmpty()) {
        Toast.makeText(this, getString(R.string.archive_restore_none), Toast.LENGTH_SHORT).show()
        return false
    }
    return true
}

internal fun ArchiveViewActivity.askDevice() {
    if (state.running || !opened() || !needSelection()) return
    if (!ensureStorage(ArchiveViewState.PICK_DEVICE)) return
    openDest(true, savedDevice() ?: defaultDevice())
}

internal fun ArchiveViewActivity.askServer() {
    if (state.running || !opened() || !canServer || !needSelection()) return
    openDest(false, savedServer() ?: "/")
}

internal fun ArchiveViewActivity.openDest(local: Boolean, path: String) {
    state.browserDestLocal = local
    if (local) {
        BrowserDialog.show(
            activity = this,
            id = ArchiveViewActivity.ID_BROWSER_DEST,
            profile = profile,
            local = true,
            title = getString(R.string.restore_dest_title),
            startPath = path,
            switchLabel = if (canServer) getString(R.string.main_switch_server) else null,
            otherPath = if (canServer) (savedServer() ?: "/") else null,
            otherMissingMessage = ""
        )
    } else {
        BrowserDialog.show(
            activity = this,
            id = ArchiveViewActivity.ID_BROWSER_DEST,
            profile = profile,
            local = false,
            title = getString(R.string.restore_dest_title_server),
            startPath = path.ifBlank { "/" },
            switchLabel = getString(R.string.main_switch_device),
            otherPath = savedDevice() ?: defaultDevice(),
            otherMissingMessage = "",
            serverRoot = SshPaths.normalize(profile.sshRoot)
        )
    }
}

/** Восстановление отмеченных файлов в выбранную папку на устройстве или на сервере профиля. */
internal fun ArchiveViewActivity.startRestore(destLocal: Boolean, destPath: String?, destDir: File?) {
    val f = state.found ?: return
    val m = f.manifest ?: return
    val key = f.dataKey ?: return
    if (state.running) return
    val only = entries().filter { it.path in state.selected }
    if (only.isEmpty()) {
        Toast.makeText(this, getString(R.string.archive_restore_none), Toast.LENGTH_SHORT).show()
        return
    }
    val st = state
    // После «Остановить» сессии остаются с отметкой остановки — снимаем её.
    sessions.resetCancel()
    st.running = true
    st.stopping = false
    st.finishStatus = null
    st.finishToast = false
    st.progressPercent = 0
    st.progressText = getString(R.string.archive_running)
    st.progressName = ""
    renderAll()
    val skip = binding.archiveSkip.isChecked
    val archiveDir = f.archiveDir
    val srcLocal = f.local
    val logFile = File(filesDir, "restore_${if (noProfile) RestoreActivity.ANON_ID else profile.id}.txt")
    val prompt = HostKeyPromptUi.create()
    val listener = object : RestoreRunner.Listener {
        override fun onProgress(p: RestoreRunner.Progress) {
            st.progressPercent = p.percent
            st.progressText = p.text
            st.progressName = p.name
            st.host?.let { h -> h.uiScope.launch { if (st.running) h.renderProgress() } }
        }
    }
    val act = this
    appScope.launch {
        var res: RestoreRunner.Result? = null
        var err: String? = null
        try {
            val w = BufferedWriter(OutputStreamWriter(FileOutputStream(logFile, false), "UTF-8"))
            try {
                val log = { line: String ->
                    try {
                        w.write(line)
                        w.write("\n")
                        w.flush()
                    } catch (e: Exception) {
                        Diag.warn("ArchiveViewActivity", e)
                    }
                }
                log(getString(R.string.restore_log_archive, archiveDir))
                log(
                    if (destLocal) getString(R.string.restore_log_dest_local, destDir?.absolutePath ?: "")
                    else getString(R.string.restore_log_dest_server, destPath ?: "")
                )
                val src = sessions.forSide(srcLocal, prompt, log)
                val up = if (destLocal) null else sessions.forSide(false, prompt, log)
                res = RestoreRunner.restore(
                    act, src, archiveDir, m, key,
                    destLocal, destDir, destPath, up, skip, listener, log, only
                )
            } finally {
                try {
                    w.close()
                } catch (e: Exception) {
                    Diag.warn("ArchiveViewActivity", e)
                }
            }
        } catch (e: Exception) {
            err = e.message ?: e.javaClass.simpleName
        }
        val r = res
        val ee = err
        withContext(Dispatchers.Main) {
            finishRestore(ee, r, destLocal, destDir, destPath)
        }
    }
}

internal fun ArchiveViewActivity.finishRestore(
    err: String?,
    r: RestoreRunner.Result?,
    destLocal: Boolean,
    destDir: File?,
    destPath: String?
) {
    val st = state
    st.running = false
    st.stopping = false
    // После работы режим отметок выключается: в строке состояния виден итог.
    st.picking = false
    st.finishStatus = doneStatus(err, r, destLocal, destDir, destPath)
    st.finishToast = err == null && r != null && !r.stopped
    // Экран мог быть пересоздан во время восстановления: итог покажет видимый экран.
    if (st.host !== this) return
    renderAll()
    if (st.finishToast) {
        st.finishToast = false
        Toast.makeText(this, getString(R.string.restore_done_toast), Toast.LENGTH_SHORT).show()
    }
}

internal fun ArchiveViewActivity.doneStatus(
    err: String?,
    r: RestoreRunner.Result?,
    destLocal: Boolean,
    destDir: File?,
    destPath: String?
): String {
    if (err != null) return getString(R.string.restore_error, err)
    val res = r ?: return ""
    val parts = ArrayList<String>()
    if (destLocal) {
        parts.add(getString(R.string.restore_done_local, Fmt.files(this, res.restored), Fmt.bytes(this, res.bytes)))
        if (res.skipped > 0) parts.add(getString(R.string.restore_done_skipped, res.skipped))
    } else {
        parts.add(getString(R.string.restore_done_server, Fmt.files(this, res.restored), Fmt.bytes(this, res.bytes)))
        if (!res.stopped) parts.add(getString(R.string.restore_done_sent, res.sent))
    }
    if (res.missing > 0) parts.add(getString(R.string.restore_done_missing, res.missing))
    if (res.failed > 0) parts.add(getString(R.string.restore_done_failed, res.failed))
    if (res.stopped) parts.add(getString(R.string.restore_done_stopped))
    val text = parts.joinToString(", ") + "."
    val where = if (destLocal) {
        getString(R.string.restore_done_where_local, destDir?.absolutePath ?: "")
    } else {
        getString(R.string.restore_done_where_server, destPath ?: "")
    }
    return getString(R.string.restore_status_two_lines, text, where)
}

internal fun ArchiveViewActivity.confirmStopRestore() {
    if (isFinishing || isDestroyed) return
    ConfirmDialog.show(
        this,
        ArchiveViewActivity.CONFIRM_STOP_RESTORE,
        title = getString(R.string.restore_stop_confirm_title),
        message = getString(R.string.restore_stop_confirm_text),
        positive = getString(R.string.restore_stop),
        negative = getString(R.string.restore_stop_confirm_keep)
    )
}

internal fun ArchiveViewActivity.stopRestore() {
    if (!state.running) return
    state.stopping = true
    sessions.cancelAll()
    state.progressText = getString(R.string.restore_stopping)
    renderAll()
}
