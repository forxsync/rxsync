package org.rxsync.ui

import android.content.Context
import android.view.View
import androidx.core.content.edit
import org.rxsync.app.R
import org.rxsync.data.Diag
import org.rxsync.data.SshPaths
import org.rxsync.sync.RestoreSessions
import org.rxsync.util.Storage
import java.io.File

/** Восстановление: шаг 3 — папка назначения (на устройстве или на сервере). */

    internal fun RestoreActivity.destPrefs() = getSharedPreferences("rxsync_restore", Context.MODE_PRIVATE)

    /** Папка восстановления: прошлая выбранная (если ещё доступна), иначе умолчание. Умолчание —
     * /Download/Rxsync на устройстве; без доступа к общей памяти — своя папка. */
    internal fun RestoreActivity.loadDest() {
        val p = destPrefs()
        val root = Storage.publicRoot(this)
        val defDir = if (Storage.hasAccess(this) && root.isNotEmpty()) File(root, "Download/Rxsync")
        else Storage.appDir(this)
        state.destDeviceDir = defDir
        state.destLocal = true
        val savedSide = p.getString("dest_side_${profile.id}", null)
        val savedLocal = p.getString("dest_device_${profile.id}", null)
        val savedRemote = p.getString("dest_server_${profile.id}", null)
        if (hasServer && savedSide == "server" && !savedRemote.isNullOrBlank()) {
            state.destLocal = false
            state.destServerPath = savedRemote
            return
        }
        if (savedSide == "device" && !savedLocal.isNullOrBlank()) {
            val ok = try {
                val f = File(savedLocal)
                f.isDirectory && f.canRead()
            } catch (e: Exception) {
                false
            }
            if (ok) state.destDeviceDir = File(savedLocal)
        }
    }

    /** Запоминает выбранную папку (устройство или сервер) для следующего раза. */
    internal fun RestoreActivity.saveDest() {
        try {
            destPrefs().edit {
                putString("dest_side_${profile.id}", if (state.destLocal) "device" else "server")
                state.destDeviceDir?.let { putString("dest_device_${profile.id}", it.absolutePath) }
                state.destServerPath?.let { putString("dest_server_${profile.id}", it) }
            }
        } catch (e: Exception) {
            Diag.warn("RestoreActivity", e)
        }
    }

    internal fun RestoreActivity.refreshDest() {
        binding.restoreDest.text = RestoreRules.destLabel(
            destLocal = state.destLocal,
            devicePath = state.destDeviceDir?.absolutePath,
            serverPath = state.destServerPath,
            notSelected = getString(R.string.restore_not_selected),
            serverColon = getString(R.string.restore_server_colon),
            noServerFolder = getString(R.string.restore_no_server_folder)
        )
    }

    internal fun RestoreActivity.updateStart() {
        val f = state.selected
        val open = f != null && f.manifest != null && f.dataKey != null
        binding.restoreStart.isEnabled = RestoreRules.startEnabled(
            running = state.running,
            opened = open,
            keyPrompt = state.keyPrompt,
            destReady = RestoreRules.destReady(state.destLocal, state.destServerPath)
        )
        // «Просмотреть содержимое» — только у открытого архива и пока не идёт восстановление.
        binding.restoreBrowse.visibility = if (open && !state.running) View.VISIBLE else View.GONE
    }

    internal fun RestoreActivity.hasStorage(): Boolean = Storage.hasAccess(this)

    /** Доступ к папкам в общей памяти; false — показан запрос (или окно перехода в настройки),
     * продолжим в onRequestPermissionsResult или onResume. */
    internal fun RestoreActivity.ensureStorage(what: Int): Boolean {
        if (hasStorage()) return true
        state.pendingPick = what
        if (Storage.needsAllFiles()) {
            StoragePrompt.show(this, RestoreActivity.CONFIRM_STORAGE)
        } else {
            Storage.requestLegacy(this, RestoreActivity.REQ_STORAGE)
        }
        return false
    }

    /** Продолжение отложенного выбора папки после того, как доступ получен. */
    internal fun RestoreActivity.continuePick(what: Int) {
        val extra = state.pendingExtraDir
        state.pendingExtraDir = null
        if (extra != null) {
            scanFolder(true, extra)
            return
        }
        if (what == RestoreState.PICK_DEST) openDestLocal(state.destDeviceDir?.absolutePath)
        else if (what == RestoreState.PICK_SOURCE) openSourceLocal(sourceStartLocal())
    }

    internal fun RestoreActivity.pickDest() {
        if (state.destLocal) openDestLocal(state.destDeviceDir?.absolutePath) else openDestServer(state.destServerPath ?: "/")
    }

    internal fun RestoreActivity.openDestLocal(start: String?) {
        if (!ensureStorage(RestoreState.PICK_DEST)) return
        val st = start?.ifBlank { null } ?: Storage.startDir(this)
        state.browserDestLocal = true
        BrowserDialog.show(
            activity = this,
            id = RestoreActivity.ID_BROWSER_DEST,
            profile = profile,
            local = true,
            title = getString(R.string.restore_dest_title),
            startPath = st,
            switchLabel = if (hasServer) getString(R.string.main_switch_server) else null,
            otherPath = if (hasServer) (state.destServerPath?.ifBlank { null } ?: "/") else null,
            otherMissingMessage = ""
        )
    }

    internal fun RestoreActivity.openDestServer(start: String) {
        if (!hasServer) return
        state.browserDestLocal = false
        BrowserDialog.show(
            activity = this,
            id = RestoreActivity.ID_BROWSER_DEST,
            profile = profile,
            local = false,
            title = getString(R.string.restore_dest_title_server),
            startPath = start.ifBlank { "/" },
            switchLabel = getString(R.string.main_switch_device),
            otherPath = state.destDeviceDir?.absolutePath ?: Storage.startDir(this),
            otherMissingMessage = "",
            serverRoot = SshPaths.normalize(profile.sshRoot)
        )
    }
