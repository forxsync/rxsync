package org.rxsync.ui

import android.widget.Toast
import org.rxsync.app.R
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.util.Storage

/** Обзор папок с карточки профиля на главном экране: выбор начальной папки и окно обзора. */
internal object MainFolderUi {

    fun openFolder(a: MainActivity, profile: Profile, isSource: Boolean, startOverride: String?) {
        val local = sideLocal(profile.direction, isSource)
        if (local && !a.hasStorage()) {
            a.state.pendingFolder = profile.id to isSource
            a.requestStorage()
            return
        }
        val start = MainRules.folderStart(
            local = local, isSource = isSource, access = profile.access,
            sources = profile.sources, destination = profile.destination,
            localStart = Storage.startDir(a), startOverride = startOverride
        )
        showFolderDialog(a, profile, isSource, start)
    }

    fun showFolderDialog(a: MainActivity, profile: Profile, isSource: Boolean, start: String) {
        val local = sideLocal(profile.direction, isSource)
        if (!local && profile.host.isBlank()) {
            Toast.makeText(a, R.string.main_no_server, Toast.LENGTH_SHORT).show()
            return
        }
        val otherLocal = sideLocal(profile.direction, !isSource)
        val switchLabel = a.getString(
            when (MainRules.switchKind(profile.direction, otherLocal)) {
                MainRules.SwitchKind.OTHER_ITEM -> if (isSource) R.string.item_dest else R.string.item_source
                MainRules.SwitchKind.DEVICE -> R.string.main_switch_device
                MainRules.SwitchKind.SERVER -> R.string.main_switch_server
            }
        )
        val otherPath = MainRules.otherPath(isSource, profile.destination, profile.sources)
        val missing = a.getString(
            if (isSource) R.string.main_dest_first else R.string.main_source_first
        )
        val title = a.getString(
            when (MainRules.pickTitle(local, profile.direction, profile.access, profile.ftpSecure)) {
                MainRules.PickTitle.DEVICE -> R.string.main_pick_title
                MainRules.PickTitle.RSYNC -> R.string.main_pick_rsync
                MainRules.PickTitle.SFTP -> R.string.main_pick_sftp
                MainRules.PickTitle.SMB -> R.string.main_pick_smb
                MainRules.PickTitle.FTPS -> R.string.main_pick_ftps
                MainRules.PickTitle.FTP -> R.string.main_pick_ftp
            }
        )
        BrowserDialog.show(
            activity = a,
            id = "main:" + profile.id + ":" + (if (isSource) "s" else "d"),
            profile = profile,
            local = local,
            title = title,
            startPath = start,
            switchLabel = switchLabel,
            otherPath = otherPath,
            otherMissingMessage = missing,
            serverRoot = org.rxsync.data.SshPaths.normalize(profile.sshRoot),
            archiveView = true
        )
    }

    private fun sideLocal(direction: String, isSource: Boolean): Boolean =
        ProfileCards.sideLocal(direction, isSource)

    /** Профиль и сторона по идентификатору окна обзора папок с главного экрана. */
    fun mainBrowser(id: String): Pair<Profile, Boolean>? {
        val parts = id.split(":")
        if (parts.size != 3 || parts[0] != "main") return null
        val profile = ProfileStore.get(parts[1]) ?: return null
        return profile to (parts[2] == "s")
    }
}
