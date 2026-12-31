package org.rxsync.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.data.Access
import org.rxsync.data.HostSpec
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.data.SshPaths
import org.rxsync.net.FtpLs
import org.rxsync.net.FtpTls
import org.rxsync.net.SftpLs
import org.rxsync.net.SmbFs
import org.rxsync.net.SmbPaths
import org.rxsync.net.SmbTls
import org.rxsync.ops.TrashRules
import org.rxsync.sync.RsyncBrowse
import org.rxsync.sync.RsyncList
import org.rxsync.util.Storage
import java.io.File

/** Загрузка списка папки в окне обзора: на устройстве, по SFTP, по FTP/FTPS или по rsync-демону. */
internal object BrowserLoader {

    private fun toNamespace(w: BrowserWindow, p: String): String = when {
        w.local || w.profile.access != Access.SFTP -> p
        p.isBlank() -> ""
        else -> SshPaths.canonicalToBrowse(w.serverRoot, p)
    }

    private fun rootOf(profile: Profile): String = SshPaths.normalize(profile.sshRoot)

    /** Путь окна обзора (или буфера операций) → путь на сервере: у SFTP добавляется корень профиля,
     * у остальных сторон путь не меняется. */
    fun toServer(profile: Profile, local: Boolean, p: String): String =
        if (local || profile.access != Access.SFTP) p else SshPaths.browseToSftp(rootOf(profile), p)

    /** Путь на сервере → путь окна обзора: у SFTP убирается корень профиля. */
    fun toWindow(profile: Profile, local: Boolean, p: String): String =
        if (local || profile.access != Access.SFTP) p else SshPaths.canonicalToBrowse(rootOf(profile), p)

    fun load(f: BrowserFragment, path: String) {
        val w = f.win ?: return
        val act = f.activity ?: return
        val app = act.applicationContext
        // Обзор по rsync-демону по логину без сохранённого пароля: rsync стал бы спрашивать
        // пароль и ждать ответа, которого в приложении взять неоткуда. Отказываем сразу
        // с причиной, папка и список остаются прежними.
        if (!w.local && w.profile.access == Access.RSYNC) {
            RsyncBrowse.needLogin(app, w.profile, path)?.let { msg ->
                showError(f, msg)
                return
            }
        }
        val prevPath = w.pathText
        val mySeq = ++w.seq
        // Новая папка — отметки прошлой папки уже не относятся к делу.
        w.picked.clear()
        w.picking = false
        setBusy(f, true)
        w.pathText = path
        f.refreshUi()
        if (w.local) {
            val dir = File(path)
            // Папки может уже не быть (например, незашифрованные данные удалили после
            // шифрованной отправки) — открываем ближайшую существующую родительскую,
            // а не корень устройства: назначение обычно остаётся, а в нём лежат подпапки.
            var up: File? = dir
            while (up != null && !(up.isDirectory && up.canRead())) up = up.parentFile
            val target = up ?: File(Storage.startDir(app)).takeIf { it.isDirectory }
            if (target == null) {
                showError(f, f.getString(R.string.browser_folder_unavailable_path, path))
                return
            }
            val list = target.listFiles()
            if (list == null) {
                showError(f, f.getString(R.string.browser_no_access_path, target.absolutePath))
                return
            }
            if (mySeq != w.seq) return
            w.currentDir = target
            w.pathText = target.absolutePath
            // Выше верхней папки обзор не поднимается: корень общей памяти при доступе
            // к ней, иначе своя папка приложения.
            w.hasParent = target.parentFile != null && target.absolutePath != Storage.topDir(app)
            w.dirs.clear()
            w.files.clear()
            for (x in list) {
                if (x.name == TrashRules.FOLDER) continue
                if (x.isDirectory) w.dirs.add(x.name)
                else w.files.add(x.name to x.length())
            }
            w.dirs.sortBy { it.lowercase() }
            w.files.sortBy { it.first.lowercase() }
            val b = f.binding
            val shownDirs = w.dirs.count { !(b?.browserHideHidden?.isChecked == true && it.startsWith(".")) }
            val shownFiles = if (b?.browserShowFiles?.isChecked != false)
                w.files.count { !(b?.browserHideHidden?.isChecked == true && it.first.startsWith(".")) } else 0
            w.busy = false
            w.statusText = f.getString(R.string.browser_counts, shownDirs, shownFiles)
            w.countShown = true
            w.loaded = true
            f.refreshUi()
        } else if (w.profile.access == Access.SFTP) {
            val prompt = HostKeyPromptUi.create()
            val session = w.sftpSession ?: SftpLs.Session(app, w.profile, prompt).also { w.sftpSession = it }
            // Корень путей — часть пути на сервере: окно работает в своём пространстве имён.
            val canonical = toServer(w.profile, w.local, path)
            w.scope.launch {
                val res = withContext(Dispatchers.IO) { session.list(canonical) }
                if (mySeq != w.seq || f.win !== w) return@launch
                if (res.error != null) {
                    showError(f, res.error ?: Str.get(R.string.browser_sftp_error), prevPath)
                    return@launch
                }
                w.pathText = toWindow(w.profile, w.local, res.path.ifEmpty { canonical })
                w.hasParent = w.pathText != "/"
                w.dirs.clear()
                w.dirs.addAll(res.dirs.filter { it != TrashRules.FOLDER }.sortedBy { it.lowercase() })
                w.files.clear()
                for (x in res.files.sortedBy { it.name.lowercase() }) {
                    w.files.add(x.name to x.size)
                }
                finishLoad(f, w)
            }
        } else if (w.profile.access == Access.SMB) {
            val profile = w.profile
            val id = profile.id
            val session = w.smbSession ?: SmbFs(
                profile.host, profile.smbPort, profile.ftpUser, profile.smbDomain,
                { Secrets.smbPassword(app, id) }
            ).also { w.smbSession = it }
            w.scope.launch {
                val res = withContext(Dispatchers.IO) { session.listRes(path) }
                if (mySeq != w.seq || f.win !== w) return@launch
                if (res.error != null) {
                    showError(f, res.error ?: Str.get(R.string.browser_smb_error), prevPath)
                    return@launch
                }
                // Версия SMB и шифр последнего подключения — для строки состояния в профиле.
                SmbTls.remember(app, id, profile.host, profile.smbPort, session.protocol, session.cipher)
                w.pathText = path
                w.hasParent = !SmbPaths.isRoot(path)
                w.dirs.clear()
                w.dirs.addAll(res.dirs.filter { it != TrashRules.FOLDER })
                w.files.clear()
                for (x in res.files) w.files.add(x.name to x.size)
                finishLoad(f, w)
            }
        } else if (w.profile.access == Access.RSYNC) {
            // Rsync-демон: постоянной сессии нет — на каждый переход отдельный запрос списка.
            val profile = w.profile
            w.scope.launch {
                val res = withContext(Dispatchers.IO) { RsyncBrowse.list(app, profile, path) }
                if (mySeq != w.seq || f.win !== w) return@launch
                if (res.error != null) {
                    showError(f, res.error ?: Str.get(R.string.browser_rsync_error), prevPath)
                    return@launch
                }
                w.pathText = path
                w.hasParent = path != RsyncList.ROOT
                w.dirs.clear()
                w.dirs.addAll(res.dirs.filter { it != TrashRules.FOLDER })
                w.files.clear()
                w.files.addAll(res.files.filter { it.first != TrashRules.FOLDER })
                finishLoad(f, w)
            }
        } else {
            val profile = w.profile
            val host = HostSpec.bare(profile.host)
            val port = if (profile.ftpSecure) profile.ftpsPort else profile.ftpPort
            val user = profile.ftpUser
            val secure = profile.ftpSecure
            val knownFp = profile.ftpFingerprint
            val profileId = profile.id
            val ftpPrompt = FtpPromptUi.create()
            val session = w.ftpSession ?: FtpLs.Session(
                host, port, user, secure, knownFp, ftpPrompt,
                { Secrets.ftpPassword(app, profileId) },
                profile.ftpCompatTls
            ).also { w.ftpSession = it }
            w.scope.launch {
                val res = withContext(Dispatchers.IO) { session.list(path) }
                if (mySeq != w.seq || f.win !== w) return@launch
                if (res.error != null) {
                    showError(f, res.error ?: Str.get(R.string.browser_ftp_error), prevPath)
                    return@launch
                }
                // FTPS: версия TLS последнего подключения — для пометки в профиле.
                if (secure) FtpTls.remember(app, profileId, host, port, res.tlsProtocol ?: "")
                // FTPS: при первом подключении запоминаем отпечаток сертификата (TOFU).
                val fp = res.fingerprint
                if (secure && !fp.isNullOrEmpty() && profile.ftpFingerprint.isEmpty()) {
                    profile.ftpFingerprint = fp
                    ProfileStore.save(profile)
                    // Сессия переподключится уже с этим отпечатком.
                    session.fingerprint = fp
                    // Редактор профиля держит отпечаток ещё и у себя: без этого
                    // следующее сохранение формы затёрло бы подтверждённое доверие.
                    (f.activity as? BrowserHost)?.onBrowserFingerprint(f.windowId, fp)
                }
                w.pathText = path
                w.hasParent = path != "/"
                w.dirs.clear()
                w.dirs.addAll(res.dirs.filter { it != TrashRules.FOLDER }.sortedBy { it.lowercase() })
                w.files.clear()
                for (x in res.files.sortedBy { it.name.lowercase() }) {
                    w.files.add(x.name to x.size)
                }
                finishLoad(f, w)
            }
        }
    }

    private fun finishLoad(f: BrowserFragment, w: BrowserWindow) {
        val b = f.binding
        val hide = b?.browserHideHidden?.isChecked == true
        val shownDirs = w.dirs.count { !(hide && it.startsWith(".")) }
        val shownFiles = if (b?.browserShowFiles?.isChecked != false)
            w.files.count { !(hide && it.first.startsWith(".")) } else 0
        w.busy = false
        w.statusText = Str.get(R.string.browser_counts, shownDirs, shownFiles)
        w.countShown = true
        w.loaded = true
        publish(f)
        // Если окно сейчас не показано (поворот), числа пересчитает показ по строке состояния.
    }

    fun setBusy(f: BrowserFragment, busy: Boolean) {
        val w = f.win ?: return
        w.busy = busy
        w.statusText = if (busy) f.getString(R.string.browser_loading) else ""
        w.countShown = false
        f.refreshUi()
    }

    /** Ошибка загрузки: текст в строке состояния и всплывающей строкой. */
    fun showError(f: BrowserFragment, message: String, path: String? = null) {
        val w = f.win ?: return
        if (path != null) w.pathText = path
        w.busy = false
        w.countShown = false
        w.statusText = f.getString(R.string.browser_error, message)
        w.pendingToast = message
        f.refreshUi()
    }

    private fun publish(f: BrowserFragment) {
        f.win?.onUi?.invoke()
    }

    fun startPath(f: BrowserFragment) {
        val w = f.win ?: return
        load(f, toNamespace(w, w.startPath))
    }
}
