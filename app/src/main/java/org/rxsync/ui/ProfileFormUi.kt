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
import org.rxsync.sync.ScheduleAlarm

/**
 * Верхние поля редактора профиля, слоты (направление и сеть) и сохранение: значения
 * из профиля, черновик при пересоздании экрана, переключение слотов, сбор значений
 * полей в слот и запись профиля.
 */
class ProfileFormUi(
    internal val activity: EditProfileActivity,
    internal val state: EditProfileState,
    internal val blocks: EditProfileBlocks,
    internal val schedule: ScheduleSection,
    internal val profile: () -> Profile,
    /** Поля верхней части формы. */
    val fields: Fields,
    /** Профиль связан с ведущим (транзитная синхронизация). */
    internal val isFollower: () -> Boolean,
    /** Выбранное направление с учётом того, что у связанного профиля пунктов меньше. */
    internal val selectedDir: () -> String,
    /** Позиция направления в спиннере: у связанного только «на сервер» и «только на устройстве». */
    internal val dirPos: (String) -> Int,
    /** Текущее назначение ведущего — источник связанного профиля. */
    internal val leaderDestination: () -> String,
    internal val setSelAccess: (Int) -> Unit,
    internal val setSelProtocol: (Int) -> Unit,
    /** Слот не изменился: экран только перерисовывает вид формы. */
    internal val updateAccessUi: () -> Unit,
    /** Показан другой слот: экран перерисовывает вид формы и отмечает правку. */
    internal val onSlotSwitched: () -> Unit
) {

    /** Поля верхней части формы: то, что есть на экране всегда. */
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
        val protocol: Spinner,
        val ftpCompat: CheckBox,
        val encryptCheck: CheckBox,
        val deletePlain: CheckBox,
        val encPass: EditText
    ) {
        /**
         * Поля, которые есть на экране всегда: изменение — правка.
         * Поля блоков (ViewStub) подключаются при раздувании блока.
         */
        fun textFields(): List<EditText> = listOf(name, host, source, destination, optionsView, encPass)
    }

    /** Поля формы из профиля: слоты, тексты, расписание, галки. */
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

    /** Поля формы из черновика (экран пересоздан, правки не сохранены). */
    fun applyDraft() {
        val f = fields
        f.name.setText(state.name)
        f.direction.setSelection(dirPos(state.direction))
        if (state.internet) f.netInternet.isChecked = true else f.netLan.isChecked = true
        applySlot(state.slot)
        f.optionsView.setText(state.options)
        schedule.show(state.schedEnabled, state.schedAfter, state.schedOwnMode)
        f.encryptCheck.isChecked = state.encrypt
        f.deletePlain.isChecked = state.deletePlain
        f.encPass.setText(if (Secrets.hasEncPassword(activity, profile().id)) SecretFieldUi.MASK else "")
    }

    /**
     * Черновик верхних полей при уходе экрана в фон (onPause): переживает пересоздание
     * экрана. Пароли не сохраняются — поле восстановится маской, если пароль уже сохранён.
     * Зовётся, только когда экран загружен (initialized).
     */
    fun captureDraft() {
        val f = fields
        state.hasDraft = true
        state.name = f.name.text.toString()
        state.direction = selectedDir()
        state.internet = f.netInternet.isChecked
        state.options = f.optionsView.text.toString()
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

    /**
     * Профиль ещё в хранилище и это тот же экземпляр. Пока редактор открыт, профиль могли
     * удалить или заменить (импорт с заменой) — тогда сохранять его поля нельзя.
     */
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
        if (ProfileValidator.sshPassWarn(f.netInternet.isChecked, usesSshPassword(), p.sshPassWarned)) {
            p.sshPassWarned = true
            Toast.makeText(
                activity,
                activity.getString(R.string.edit_ssh_pass_warn),
                Toast.LENGTH_LONG
            ).show()
        }
        persist()
        Toast.makeText(activity, activity.getString(R.string.edit_saved), Toast.LENGTH_SHORT).show()
        activity.finish()
    }

    /** Используется ли где-либо в профиле вход по паролю SSH. */
    private fun usesSshPassword(): Boolean = ProfileForm.usesSshPassword(
        sftpAccess = state.currentAccess == 2,
        sshPassword = blocks.sshAuthPos() == 1,
        protocolSsh = fields.protocol.selectedItemPosition == 1,
        useBrowseAuth = blocks.rsshAuthChecked(),
        rsyncAuthPassword = blocks.rsshAuthPos() == 1
    )

    /** Поля формы → текущий слот + сохранение всех затронутых слотов в профиль. */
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
                encrypt = encOn,
                deletePlain = encOn && f.deletePlain.isChecked,
                schedEnabled = schedule.enabled,
                runAfterLeader = schedule.afterLeaderChecked,
                schedOwn = schedule.own,
                schedRows = Schedule.format(state.schedRows)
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
