package org.rxsync.ui

import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.Toast
import org.rxsync.app.R
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Access
import org.rxsync.data.HostSpec
import org.rxsync.data.Links
import org.rxsync.data.Network
import org.rxsync.data.Profile
import org.rxsync.data.ProfileSlot
import org.rxsync.data.ProfileSlots
import org.rxsync.data.ProfileStore
import org.rxsync.data.Protocol
import org.rxsync.data.Schedule
import org.rxsync.data.Secrets
import org.rxsync.ops.OpsClipboard
import org.rxsync.ops.TrashSite
import org.rxsync.sync.ScheduleAlarm

/** Верхние поля редактора профиля, слоты и сохранение: черновик, переключение слотов, запись. */
class ProfileFormUi(
    internal val activity: EditProfileActivity,
    internal val state: EditProfileState,
    internal val blocks: EditProfileBlocks,
    internal val schedule: ScheduleSection,
    internal val profile: () -> Profile,
    val fields: Fields,
    internal val isFollower: () -> Boolean,
    internal val selectedDir: () -> String,
    internal val dirPos: (String) -> Int,
    internal val leaderDestination: () -> String,
    internal val setSelAccess: (Int) -> Unit,
    internal val setSelProtocol: (Int) -> Unit,
    internal val updateAccessUi: () -> Unit,
    internal val onSlotSwitched: () -> Unit
) {

    class Fields(
        val name: EditText,
        val direction: Spinner,
        val netLan: RadioButton,
        val netInternet: RadioButton,
        val host: EditText,
        val access: Spinner,
        val source: EditText,
        val destination: EditText,
        val optionsView: EditText,
        val filtersView: EditText,
        val protocol: Spinner,
        val ftpCompat: CheckBox,
        val encryptCheck: CheckBox,
        val deletePlain: CheckBox,
        val encPass: EditText
    ) {
        fun textFields(): List<EditText> = listOf(name, host, source, destination, optionsView, filtersView, encPass)
    }

    fun loadFromProfile() {
        val p = profile()
        val f = fields
        state.curKey = Profile.slotKey(p.direction, p.network)
        val startSlot = ProfileSlot.fromProfile(p)
        state.sessionSlots[state.curKey] = startSlot
        for ((k, v) in p.slots) if (k != state.curKey) state.sessionSlots[k] = v
        state.existingKeys.clear()
        state.existingKeys.addAll(p.slots.keys)
        state.existingKeys.add(state.curKey)
        state.touchedSlots.clear()
        state.baseSlot = startSlot
        state.currentFtpFingerprint = startSlot.ftpFingerprint

        f.name.setText(p.name)
        f.direction.setSelection(dirPos(p.direction))
        if (p.network == Network.INTERNET) f.netInternet.isChecked = true else f.netLan.isChecked = true
        applySlot(startSlot)
        f.optionsView.setText(p.options.joinToString(" "))
        f.filtersView.setText(p.filters.joinToString("\n"))
        state.trashDir = p.trashDir
        // Своё расписание — из профиля; «Как в общих настройках» — начинаем с общего времени,
        // чтобы при переключении на «Своё расписание» время не пришлось вводить заново.
        state.schedRows = Schedule.parse(
            if (p.schedOwn) p.schedRows
            else Schedule.format(listOf(ScheduleAlarm.generalRow(activity)))
        )
        schedule.show(p.schedEnabled, p.runAfterLeader, p.schedOwn)
        f.encryptCheck.isChecked = p.encrypt
        f.deletePlain.isChecked = p.deletePlain
        f.encPass.setText(if (Secrets.hasEncPassword(activity, p.id)) SecretFieldUi.MASK else "")
    }

    fun applyDraft() {
        val f = fields
        f.name.setText(state.name)
        f.direction.setSelection(dirPos(state.direction))
        if (state.internet) f.netInternet.isChecked = true else f.netLan.isChecked = true
        applySlot(state.slot)
        f.optionsView.setText(state.options)
        f.filtersView.setText(state.filters)
        schedule.show(state.schedEnabled, state.schedAfter, state.schedOwnMode)
        f.encryptCheck.isChecked = state.encrypt
        f.deletePlain.isChecked = state.deletePlain
        f.encPass.setText(if (Secrets.hasEncPassword(activity, profile().id)) SecretFieldUi.MASK else "")
    }

    /** Черновик верхних полей при уходе экрана в фон (onPause): переживает пересоздание экрана. */
    fun captureDraft() {
        val f = fields
        state.hasDraft = true
        state.name = f.name.text.toString()
        state.direction = selectedDir()
        state.internet = f.netInternet.isChecked
        state.options = f.optionsView.text.toString()
        state.filters = f.filtersView.text.toString()
        state.slot = captureSlot()
        state.schedEnabled = schedule.enabled
        state.schedAfter = schedule.afterLeaderChecked
        state.schedOwnMode = schedule.own
        state.encrypt = f.encryptCheck.isChecked
        state.deletePlain = f.deletePlain.isChecked
    }

    /** Доступно ли шифрование: у связанного и у одиночного профиля; не для «С сервера». */
    fun encryptAllowed(): Boolean =
        ProfileForm.encryptAllowed(isFollower(), Links.followerOf(profile().id) != null, selectedDir())

    private fun stillStored(): Boolean = ProfileStore.get(profile().id) === profile()

    private fun warnGone() {
        ConfirmDialog.show(
            activity,
            CONFIRM_GONE,
            title = activity.getString(R.string.edit_gone_title),
            message = activity.getString(R.string.edit_gone_msg),
            positive = activity.getString(R.string.browser_got_it)
        )
    }

    /** Сохранение по кнопке: проверка полей, предупреждение о входе по паролю, запись. */
    fun save() {
        val p = profile()
        val f = fields
        if (!stillStored()) {
            warnGone()
            return
        }
        val encOn = encryptAllowed() && f.encryptCheck.isChecked
        val shown = f.encPass.text.toString()
        val kept = shown == SecretFieldUi.MASK && Secrets.hasEncPassword(activity, p.id)
        val errs = ProfileValidator.errors(f.name.text.toString(), encOn, shown, kept)
        if (ProfileValidator.Error.NAME_EMPTY in errs) {
            Toast.makeText(activity, activity.getString(R.string.edit_name_empty), Toast.LENGTH_SHORT).show()
            return
        }
        if (ProfileValidator.Error.ENC_PASS_SHORT in errs) {
            Toast.makeText(activity, activity.getString(R.string.edit_enc_pass_short), Toast.LENGTH_SHORT).show()
            return
        }
        val badLine = ProfileValidator.filterError(f.filtersView.text.toString())
        if (badLine != null) {
            Toast.makeText(activity, activity.getString(R.string.edit_filter_bad, badLine), Toast.LENGTH_LONG).show()
            return
        }
        if (ProfileValidator.sshPassWarn(f.netInternet.isChecked, usesSshPassword(), p.sshPassWarned)) {
            p.sshPassWarned = true
            Toast.makeText(
                activity,
                activity.getString(R.string.edit_ssh_pass_warn),
                Toast.LENGTH_LONG
            ).show()
        }
        if (trashMoved()) {
            ConfirmDialog.show(
                activity,
                EditProfileActivity.CONFIRM_TRASH,
                title = activity.getString(R.string.edit_trash_moved_title),
                message = activity.getString(R.string.edit_trash_moved_msg),
                positive = activity.getString(R.string.edit_trash_moved_yes),
                negative = activity.getString(R.string.common_cancel)
            )
            return
        }
        done()
    }

    /** Сохранение после подтверждения смены папки корзины: прежняя корзина очищается. */
    fun saveConfirmed() {
        val old = profile().copy()
        val oldRoot = TrashSite.serverRootOf(old)
        done()
        if (oldRoot != null && oldRoot != TrashSite.serverRootOf(profile())) {
            TrashCleanup.clearOld(activity.applicationContext, old, oldRoot)
        }
    }

    private fun done() {
        persist()
        Toast.makeText(activity, activity.getString(R.string.edit_saved), Toast.LENGTH_SHORT).show()
        activity.finish()
    }

    /** Корзина на сервере переедет в другую папку: прежнюю нужно очистить, о чём предупреждаем. */
    private fun trashMoved(): Boolean {
        val old = TrashSite.serverRootOf(profile()) ?: return false
        val cur = captureSlot()
        val new = TrashSite.serverRoot(
            selectedDir(), cur.access, cur.sshRoot, cur.destination, cur.sources,
            ProfileForm.trashDir(state.trashDir)
        )
        return old != new
    }

    private fun usesSshPassword(): Boolean = ProfileForm.usesSshPassword(
        sftpAccess = state.currentAccess == 2,
        sshPassword = blocks.sshAuthPos() == 1,
        protocolSsh = fields.protocol.selectedItemPosition == 1,
        useBrowseAuth = blocks.rsshAuthChecked(),
        rsyncAuthPassword = blocks.rsshAuthPos() == 1
    )

    fun persist() {
        val p = profile()
        val f = fields
        if (!stillStored()) return
        // Настройки подключения до правки: если адрес, тип доступа или корень путей сменятся,
        // скопированное из этого профиля больше некуда вставить — буфер сбрасывается.
        val connBefore = OpsClipboard.connKey(p)
        val cur = captureSlot()
        // Пароли и парольные фразы (общие для профиля) раздутых блоков; поля нераздутых
        // блоков не читаем, чтобы не раздуть их и не затереть введённое в других блоках.
        blocks.persistSecrets()

        // Другой адрес или порт — другой сервер: сохранённый отпечаток FTP больше не подходит.
        val fp = ProfileForm.ftpFingerprint(state.baseSlot, cur, state.currentFtpFingerprint)
        cur.ftpFingerprint = fp
        state.currentFtpFingerprint = fp

        state.sessionSlots[state.curKey] = cur
        if (cur != state.baseSlot) state.touchedSlots.add(state.curKey)
        val savedSlots = ProfileCommit.savedSlots(
            state.sessionSlots, state.curKey, cur, state.existingKeys, state.touchedSlots
        )
        state.baseSlot = cur

        // Шифрование архива: галка, пароль (звёздочки — оставить прежний) и ключ данных.
        val encOn = encryptAllowed() && f.encryptCheck.isChecked
        if (encOn) {
            SecretFieldUi.sync(
                f.encPass,
                has = { Secrets.hasEncPassword(activity, p.id) },
                set = { Secrets.setEncPassword(activity, p.id, it) }
            )
            if (!Secrets.hasEncKey(activity, p.id)) {
                val key = TransitCrypto.newDataKey()
                Secrets.setEncKey(activity, p.id, key)
                TransitCrypto.wipe(key)
            }
        } else {
            f.encPass.setText(if (Secrets.hasEncPassword(activity, p.id)) SecretFieldUi.MASK else "")
        }
        ProfileCommit.apply(
            p,
            ProfileCommit.Form(
                slots = savedSlots,
                cur = cur,
                name = f.name.text.toString().trim(),
                direction = selectedDir(),
                network = if (f.netInternet.isChecked) Network.INTERNET else Network.LAN,
                follower = isFollower(),
                options = ProfileForm.options(f.optionsView.text.toString()),
                filters = ProfileForm.filters(f.filtersView.text.toString()),
                encrypt = encOn,
                deletePlain = encOn && f.deletePlain.isChecked,
                schedEnabled = schedule.enabled,
                runAfterLeader = schedule.afterLeaderChecked,
                schedOwn = schedule.own,
                schedRows = Schedule.format(state.schedRows),
                trashDir = state.trashDir
            )
        )
        ProfileStore.save(p)
        OpsClipboard.dropIfConnChanged(p.id, connBefore, OpsClipboard.connKey(p))
        ScheduleAlarm.reload(activity)
        state.dirty = false
    }

    companion object {
        private const val CONFIRM_GONE = "edit:gone"
    }
}
