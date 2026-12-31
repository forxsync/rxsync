package org.rxsync.ui

import android.content.Intent
import android.widget.Toast
import org.rxsync.app.R
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Network
import org.rxsync.data.Profile
import org.rxsync.data.ProfileSlot
import org.rxsync.data.ProfileSlots
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.ops.OpsClipboard
import org.rxsync.sync.ProfileData
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.ScheduleAlarm

/**
 * Меню «⋮» редактора профиля и действия из него: восстановление архива, включение
 * и выключение профиля, сброс настроек неактивных экранов, удаление, а также создание
 * связанного профиля и предупреждение о удалении незашифрованных данных.
 */
class ProfileMenuUi(
    private val activity: ThemedActivity,
    private val profile: () -> Profile,
    private val state: EditProfileState,
    private val persist: () -> Unit,
    private val captureSlot: () -> ProfileSlot
) {

    /** Окно «⋮» редактора. */
    fun showMenu() {
        ListDialog.show(activity, CONFIRM_MENU, items = menuItems())
    }

    /** Пункты меню «⋮» редактора: восстановление, активность, сброс, удаление. */
    private fun menuItems(): List<String> {
        val items = ArrayList<String>()
        // Архив мог остаться и при выключенном шифровании — пункт зависит только от путей профиля.
        if (RestoreRunner.candidates(profile()).isNotEmpty()) items.add(activity.getString(R.string.menu_restore))
        items.add(activity.getString(if (profile().active) R.string.menu_deactivate else R.string.menu_activate))
        items.add(activity.getString(R.string.edit_menu_reset_inactive))
        items.add(activity.getString(R.string.menu_delete))
        return items
    }

    /** Выбран пункт меню «⋮». */
    fun onMenu(which: Int) {
        val item = menuItems().getOrNull(which) ?: return
        when (item) {
            activity.getString(R.string.menu_restore) -> openRestore()
            activity.getString(R.string.menu_deactivate), activity.getString(R.string.menu_activate) -> toggleActive()
            activity.getString(R.string.edit_menu_reset_inactive) -> confirmResetInactive()
            activity.getString(R.string.menu_delete) -> confirmDeleteProfile()
        }
    }

    /** Восстановление шифрованного архива профиля из меню редактора. */
    private fun openRestore() {
        activity.startActivity(
            Intent(activity, RestoreActivity::class.java).putExtra(RestoreActivity.EXTRA_PROFILE_ID, profile().id)
        )
    }

    /** Удаление из редактора: у ведущего спрашиваем, отвязать связанный или удалить оба. */
    private fun confirmDeleteProfile() {
        val p = profile()
        val follower = Links.followerOf(p.id)
        if (follower != null) {
            ConfirmDialog.show(
                activity,
                CONFIRM_DELETE_LINKED,
                title = activity.getString(R.string.main_delete_title),
                message = activity.getString(R.string.edit_delete_msg_linked, Links.title(p)),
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
            message = activity.getString(R.string.edit_delete_msg, p.name),
            positive = activity.getString(R.string.main_delete),
            negative = activity.getString(R.string.common_cancel),
            extra = p.id
        )
    }

    /** Удаление профиля и, при согласии, его связанного ведомого. */
    fun doDeleteProfile(follower: Profile?, deleteFollower: Boolean) {
        val p = profile()
        if (follower != null) {
            if (deleteFollower) {
                RsyncRunner.stop(follower.id)
                OpsClipboard.dropProfile(follower.id)
                ProfileStore.remove(follower.id)
                Secrets.remove(activity, follower.id)
                ProfileData.purge(activity, follower.id)
            } else {
                ProfileStore.unlink(p.id)
            }
        }
        RsyncRunner.stop(p.id)
        OpsClipboard.dropProfile(p.id)
        ProfileStore.remove(p.id)
        Secrets.remove(activity, p.id)
        ProfileData.purge(activity, p.id)
        ScheduleAlarm.reload(activity)
        activity.finish()
    }

    /** Понятное название слота для пояснений в диалогах. */
    private fun slotLabel(key: String): String {
        if (key == Profile.SLOT_LOCAL) return activity.getString(R.string.edit_dir_local)
        val dir = when (key.substringBefore('/')) {
            Direction.FROM_SERVER -> activity.getString(R.string.edit_dir_from_server)
            else -> activity.getString(R.string.edit_dir_to_server)
        }
        val net = when (key.substringAfter('/', "")) {
            Network.INTERNET -> activity.getString(R.string.profile_net_internet)
            else -> activity.getString(R.string.profile_net_lan)
        }
        return "$dir · $net"
    }

    /** Сброс настроек неактивных экранов: сначала список, потом подтверждение. */
    private fun confirmResetInactive() {
        val p = profile()
        val others = ProfileSlots.inactiveKeys(
            state.curKey, p.slots.keys, state.sessionSlots.keys, state.touchedSlots
        )
        if (others.isEmpty()) {
            Toast.makeText(activity, activity.getString(R.string.edit_no_inactive), Toast.LENGTH_SHORT).show()
            return
        }
        val list = others.joinToString("\n• ", prefix = "• ") { slotLabel(it) }
        ConfirmDialog.show(
            activity,
            CONFIRM_RESET_INACTIVE,
            title = activity.getString(R.string.edit_reset_inactive_title),
            message = activity.getString(R.string.edit_reset_inactive_msg, list, slotLabel(state.curKey)),
            positive = activity.getString(R.string.common_reset),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    /** Оставляет в профиле настройки только текущего экрана и сразу сохраняет профиль. */
    fun performResetInactive() {
        state.sessionSlots.clear()
        state.touchedSlots.clear()
        state.existingKeys.clear()
        state.existingKeys.add(state.curKey)
        state.sessionSlots[state.curKey] = captureSlot()
        persist()
        Toast.makeText(activity, activity.getString(R.string.edit_inactive_reset), Toast.LENGTH_SHORT).show()
    }

    /** Включение и выключение профиля (вместе со связанным ведомым). */
    fun toggleActive() {
        val p = profile()
        ProfileStore.setActiveWithFollower(p, !p.active)
        Toast.makeText(
            activity,
            activity.getString(if (p.active) R.string.main_profile_on else R.string.main_profile_off),
            Toast.LENGTH_SHORT
        ).show()
    }

    /** «Создать связанный профиль для транзитной синхронизации»: сохранить текущий и открыть новый. */
    fun createLinkedProfile() {
        val p = profile()
        persist()
        var n = 1
        val transitBase = activity.getString(R.string.main_transit_base)
        val names = ProfileStore.all().map { it.name }.toHashSet()
        while (names.contains("$transitBase $n")) n++
        val follower = Profile(
            id = ProfileStore.newId(),
            name = "$transitBase $n",
            linkLeaderId = p.id,
            runAfterLeader = true,
            direction = Direction.TO_SERVER,
            network = Network.LAN,
            active = p.active
        )
        follower.options = Profile.DEFAULT_OPTIONS
        follower.optionsSet = false
        ProfileStore.insertAfterLeader(p.id, follower)
        ScheduleAlarm.reload(activity)
        Toast.makeText(activity, activity.getString(R.string.edit_linked_created), Toast.LENGTH_SHORT).show()
        activity.startActivity(
            Intent(activity, EditProfileActivity::class.java)
                .putExtra(EditProfileActivity.EXTRA_ID, follower.id)
        )
        activity.finish()
    }

    /**
     * Включение галки «Удалять незашифрованные транзитные данные на устройстве»:
     * сначала предупреждение, без согласия галка снимается.
     */
    fun confirmDeletePlain() {
        ConfirmDialog.show(
            activity,
            CONFIRM_DELETE_PLAIN,
            title = activity.getString(R.string.edit_delete_plain_title),
            message = activity.getString(R.string.edit_delete_plain_msg),
            positive = activity.getString(R.string.browser_got_it),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    companion object {
        const val CONFIRM_DELETE_PLAIN = "edit:delete_plain"
        const val CONFIRM_DELETE_LINKED = "edit:delete_linked"
        const val CONFIRM_DELETE = "edit:delete"
        const val CONFIRM_RESET_INACTIVE = "edit:reset_inactive"
        const val CONFIRM_MENU = "edit:menu"
    }
}
