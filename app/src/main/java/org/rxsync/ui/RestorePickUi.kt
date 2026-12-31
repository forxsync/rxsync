package org.rxsync.ui

import org.rxsync.app.R
import org.rxsync.data.Direction
import org.rxsync.data.SshPaths

/** Восстановление: шаг 2 — откуда взять архив вручную (папка на устройстве или на сервере). */

// ---------- шаг 2: откуда взять архив вручную ----------

internal fun RestoreActivity.pickSource() {
    if (archiveSideLocal()) openSourceLocal(sourceStartLocal())
    else if (hasServer) openSourceServer(sourceStartServer())
    else openSourceLocal(sourceStartLocal())
}

/** Обзор на устройстве: всегда с назначения профиля (если оно на устройстве) или с корня памяти. */
internal fun RestoreActivity.openSourceLocal(start: String) {
    if (!ensureStorage(RestoreState.PICK_SOURCE)) return
    state.browserSourceLocal = true
    BrowserDialog.show(
        activity = this,
        id = RestoreActivity.ID_BROWSER_SOURCE,
        profile = profile,
        local = true,
        title = getString(R.string.restore_source_title),
        startPath = start,
        switchLabel = if (hasServer) getString(R.string.main_switch_server) else null,
        otherPath = if (hasServer) sourceStartServer() else null,
        otherMissingMessage = ""
    )
}

/** Обзор на сервере: всегда с назначения профиля (если оно на сервере). */
internal fun RestoreActivity.openSourceServer(start: String) {
    if (!hasServer) return
    state.browserSourceLocal = false
    BrowserDialog.show(
        activity = this,
        id = RestoreActivity.ID_BROWSER_SOURCE,
        profile = profile,
        local = false,
        title = getString(R.string.restore_source_title_server),
        startPath = start.ifBlank { "/" },
        switchLabel = getString(R.string.main_switch_device),
        otherPath = sourceStartLocal(),
        otherMissingMessage = "",
        serverRoot = SshPaths.normalize(profile.sshRoot)
    )
}
