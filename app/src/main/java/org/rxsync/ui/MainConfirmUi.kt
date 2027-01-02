package org.rxsync.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.core.app.ActivityCompat
import org.rxsync.app.R
import org.rxsync.data.Links
import org.rxsync.data.ProfileStore

/** Главный экран: пункты главного меню и ответы окон сообщений и подтверждений. */

internal fun MainActivity.showMainMenu() {
    val items = mainMenuRes().map { getString(it) }
    ListDialog.show(this, MainActivity.CONFIRM_MAIN_MENU, items = items)
}

internal fun MainActivity.mainMenuRes(): List<Int> = MainRules.mainMenu(ProfileStore.all().size).map {
    when (it) {
        MainRules.Menu.REORDER -> R.string.main_menu_reorder
        MainRules.Menu.SETTINGS -> R.string.main_menu_settings
        MainRules.Menu.ABOUT -> R.string.main_menu_about
    }
}

internal fun MainActivity.onMainMenu(which: Int) {
    val id = mainMenuRes().getOrNull(which) ?: return
    if (id == R.string.main_menu_reorder) enterEditMode()
    else if (id == R.string.main_menu_settings) startActivity(Intent(this, SettingsActivity::class.java))
    else startActivity(Intent(this, AboutActivity::class.java))
}

internal fun MainActivity.onConfirm(id: String, action: String, extra: String?) {
    // Окна со списками: выбран пункт меню или один из вариантов.
    if (action == ConfirmDialog.ACTION_SELECT) {
        val which = extra?.toIntOrNull() ?: return
        when {
            id == MainActivity.CONFIRM_MAIN_MENU -> onMainMenu(which)
            id.startsWith(MainProfileMenu.CONFIRM_PROFILE_MENU) ->
                profileMenu.onMenu(id.removePrefix(MainProfileMenu.CONFIRM_PROFILE_MENU), which)
            id.startsWith(MainProfileMenu.CONFIRM_CLONE) -> {
                val p = ProfileStore.get(id.removePrefix(MainProfileMenu.CONFIRM_CLONE)) ?: return
                profileMenu.doClone(p, Links.followerOf(p.id), which == 0)
            }
        }
        return
    }
    when (id) {
        MainActivity.CONFIRM_STORAGE -> {
            if (action == ConfirmDialog.ACTION_POSITIVE) {
                StoragePrompt.openAllFiles(this)
            } else {
                clearPendingStorage(R.string.main_no_storage)
            }
        }
        MainActivity.CONFIRM_NOTIF_PERM -> {
            if (action == ConfirmDialog.ACTION_POSITIVE) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        MainActivity.REQ_NOTIFICATIONS
                    )
                }
                maybePromptBackground()
            } else if (action == ConfirmDialog.ACTION_NEGATIVE) {
                maybePromptBackground()
            }
        }
        MainActivity.CONFIRM_BACKGROUND -> {
            if (action == ConfirmDialog.ACTION_POSITIVE) BackgroundWork.openAllowScreen(this)
        }
        MainProfileMenu.CONFIRM_PREVIEW -> {
            if (action != ConfirmDialog.ACTION_POSITIVE) return
            val p = ProfileStore.get(extra.orEmpty()) ?: return
            MainRunUi.startSync(this, p)
        }
        MainActivity.CONFIRM_DELETE_GUARD -> {
            if (action != ConfirmDialog.ACTION_POSITIVE) return
            val p = ProfileStore.get(extra.orEmpty()) ?: return
            MainRunUi.startSync(this, p, guard = false)
        }
        MainProfileMenu.CONFIRM_DELETE_LINKED -> {
            val p = ProfileStore.get(extra.orEmpty()) ?: return
            val follower = Links.followerOf(p.id)
            when (action) {
                ConfirmDialog.ACTION_NEUTRAL ->
                    if (follower != null) profileMenu.deleteProfile(p, follower, deleteFollower = false)
                ConfirmDialog.ACTION_POSITIVE -> profileMenu.deleteProfile(p, follower, follower != null)
            }
        }
        MainProfileMenu.CONFIRM_DELETE -> {
            if (action != ConfirmDialog.ACTION_POSITIVE) return
            val p = ProfileStore.get(extra.orEmpty()) ?: return
            profileMenu.deleteProfile(p, null, false)
        }
    }
}
