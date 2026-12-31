package org.rxsync.ui

import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.data.Access
import org.rxsync.data.HostSpec
import org.rxsync.data.Secrets
import org.rxsync.data.SshPaths
import org.rxsync.net.FtpLs
import org.rxsync.net.SftpLs
import org.rxsync.net.SmbFs
import org.rxsync.net.SmbPaths
import org.rxsync.sync.RsyncList
import org.rxsync.sync.RsyncMkdir
import java.io.File

/** Новая папка в окне обзора: запрос имени и создание на устройстве, по SFTP, по FTP/FTPS или по rsync-демону. */
internal object BrowserFolderOps {

    fun createFolder(f: BrowserFragment) {
        val act = f.activity as? FragmentActivity ?: return
        if (f.win == null) return
        InputDialog.show(
            act,
            BrowserFragment.CONFIRM_NEW_FOLDER,
            title = act.getString(R.string.browser_new_folder),
            hint = act.getString(R.string.browser_folder_name),
            emptyMessage = act.getString(R.string.browser_invalid_name),
            positive = act.getString(R.string.browser_create),
            negative = act.getString(R.string.common_cancel),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }

    /** Создаёт папку [name] в открытой сейчас папке: на устройстве, по SFTP или по FTP/FTPS. */
    fun doCreateFolder(f: BrowserFragment, name: String) {
        val cur = f.win ?: return
        val act = f.activity ?: return
        val app = act.applicationContext
        if (cur.local) {
            val dir = cur.currentDir
            if (dir == null) {
                BrowserLoader.showError(f, f.getString(R.string.browser_folder_unavailable))
                return
            }
            val target = File(dir, name)
            if (target.exists()) {
                Toast.makeText(act, act.getString(R.string.browser_folder_exists), Toast.LENGTH_SHORT).show()
            } else if (!target.mkdir()) {
                Toast.makeText(act, act.getString(R.string.browser_create_failed), Toast.LENGTH_LONG).show()
            }
            BrowserLoader.load(f, cur.pathText)
        } else if (cur.profile.access == Access.RSYNC) {
            // Пустая папка отправляется на модуль; в модуль только для чтения запись не пройдёт.
            val parent = cur.pathText
            if (cur.dirs.contains(name)) {
                Toast.makeText(act, act.getString(R.string.browser_folder_exists), Toast.LENGTH_SHORT).show()
                return
            }
            val profile = cur.profile
            BrowserLoader.setBusy(f, true)
            cur.scope.launch {
                val err = withContext(Dispatchers.IO) { RsyncMkdir.create(app, profile, parent, name) }
                if (f.win !== cur) return@launch
                if (err != null) {
                    BrowserLoader.showError(f, err)
                } else {
                    Toast.makeText(act, act.getString(R.string.browser_folder_created), Toast.LENGTH_SHORT).show()
                    BrowserLoader.load(f, parent)
                }
            }
        } else if (cur.profile.access == Access.SFTP) {
            val parent = cur.pathText
            // Путь на сервере — с корнем путей профиля, а не путь окна.
            val full = SshPaths.child(BrowserLoader.toServer(cur.profile, cur.local, parent), name)
            val prompt = HostKeyPromptUi.create()
            val session = cur.sftpSession
            BrowserLoader.setBusy(f, true)
            cur.scope.launch {
                val err = withContext(Dispatchers.IO) {
                    if (session != null) session.makeDir(full)
                    else SftpLs.createDir(app, cur.profile, full, prompt)
                }
                if (f.win !== cur) return@launch
                if (err != null) {
                    BrowserLoader.showError(f, err)
                } else {
                    Toast.makeText(act, act.getString(R.string.browser_folder_created), Toast.LENGTH_SHORT).show()
                    BrowserLoader.load(f, parent)
                }
            }
        } else if (cur.profile.access == Access.SMB) {
            val parent = cur.pathText
            val full = SmbPaths.join(parent, name)
            val profile = cur.profile
            val session = cur.smbSession
            BrowserLoader.setBusy(f, true)
            cur.scope.launch {
                val err = withContext(Dispatchers.IO) {
                    if (session != null) {
                        session.makeDirRes(full)
                    } else {
                        val s = SmbFs(
                            profile.host, profile.smbPort, profile.ftpUser, profile.smbDomain,
                            { Secrets.smbPassword(app, profile.id) }
                        )
                        try {
                            s.makeDirRes(full)
                        } finally {
                            s.close()
                        }
                    }
                }
                if (f.win !== cur) return@launch
                if (err != null) {
                    BrowserLoader.showError(f, err)
                } else {
                    Toast.makeText(act, act.getString(R.string.browser_folder_created), Toast.LENGTH_SHORT).show()
                    BrowserLoader.load(f, parent)
                }
            }
        } else {
            val parent = cur.pathText
            val full = if (parent.endsWith("/")) parent + name else "$parent/$name"
            val profile = cur.profile
            val hostAddr = HostSpec.bare(profile.host)
            val port = if (profile.ftpSecure) profile.ftpsPort else profile.ftpPort
            val user = profile.ftpUser
            val secure = profile.ftpSecure
            val knownFp = profile.ftpFingerprint
            val profileId = profile.id
            val ftpPrompt = FtpPromptUi.create()
            BrowserLoader.setBusy(f, true)
            val session = cur.ftpSession
            cur.scope.launch {
                val err = withContext(Dispatchers.IO) {
                    if (session != null) {
                        session.makeDir(full)
                    } else {
                        val pass = Secrets.ftpPassword(app, profileId)
                        try {
                            FtpLs.createDir(
                                hostAddr, port, user, pass, full, secure, knownFp, ftpPrompt,
                                profile.ftpCompatTls
                            )
                        } finally {
                            KeystoreSecret.wipe(pass)
                        }
                    }
                }
                if (f.win !== cur) return@launch
                if (err != null) {
                    BrowserLoader.showError(f, err)
                } else {
                    Toast.makeText(act, act.getString(R.string.browser_folder_created), Toast.LENGTH_SHORT).show()
                    BrowserLoader.load(f, parent)
                }
            }
        }
    }
}
