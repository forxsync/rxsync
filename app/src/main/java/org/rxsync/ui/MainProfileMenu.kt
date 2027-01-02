package org.rxsync.ui

import android.content.Intent
import android.widget.Toast
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.ops.OpsClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.sync.RunRule
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.ScheduleAlarm
import org.rxsync.sync.SyncOutcome
import org.rxsync.util.appScope

/** Меню профиля на главном экране (долгое нажатие на карточку) и действия из него: копия профиля,
 * восстановление архива, включение и выключение, удаление, журнал. */
class MainProfileMenu(
    private val activity: MainActivity,
    private val state: MainState,
    private val refresh: () -> Unit
) {

    fun show(p: Profile) {
        val items = profileMenuRes(p).map { activity.getString(it) }
        ListDialog.show(activity, CONFIRM_PROFILE_MENU + p.id, title = Links.title(p), items = items)
    }

    private fun profileMenuRes(p: Profile): List<Int> = MainRules.profileMenu(
        // У связанного профиля клонирования нет: он всегда идёт парой с ведущим.
        cloneAllowed = p.linkLeaderId.isEmpty(),
        hasRestore = RestoreRunner.candidates(p).isNotEmpty(),
        active = p.active,
        hasTrash = MainRules.hasTrash(p.direction, p.access),
        canPreview = !p.encrypt
    ).map {
        when (it) {
            MainRules.Item.CLONE -> R.string.menu_clone
            MainRules.Item.RESTORE -> R.string.menu_restore
            MainRules.Item.PREVIEW -> R.string.menu_preview
            MainRules.Item.ACTIVATE -> R.string.menu_activate
            MainRules.Item.DEACTIVATE -> R.string.menu_deactivate
            MainRules.Item.EMPTY_TRASH -> R.string.trash_menu_clear
            MainRules.Item.DELETE -> R.string.menu_delete
            MainRules.Item.LOG -> R.string.menu_log
        }
    }

    fun onMenu(profileId: String, which: Int) {
        val p = ProfileStore.get(profileId) ?: return
        val id = profileMenuRes(p).getOrNull(which) ?: return
        if (id == R.string.menu_clone) cloneProfile(p)
        else if (id == R.string.menu_restore) openRestore(p)
        else if (id == R.string.menu_preview) previewProfile(p)
        else if (id == R.string.menu_activate || id == R.string.menu_deactivate) toggleActive(p)
        else if (id == R.string.trash_menu_clear) openTrash(p)
        else if (id == R.string.menu_delete) confirmDelete(p)
        else openLog(p)
    }

    private fun toggleActive(p: Profile) {
        ProfileStore.setActiveWithFollower(p, !p.active)
        ScheduleAlarm.reload(activity)
        refresh()
        Toast.makeText(
            activity,
            activity.getString(if (p.active) R.string.main_profile_on else R.string.main_profile_off),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun cloneProfile(p: Profile) {
        val follower = Links.followerOf(p.id)
        if (follower != null) {
            ListDialog.show(
                activity,
                CONFIRM_CLONE + p.id,
                title = activity.getString(R.string.menu_clone),
                items = listOf(activity.getString(R.string.main_clone_both), activity.getString(R.string.main_clone_main)),
                cancel = activity.getString(R.string.common_cancel)
            )
            return
        }
        doClone(p, null, false)
    }

    /** Копия профиля (без итогов прошлых запусков); при [withFollower] — и связанный с ним. */
    fun doClone(p: Profile, follower: Profile?, withFollower: Boolean) {
        val base = p.name.ifBlank { activity.getString(R.string.main_profile_base) }
        val names = ProfileStore.all().map { it.name }.toHashSet()
        var n = 1
        while (names.contains("$base - copy $n")) n++
        val newId = ProfileStore.newId()
        val copy = p.copy(
            id = newId,
            name = "$base - copy $n",
            lastStatus = "",
            lastRun = 0,
            lastOk = false,
            lastStopped = false,
            lastOkRun = 0,
            lastFiles = -1,
            lastDeleted = 0,
            lastBytes = -1,
            lastOkDest = "",
            plainWarn = false
        )
        ProfileStore.save(copy)
        copySecrets(p.id, newId)
        if (follower != null && withFollower) {
            val fBase = follower.name.ifBlank { activity.getString(R.string.main_transit_base) }
            var k = 1
            while (names.contains("$fBase - copy $k")) k++
            val fId = ProfileStore.newId()
            val fCopy = follower.copy(
                id = fId,
                name = "$fBase - copy $k",
                linkLeaderId = newId,
                lastStatus = "",
                lastRun = 0,
                lastOk = false,
                lastStopped = false,
                lastOkRun = 0,
                lastFiles = -1,
                lastDeleted = 0,
                lastBytes = -1,
                lastOkDest = "",
                plainWarn = false
            )
            ProfileStore.insertAfterLeader(newId, fCopy)
            copySecrets(follower.id, fId)
        }
        ScheduleAlarm.reload(activity)
        refresh()
        Toast.makeText(activity, R.string.main_cloned, Toast.LENGTH_SHORT).show()
    }

    private fun copySecrets(fromId: String, toId: String) {
        val rsyncPass = Secrets.rsyncPassword(activity, fromId)
        if (rsyncPass.isNotEmpty()) Secrets.setRsyncPassword(activity, toId, rsyncPass)
        KeystoreSecret.wipe(rsyncPass)
        val ftpPass = Secrets.ftpPassword(activity, fromId)
        if (ftpPass.isNotEmpty()) Secrets.setFtpPassword(activity, toId, ftpPass)
        KeystoreSecret.wipe(ftpPass)
        val smbPass = Secrets.smbPassword(activity, fromId)
        if (smbPass.isNotEmpty()) Secrets.setSmbPassword(activity, toId, smbPass)
        KeystoreSecret.wipe(smbPass)
        val sshPass = Secrets.sshPassword(activity, fromId)
        if (sshPass.isNotEmpty()) Secrets.setSshPassword(activity, toId, sshPass)
        KeystoreSecret.wipe(sshPass)
        val rsshPass = Secrets.rsyncSshPassword(activity, fromId)
        if (rsshPass.isNotEmpty()) Secrets.setRsyncSshPassword(activity, toId, rsshPass)
        KeystoreSecret.wipe(rsshPass)
        // Шифрование архива: ключ данных и пароль переезжают вместе с копией профиля.
        val encKey = Secrets.encKey(activity, fromId)
        if (encKey.isNotEmpty()) Secrets.setEncKey(activity, toId, encKey)
        TransitCrypto.wipe(encKey)
        val encPass = Secrets.encPassword(activity, fromId)
        if (encPass.isNotEmpty()) Secrets.setEncPassword(activity, toId, encPass)
        KeystoreSecret.wipe(encPass)
    }

    private fun confirmDelete(p: Profile) {
        val follower = Links.followerOf(p.id)
        if (follower != null) {
            ConfirmDialog.show(
                activity,
                CONFIRM_DELETE_LINKED,
                title = activity.getString(R.string.main_delete_title),
                message = activity.getString(R.string.main_delete_linked_msg, Links.title(p)),
                neutral = activity.getString(R.string.main_delete_unlink),
                positive = activity.getString(R.string.main_delete_both),
                negative = activity.getString(R.string.common_cancel),
                extra = p.id
            )
            return
        }
        ConfirmDialog.show(
            activity,
            CONFIRM_DELETE,
            message = activity.getString(R.string.main_delete_msg, p.name),
            positive = activity.getString(R.string.main_delete),
            negative = activity.getString(R.string.common_cancel),
            extra = p.id
        )
    }

    fun deleteProfile(p: Profile, follower: Profile?, deleteFollower: Boolean) {
        val gone = ArrayList<Profile>()
        if (follower != null) {
            if (deleteFollower) {
                RsyncRunner.stop(follower.id)
                state.running.remove(follower.id)
                state.lines.remove(follower.id)
                OpsClipboard.dropProfile(follower.id)
                ProfileStore.remove(follower.id)
                gone.add(follower)
            } else {
                ProfileStore.unlink(p.id)
            }
        }
        RsyncRunner.stop(p.id)
        state.running.remove(p.id)
        state.lines.remove(p.id)
        OpsClipboard.dropProfile(p.id)
        ProfileStore.remove(p.id)
        gone.add(p)
        // Корзина очищается в фоне, пока секреты ещё на месте; затем секреты и рабочие файлы.
        TrashProfileClear.start(activity.applicationContext, gone)
        ScheduleAlarm.reload(activity)
        refresh()
    }

    /** Корзина профиля: устройство и сервер (если у сервера есть файловые операции). */
    private fun openTrash(p: Profile) {
        TrashActivity.start(activity, p, TrashActivity.MODE_BOTH, Links.title(p))
    }

    /** Предпросмотр: пробный запуск без изменений; по согласию — обычный запуск. */
    private fun previewProfile(p: Profile) {
        if (!p.active) {
            Toast.makeText(activity, R.string.main_activate_first, Toast.LENGTH_SHORT).show()
            return
        }
        RunRule.denyReason(activity)?.let { reason ->
            Toast.makeText(activity, reason, Toast.LENGTH_LONG).show()
            return
        }
        if (!activity.hasStorage()) {
            state.pendingStart = p.id
            activity.requestStorage()
            return
        }
        if (!RsyncRunner.claim(p.id)) {
            Toast.makeText(activity, R.string.main_running, Toast.LENGTH_SHORT).show()
            return
        }
        val checking = activity.getString(R.string.preview_title) + "…"
        state.lines[p.id] = checking
        activity.adapter.setRunning(p.id, true)
        activity.adapter.setProgress(p.id, checking)
        val app = activity.applicationContext
        appScope.launch {
            val outcome = try {
                withContext(Dispatchers.IO) { RsyncRunner.preview(app, p, HostKeyPromptUi.create()) }
            } catch (e: Exception) {
                SyncOutcome(false, e.message ?: e.javaClass.simpleName)
            }
            RsyncRunner.release(p.id)
            state.running.remove(p.id)
            state.lines.remove(p.id)
            activity.onUi {
                it.adapter.setRunning(p.id, false)
                it.refresh()
            }
            // Итог пробного запуска пришёл из фоновой задачи: окно и сообщение — из главного потока.
            withContext(Dispatchers.Main) {
                if (!outcome.ok) {
                    val msg = if (outcome.message == activity.getString(R.string.preview_done)) outcome.message
                    else activity.getString(R.string.preview_failed, outcome.message)
                    Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                    return@withContext
                }
                ConfirmDialog.show(
                    activity,
                    CONFIRM_PREVIEW,
                    title = activity.getString(R.string.preview_title),
                    message = previewText(activity, outcome),
                    positive = activity.getString(R.string.preview_run),
                    negative = activity.getString(R.string.common_close),
                    extra = p.id
                )
            }
        }
    }

    private fun previewText(ctx: android.content.Context, outcome: SyncOutcome): String {
        val lines = ArrayList<String>()
        // Пробный запуск показывает план: что rsync передал бы и удалил бы, если запустить сейчас.
        if (outcome.files > 0) lines.add(Fmt.wouldTransfer(ctx, outcome.files))
        if (outcome.deleted > 0) lines.add(Fmt.wouldDelete(ctx, outcome.deleted))
        if (lines.isEmpty()) lines.add(ctx.getString(R.string.preview_no_changes))
        if (outcome.bytes > 0) lines.add(ctx.getString(R.string.preview_bytes, Fmt.bytes(ctx, outcome.bytes)))
        return lines.joinToString("\n")
    }

    private fun openLog(p: Profile) {
        activity.startActivity(
            Intent(activity, LogActivity::class.java)
                .putExtra(LogActivity.EXTRA_ID, p.id)
                .putExtra(LogActivity.EXTRA_TITLE, p.name)
        )
    }

    private fun openRestore(p: Profile) {
        activity.startActivity(
            Intent(activity, RestoreActivity::class.java)
                .putExtra(RestoreActivity.EXTRA_PROFILE_ID, p.id)
        )
    }

    companion object {
        const val CONFIRM_DELETE_LINKED = "main:delete_linked"
        const val CONFIRM_DELETE = "main:delete"
        const val CONFIRM_PROFILE_MENU = "main:profile_menu:"
        const val CONFIRM_CLONE = "main:clone:"
        const val CONFIRM_PREVIEW = "main:preview"
    }
}
