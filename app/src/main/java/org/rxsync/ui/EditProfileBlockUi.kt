package org.rxsync.ui

import android.view.View
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.data.Secrets
import org.rxsync.data.SshKey
import org.rxsync.data.SshKeys

/** Обновление вида блоков [EditProfileBlocks] после смены выбора в форме редактора профиля. */

    // ---------- Обновление вида блоков ----------

    /** Спиннеры входа SSH после смены пунктов списка: выставить выбранное положение. */
    internal fun EditProfileBlocks.setAuthPositions(sshPos: Int, rsshPos: Int) {
        // Спиннеры входов SSH — только в раздутых блоках; остальные возьмут список при раздувании.
        vSsh?.let { v ->
            val a = v.findViewById<Spinner>(R.id.edit_ssh_auth)
            a.adapter = AppTheme.spinnerAdapter(activity, activity.sshAuthItems())
            a.setSelection(sshPos)
            selSshAuth = a.selectedItemPosition
        }
        vRssh?.let { v ->
            val a = v.findViewById<Spinner>(R.id.edit_rssh_auth)
            a.adapter = AppTheme.spinnerAdapter(activity, activity.sshAuthItems())
            a.setSelection(rsshPos)
            selRsshAuth = a.selectedItemPosition
        }
        if (vSsh == null) selSshAuth = sshPos
        if (vRssh == null) selRsshAuth = rsshPos
    }

    /** Строка-сводка спойлера «Парольная фраза ключа». */
    internal fun EditProfileBlocks.passPhraseSummary(t: CharSequence?): String {
        val v = t?.toString()
        return activity.getString(
            when (ProfileVisibility.passPhrase(v, SecretFieldUi.MASK)) {
                ProfileVisibility.Phrase.NONE -> R.string.edit_pass_none
                ProfileVisibility.Phrase.KEPT -> R.string.edit_pass_kept
                ProfileVisibility.Phrase.SET -> R.string.edit_pass_set
            }
        )
    }

    /** Сводки спойлеров парольной фразы ключа в раздутых блоках. */
    internal fun EditProfileBlocks.updatePassPhraseSummaries() {
        if (vSsh != null) sshKeyPassSummary.text = passPhraseSummary(sshKeyPass.text)
        if (vRssh != null) rsshKeyPassSummary.text = passPhraseSummary(rsshKeyPass.text)
    }

    /** Напоминание под полем пароля SSH: в интернете ключ безопаснее. */
    internal fun EditProfileBlocks.updatePassNotes() {
        val inet = internet()
        val access = state.currentAccess
        if (vSsh != null) {
            sshPassNote.visibility =
                if (ProfileVisibility.sshPassNote(inet, access, sshAuthPos())) View.VISIBLE else View.GONE
        }
        if (vRssh != null) {
            val passNote = ProfileVisibility.rsshPassNote(inet, access, rsshAuthPos(), rsshAuthChecked())
            rsshPassNote.visibility = if (passNote) View.VISIBLE else View.GONE
        }
    }

    /** Вход rsync через SSH: поля ключа или пароля по выбранному входу. */
    internal fun EditProfileBlocks.updateRsshAuthUi() {
        if (vRssh == null) return
        val byKey = ProfileVisibility.byKey(rsshAuthPos())
        blockRsshKey.visibility = if (byKey) View.VISIBLE else View.GONE
        blockRsshPass.visibility = if (byKey) View.GONE else View.VISIBLE
        updatePassNotes()
    }

    /** Подпись выбранного ключа rsync через SSH. */
    internal fun EditProfileBlocks.updateRsshKeyLabel() {
        if (vRssh == null) return
        val key = if (state.selectedRsshKeyId.isEmpty()) null else SshKeys.get(activity, state.selectedRsshKeyId)
        rsshKeyView.text = if (key != null) key.name + " (" + key.type + ")"
        else activity.getString(
            if (state.selectedRsshKeyId.isNotEmpty()) R.string.edit_key_not_found else R.string.profile_ssh_key_none
        )
    }

    /** Вход в rsync-демон: анонимно — логин неактивен и не отправляется, пароль не нужен. */
    internal fun EditProfileBlocks.updateRsyncAuthUi() {
        if (vRsyncAuth == null) return
        val anon = ProfileVisibility.rsyncAnonymous(rsyncAuthPos())
        rsyncUser.isEnabled = !anon
        rsyncUser.alpha = if (anon) 0.4f else 1f
        blockRsyncPass.visibility = if (anon) View.GONE else View.VISIBLE
        rsyncAnonNote.visibility = if (anon) View.VISIBLE else View.GONE
    }

    /** Вход SSH: поля ключа или пароля по выбранному входу. */
    internal fun EditProfileBlocks.updateSshAuthUi() {
        if (vSsh == null) return
        val byKey = ProfileVisibility.byKey(sshAuthPos())
        blockSshKey.visibility = if (byKey) View.VISIBLE else View.GONE
        blockSshPass.visibility = if (byKey) View.GONE else View.VISIBLE
        updatePassNotes()
        activity.updateSshKexNotes()
    }

    /** Подпись выбранного ключа SSH-обзора. */
    internal fun EditProfileBlocks.updateKeyLabel() {
        if (vSsh == null) return
        val key = if (state.selectedSshKeyId.isEmpty()) null else SshKeys.get(activity, state.selectedSshKeyId)
        sshKeyView.text = if (key != null) key.name + " (" + key.type + ")"
        else activity.getString(
            if (state.selectedSshKeyId.isNotEmpty()) R.string.edit_key_not_found else R.string.profile_ssh_key_none
        )
    }

    /** Ставит выбранный ключ в то подключение, для которого открывали список/импорт/создание. */
    internal fun EditProfileBlocks.applyPickedKey(rsync: Boolean, key: SshKey) {
        activity.markDirty()
        if (rsync) {
            state.selectedRsshKeyId = key.id
            updateRsshKeyLabel()
            if (vRssh != null && Secrets.hasKeyPassphrase(activity, key.id)) {
                rsshKeyPass.setText(SecretFieldUi.MASK)
                rsshKeyPass.hint = activity.getString(R.string.edit_passphrase_saved)
                activity.expandSpoiler(
                    rsshBlock.findViewById(R.id.rssh_keypass_header),
                    rsshBlock.findViewById(R.id.rssh_keypass_body)
                )
            }
        } else {
            state.selectedSshKeyId = key.id
            updateKeyLabel()
            if (vSsh != null && Secrets.hasKeyPassphrase(activity, key.id)) {
                sshKeyPass.setText(SecretFieldUi.MASK)
                sshKeyPass.hint = activity.getString(R.string.edit_passphrase_saved)
                activity.expandSpoiler(
                    sshBlock.findViewById(R.id.ssh_keypass_header),
                    sshBlock.findViewById(R.id.ssh_keypass_body)
                )
            }
        }
    }

    /** Ключ удалён: убираем его из выбранных и обновляем подписи. */
    internal fun EditProfileBlocks.onKeyDeleted(key: SshKey) {
        if (state.selectedSshKeyId == key.id) state.selectedSshKeyId = ""
        if (state.selectedRsshKeyId == key.id) state.selectedRsshKeyId = ""
        updateKeyLabel()
        updateRsshKeyLabel()
    }

