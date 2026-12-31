package org.rxsync.ui

import org.rxsync.data.Access
import org.rxsync.data.HostSpec
import org.rxsync.data.Network
import org.rxsync.data.Profile
import org.rxsync.data.ProfileSlot
import org.rxsync.data.ProfileSlots
import org.rxsync.data.Protocol

/** Редактор профиля: слоты направления и сети — сбор из полей, показ в полях и переключение. */

/** Значения формы: поля экрана, раздутые блоки и слот (для нераздутых). */
internal fun ProfileFormUi.captureSlot(): ProfileSlot {
    blocks.capture()
    val f = fields
    val m = blocks.slot
    val acc = when (state.currentAccess) {
        0 -> Access.FTP
        2 -> Access.SFTP
        3 -> Access.RSYNC
        4 -> Access.SMB
        else -> Access.FTPS
    }
    val typedFtp = blocks.typedFtpPort()
    m.host = HostSpec.bare(f.host.text.toString())
    m.ftpPort = if (state.currentAccess == 0) typedFtp else state.plainPort
    m.ftpsPort = if (state.currentAccess == 1) typedFtp else state.securePort
    m.ftpSecure = acc == Access.FTPS
    m.smbPort = if (state.currentAccess == 4) typedFtp else state.smbPort
    m.ftpCompatTls = f.ftpCompat.isChecked
    m.access = acc
    // Обзор по rsync-демону: протокол один — демон, выбор протокола скрыт.
    m.protocol = if (acc != Access.RSYNC && f.protocol.selectedItemPosition == 1) Protocol.SSH else Protocol.DAEMON
    m.sshKeyId = state.selectedSshKeyId
    m.rsyncSshKeyId = state.selectedRsshKeyId
    m.ftpFingerprint = state.currentFtpFingerprint
    m.sources = if (isFollower()) emptyList() else ProfileForm.sources(f.source.text.toString())
    m.destination = f.destination.text.toString().trim()
    return m.copy()
}

/** Показывает в полях сохранённый слот (или умолчания нового экрана). */
internal fun ProfileFormUi.applySlot(slot: ProfileSlot) {
    val f = fields
    blocks.slot = slot.copy()
    f.host.setText(slot.host)
    state.plainPort = slot.ftpPort
    state.securePort = slot.ftpsPort
    state.smbPort = slot.smbPort
    state.currentAccess = when (slot.access) {
        Access.FTP -> 0
        Access.SFTP -> 2
        Access.RSYNC -> 3
        Access.SMB -> 4
        else -> 1
    }
    f.access.setSelection(state.currentAccess)
    setSelAccess(state.currentAccess)
    state.selectedSshKeyId = slot.sshKeyId
    state.selectedRsshKeyId = slot.rsyncSshKeyId
    state.currentFtpFingerprint = slot.ftpFingerprint
    f.protocol.setSelection(if (slot.protocol == Protocol.SSH && slot.access != Access.RSYNC) 1 else 0)
    setSelProtocol(f.protocol.selectedItemPosition)
    f.ftpCompat.isChecked = slot.ftpCompatTls
    f.source.setText(if (isFollower()) leaderDestination() else slot.sources.joinToString("\n"))
    f.destination.setText(slot.destination)
    // Раздутые блоки получают значения сразу; нераздутые возьмут их из слота
    // при раздувании.
    blocks.showSlot()
}

/** Ключ слота, который сейчас выбран в полях направления и сети. */
internal fun ProfileFormUi.slotKeyNow(): String {
    val net = if (fields.netInternet.isChecked) Network.INTERNET else Network.LAN
    return Profile.slotKey(selectedDir(), net)
}

/** Переключение направления или сети: запоминаем введённое в старый слот и показываем настройки
 * нового экрана — сохранённые ранее, изменённые в этой сессии или умолчания. */
internal fun ProfileFormUi.switchSlot() {
    if (activity.loading) return
    val newKey = slotKeyNow()
    if (newKey == state.curKey) {
        updateAccessUi()
        return
    }
    val old = captureSlot()
    state.sessionSlots[state.curKey] = old
    if (old != state.baseSlot) state.touchedSlots.add(state.curKey)

    val saved = state.sessionSlots[newKey] ?: profile().slots[newKey]
    val target: ProfileSlot = ProfileSlots.targetFor(newKey, state.curKey, old, saved)
    state.curKey = newKey
    state.sessionSlots[newKey] = target
    state.baseSlot = target
    activity.loading = true
    applySlot(target)
    activity.loading = false
    onSlotSwitched()
}
