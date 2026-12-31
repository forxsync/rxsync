package org.rxsync.ui

import android.widget.Toast
import org.rxsync.app.R
import org.rxsync.data.Links
import org.rxsync.data.SshKnownHosts

/** Ответы окон сообщений и подтверждений редактора профиля. */

    internal fun EditProfileActivity.onConfirm(id: String, action: String, extra: String?) {
        val positive = action == ConfirmDialog.ACTION_POSITIVE
        // Выбор дня недели и времени в строке расписания профиля.
        if (schedule.handles(id)) {
            schedule.onPicked(id, action, extra)
            return
        }
        // Окна со списками: выбран пункт меню или ключ из списка.
        if (action == ConfirmDialog.ACTION_SELECT) {
            val which = extra?.toIntOrNull() ?: return
            if (id == ProfileMenuUi.CONFIRM_MENU) onMenu(which)
            else if (id.startsWith(SshKeySection.ID_PREFIX)) keySection.onSelect(id, which)
            return
        }
        // Окно парольной фразы ключа: файл ждёт в состоянии экрана, отвечает секция ключей.
        if (id == SshKeySection.ID_PASSPHRASE) {
            val uri = state.pendingKeyUri
            state.pendingKeyUri = null
            if (positive && uri != null) keySection.importWithPassphrase(uri, extra.orEmpty())
            return
        }
        // Прочие окна выбора ключа SSH отвечает секция ключей.
        if (id.startsWith(SshKeySection.ID_PREFIX)) {
            keySection.onConfirm(id, action, extra)
            return
        }
        when (id) {
            ProfileTrustUi.CONFIRM_RESET_HOST -> {
                if (!positive) return
                val hp = splitHostPort(extra) ?: return
                SshKnownHosts.forget(this, hp.first, hp.second)
                updateHostKeyUi()
                Toast.makeText(this, getString(R.string.edit_trust_reset), Toast.LENGTH_SHORT).show()
            }
            ProfileTrustUi.CONFIRM_RESET_RSSH -> {
                if (!positive) return
                val hp = splitHostPort(extra) ?: return
                SshKnownHosts.forget(this, hp.first, hp.second)
                updateRsshHostKeyUi()
                updateHostKeyUi()
                Toast.makeText(this, getString(R.string.edit_trust_reset), Toast.LENGTH_SHORT).show()
            }
            ProfileTrustUi.CONFIRM_RESET_FTP -> {
                if (!positive) return
                state.currentFtpFingerprint = ""
                updateFtpCertUi()
                markDirty()
                Toast.makeText(this, getString(R.string.edit_trust_reset_ftp), Toast.LENGTH_SHORT).show()
            }
            EditProfileActivity.CONFIRM_CHANGES -> when (action) {
                ConfirmDialog.ACTION_POSITIVE -> form.save()
                ConfirmDialog.ACTION_NEGATIVE -> finish()
            }
            ProfileMenuUi.CONFIRM_DELETE_PLAIN -> {
                if (positive) {
                    updateEncryptUi()
                    markDirty()
                } else if (action == ConfirmDialog.ACTION_NEGATIVE || action == ConfirmDialog.ACTION_CANCEL) {
                    deletePlain.isChecked = false
                }
            }
            ProfileMenuUi.CONFIRM_DELETE_LINKED -> {
                val follower = Links.followerOf(profile.id)
                when (action) {
                    ConfirmDialog.ACTION_NEUTRAL -> if (follower != null) doDeleteProfile(follower, false)
                    ConfirmDialog.ACTION_POSITIVE -> doDeleteProfile(follower, follower != null)
                }
            }
            ProfileMenuUi.CONFIRM_DELETE -> {
                if (positive) doDeleteProfile(null, false)
            }
            ProfileMenuUi.CONFIRM_RESET_INACTIVE -> {
                if (positive) performResetInactive()
            }
            EditProfileActivity.CONFIRM_GONE -> finish()
            ProfileBrowser.ID_STORAGE -> {
                if (positive) StoragePrompt.openAllFiles(this) else browser.onStorageCancelled()
            }
            EditProfileActivity.CONFIRM_NET_SEARCH -> {
                if (!positive) return
                val foundHost = extra.orEmpty()
                if (foundHost.isNotEmpty()) host.setText(foundHost)
            }
            EditProfileActivity.CONFIRM_OPTIONS -> {
                if (!positive) return
                val result = extra.orEmpty().split(" ").filter { it.isNotEmpty() }
                optionsView.setText(result.joinToString(" "))
                profile.options = result
                if (result.contains("--delete") && !profile.deleteWarned) {
                    profile.deleteWarned = true
                    ConfirmDialog.show(
                        this,
                        EditProfileActivity.CONFIRM_DELETE_WARN,
                        title = getString(R.string.edit_warn_title),
                        message = getString(R.string.edit_delete_warn),
                        positive = getString(R.string.browser_got_it)
                    )
                }
            }
        }
    }

    /** Адрес и порт из строки ответа окна: «адрес|порт». */
    internal fun EditProfileActivity.splitHostPort(extra: String?): Pair<String, Int>? {
        val text = extra ?: return null
        val i = text.lastIndexOf('|')
        if (i <= 0) return null
        val port = text.substring(i + 1).toIntOrNull() ?: return null
        return text.substring(0, i) to port
    }

    /** Число для поля ввода: только цифры, без разделителей группы и местных цифр. */
    internal fun EditProfileActivity.num(v: Int): String = String.format(java.util.Locale.ROOT, "%d", v)

