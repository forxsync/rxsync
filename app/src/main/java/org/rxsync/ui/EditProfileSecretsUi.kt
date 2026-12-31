package org.rxsync.ui

import android.widget.EditText
import org.rxsync.app.R
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshAuth
import org.rxsync.data.SshPaths

/** Блоки редактора профиля: сбор значений из раздутых блоков и работа с паролями и парольными фразами. */

/** Переносит значения раздутых блоков в [slot]; нераздутые уже в нём. */
internal fun EditProfileBlocks.capture() {
    if (vFtpAuth != null) {
        val typed = typedFtpPort()
        slot.ftpUser = ftpUser.text.toString().trim()
        slot.ftpPort = if (state.currentAccess == 0) typed else state.plainPort
        slot.ftpsPort = if (state.currentAccess == 1) typed else state.securePort
        slot.smbPort = if (state.currentAccess == 4) typed else state.smbPort
        slot.smbDomain = smbDomain.text.toString().trim()
        slot.ftpCompatTls = ftpCompatChecked()
    }
    if (vSsh != null) {
        slot.sshPort = sshPort.text.toString().trim().toIntOrNull() ?: 22
        slot.sshUser = sshUser.text.toString().trim()
        slot.sshAuth = if (sshAuthPos() == 1) SshAuth.PASSWORD else SshAuth.KEY
        slot.sshKeyId = state.selectedSshKeyId
    }
    if (vRsyncAuth != null) {
        val anon = ProfileVisibility.rsyncAnonymous(rsyncAuthPos())
        slot.port = rsyncPort.text.toString().trim().toIntOrNull() ?: 873
        slot.rsyncUser = if (anon) "" else rsyncUser.text.toString().trim()
        slot.rsyncAuth = if (anon) RsyncAuth.ANONYMOUS else RsyncAuth.LOGIN
    }
    if (vRssh != null) {
        slot.rsyncSshUseBrowseLogin = rsyncBrowseLogin.isChecked
        slot.rsyncSshUseBrowseAuth = rsyncBrowseAuth.isChecked
        slot.rsyncSshPort = rsshPort.text.toString().trim().toIntOrNull() ?: 22
        slot.rsyncSshUser = rsshUser.text.toString().trim()
        slot.rsyncSshAuth = if (rsshAuthPos() == 1) SshAuth.PASSWORD else SshAuth.KEY
        slot.rsyncSshKeyId = state.selectedRsshKeyId
    }
    if (vAdvanced != null) {
        slot.sshRoot = SshPaths.normalize(sshRootEdit.text.toString())
        slot.rsyncSshRoot = SshPaths.normalize(rsshRootEdit.text.toString())
        slot.sshRsyncPath = ProfileForm.sshRsyncPath(rsyncRemotePath.text.toString().trim())
    }
}

/** Пароли и парольные фразы раздутых блоков → хранилище при сохранении профиля. */
internal fun EditProfileBlocks.persistSecrets() {
    val p = profile()
    if (vSsh != null) {
        if (state.selectedSshKeyId.isNotEmpty()) {
            SecretFieldUi.sync(
                sshKeyPass,
                has = { Secrets.hasKeyPassphrase(activity, state.selectedSshKeyId) },
                set = { Secrets.setKeyPassphrase(activity, state.selectedSshKeyId, it) }
            )
        }
        SecretFieldUi.sync(
            sshPass,
            has = { Secrets.hasSshPassword(activity, p.id) },
            set = { Secrets.setSshPassword(activity, p.id, it) }
        )
    }
    if (vRssh != null) {
        if (state.selectedRsshKeyId.isNotEmpty()) {
            SecretFieldUi.sync(
                rsshKeyPass,
                has = { Secrets.hasKeyPassphrase(activity, state.selectedRsshKeyId) },
                set = { Secrets.setKeyPassphrase(activity, state.selectedRsshKeyId, it) }
            )
        }
        SecretFieldUi.sync(
            rsshPass,
            has = { Secrets.hasRsyncSshPassword(activity, p.id) },
            set = { Secrets.setRsyncSshPassword(activity, p.id, it) }
        )
    }
    if (vRsyncAuth != null) {
        SecretFieldUi.sync(
            rsyncPass,
            has = { Secrets.hasRsyncPassword(activity, p.id) },
            set = { Secrets.setRsyncPassword(activity, p.id, it) }
        )
    }
    if (vFtpAuth != null) {
        if (state.currentAccess == 4) {
            SecretFieldUi.sync(
                ftpPass,
                has = { Secrets.hasSmbPassword(activity, p.id) },
                set = { Secrets.setSmbPassword(activity, p.id, it) }
            )
        } else {
            SecretFieldUi.sync(
                ftpPass,
                has = { Secrets.hasFtpPassword(activity, p.id) },
                set = { Secrets.setFtpPassword(activity, p.id, it) }
            )
        }
    }
}

/** Пароли и парольные фразы общие для профиля: показываем звёздочки, если они сохранены. */
internal fun EditProfileBlocks.setSecretMasks() {
    val p = profile()
    if (vSsh != null) {
        showSecret(
            sshKeyPass,
            state.selectedSshKeyId.isNotEmpty() && Secrets.hasKeyPassphrase(activity, state.selectedSshKeyId),
            R.string.edit_passphrase_saved
        )
        showSecret(sshPass, Secrets.hasSshPassword(activity, p.id), R.string.edit_pass_saved)
    }
    if (vRssh != null) {
        showSecret(
            rsshKeyPass,
            state.selectedRsshKeyId.isNotEmpty() && Secrets.hasKeyPassphrase(activity, state.selectedRsshKeyId),
            R.string.edit_passphrase_saved
        )
        showSecret(rsshPass, Secrets.hasRsyncSshPassword(activity, p.id), R.string.edit_pass_saved)
    }
    if (vFtpAuth != null) {
        val saved = if (state.currentAccess == 4) Secrets.hasSmbPassword(activity, p.id)
        else Secrets.hasFtpPassword(activity, p.id)
        showSecret(ftpPass, saved, R.string.edit_pass_saved)
    }
    if (vRsyncAuth != null) {
        showSecret(rsyncPass, Secrets.hasRsyncPassword(activity, p.id), R.string.edit_pass_saved)
    }
}

/** Маска в поле пароля, если пароль сохранён ([saved]), иначе пусто и подсказка снята. Поле с
 * введённым пользователем значением (не пустое и не маска) не меняется. */
internal fun EditProfileBlocks.showSecret(field: EditText, saved: Boolean, savedHint: Int) {
    val cur = field.text.toString()
    if (cur.isNotEmpty() && cur != SecretFieldUi.MASK) return
    if (saved) {
        field.setText(SecretFieldUi.MASK)
        field.hint = activity.getString(savedHint)
    } else {
        field.setText("")
        field.hint = null
    }
}
