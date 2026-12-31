package org.rxsync.net

import android.content.Context
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import org.rxsync.data.Profile
import org.rxsync.util.Io

/** Просмотр каталогов на сервере по SFTP. */
object SftpLs {

    class Entry {
        var name: String = ""
        var size: Long = -1L
    }

    class Result {
        val dirs = ArrayList<String>()
        val files = ArrayList<Entry>()
        var error: String? = null
        /** Путь, который реально открыт (для домашнего каталога — абсолютный). */
        var path: String = ""
    }

    fun parentOf(path: String?): String {
        val src = path ?: return "/"
        if (src.isEmpty() || src == "/") return "/"
        var p = src
        while (p.length > 1 && p.endsWith("/")) p = p.substring(0, p.length - 1)
        val idx = p.lastIndexOf('/')
        return if (idx <= 0) "/" else p.substring(0, idx)
    }

    fun join(base: String?, name: String): String {
        val b = if (base.isNullOrEmpty()) "/" else base
        return if (b.endsWith("/")) b + name else "$b/$name"
    }

    /** Листинг каталога. Пустой [path] — домашний каталог пользователя. */
    fun list(ctx: Context, profile: Profile, path: String?, prompt: Ssh.HostKeyPrompt): Result {
        val r = Result()
        if (profile.host.trim().isEmpty()) {
            r.error = org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server)
            return r
        }
        val ssh = try {
            Ssh.connect(ctx, profile, prompt)
        } catch (e: Exception) {
            r.error = Ssh.trimMsg(e.message ?: org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err))
            return r
        }
        var sftp: SFTPClient? = null
        try {
            val client: SFTPClient = try {
                ssh.newSFTPClient()
            } catch (e: Exception) {
                throw Ssh.SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err_no_subsystem))
            }
            sftp = client
            fill(client, path, r)
            return r
        } catch (e: Exception) {
            r.error = Ssh.trimMsg(errorText(e, path))
            return r
        } finally {
            Io.close(sftp)
            Ssh.closeQuietly(ssh)
        }
    }

    /**
     * Заполняет [r] содержимым каталога [path] (пустой — домашний каталог).
     * Список заменяется целиком: при повторном вызове старые записи не остаются.
     */
    private fun fill(client: SFTPClient, path: String?, r: Result) {
        r.dirs.clear()
        r.files.clear()
        val target = if (path.isNullOrBlank()) {
            try {
                client.canonicalize(".")
            } catch (e: Exception) {
                "/"
            }
        } else path
        val infos = client.ls(target)
        r.path = target
        for (info in infos) {
            val name = info.name
            if (name == "." || name == "..") continue
            try {
                var type = info.attributes.type
                if (type == FileMode.Type.SYMLINK) {
                    // Символическая ссылка: смотрим, куда ведёт (ошибки не роняют список).
                    type = try {
                        client.stat(info.path).type
                    } catch (e: Exception) {
                        FileMode.Type.UNKNOWN
                    }
                }
                when (type) {
                    FileMode.Type.DIRECTORY -> r.dirs.add(name)
                    FileMode.Type.REGULAR -> {
                        val e = Entry()
                        e.name = name
                        e.size = info.attributes.size
                        r.files.add(e)
                    }
                    else -> {
                    }
                }
            } catch (ignored: Exception) {
                // Запись без атрибутов — пропускаем.
            }
        }
    }

    /** Текст ошибки для пользователя: своя ошибка SFTP — как есть, остальное — по коду ответа. */
    private fun errorText(e: Exception, path: String?): String =
        if (e is Ssh.SshException) e.message ?: org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err)
        else describeSftp(e, path ?: "/")

    /** Создаёт папку [path]. Возвращает текст ошибки или null при успехе. */
    fun createDir(ctx: Context, profile: Profile, path: String, prompt: Ssh.HostKeyPrompt): String? {
        if (profile.host.trim().isEmpty()) return org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server)
        val ssh = try {
            Ssh.connect(ctx, profile, prompt)
        } catch (e: Exception) {
            return Ssh.trimMsg(e.message ?: org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err))
        }
        var sftp: SFTPClient? = null
        try {
            val client: SFTPClient = try {
                ssh.newSFTPClient()
            } catch (e: Exception) {
                throw Ssh.SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err_no_subsystem))
            }
            sftp = client
            client.mkdir(path)
            return null
        } catch (e: Exception) {
            return Ssh.trimMsg(describeSftp(e, path))
        } finally {
            Io.close(sftp)
            Ssh.closeQuietly(ssh)
        }
    }

    /**
     * Соединение с SFTP-сервером, пока открыто окно обзора: переход по папкам не открывает
     * новое SSH-соединение и не создаёт новый SFTP-канал, а только запрашивает список.
     * Ключ сервера проверяется так же, как при каждом отдельном подключении (известный
     * отпечаток или вопрос пользователю). Если сервер закрыл соединение, подключение
     * одноразово повторяется. Пароль и ключ читаются из [Ssh.connect] на каждое подключение.
     */
    class Session(
        private val ctx: Context,
        private val profile: Profile,
        private val prompt: Ssh.HostKeyPrompt
    ) {
        private var ssh: SSHClient? = null
        private var sftp: SFTPClient? = null

        /** Открывает SSH-соединение и SFTP-канал, если их ещё нет. */
        private fun open() {
            if (sftp != null) return
            if (ssh != null) reset()
            val c = Ssh.connect(ctx, profile, prompt)
            try {
                sftp = c.newSFTPClient()
            } catch (e: Throwable) {
                Ssh.closeQuietly(c)
                throw Ssh.SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err_no_subsystem))
            }
            ssh = c
        }

        /** Закрывает канал и соединение (сервер мог закрыть их, пока окно было открыто). */
        private fun reset() {
            Io.close(sftp)
            sftp = null
            Ssh.closeQuietly(ssh)
            ssh = null
        }

        /** Обрыв соединения, а не ответ сервера об ошибке (нет файла, нет прав и прочие). */
        private fun lost(e: Exception): Boolean = e is java.io.IOException && e !is SFTPException

        @Synchronized
        fun list(path: String?): Result {
            val r = Result()
            if (profile.host.trim().isEmpty()) {
                r.error = org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server)
                return r
            }
            try {
                open()
                try {
                    fill(sftp!!, path, r)
                } catch (e: Exception) {
                    if (!lost(e)) throw e
                    reset()
                    open()
                    fill(sftp!!, path, r)
                }
            } catch (e: Exception) {
                r.error = Ssh.trimMsg(errorText(e, path))
            }
            return r
        }

        /** Создаёт папку на сервере; возвращает текст ошибки или null при успехе. */
        @Synchronized
        fun makeDir(path: String): String? {
            if (profile.host.trim().isEmpty()) return org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server)
            return try {
                open()
                try {
                    sftp!!.mkdir(path)
                } catch (e: Exception) {
                    if (!lost(e)) throw e
                    reset()
                    open()
                    sftp!!.mkdir(path)
                }
                null
            } catch (e: Exception) {
                Ssh.trimMsg(errorText(e, path))
            }
        }

        @Synchronized
        fun close() {
            reset()
        }
    }

    internal fun describeSftp(e: Throwable, path: String): String {
        val cause = firstSftp(e)
        if (cause != null) {
            return when (cause.statusCode) {
                Response.StatusCode.NO_SUCH_FILE, Response.StatusCode.NO_SUCH_PATH ->
                    org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err_no_such, path)
                Response.StatusCode.PERMISSION_DENIED ->
                    org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err_no_access, path)
                Response.StatusCode.FILE_ALREADY_EXISTS ->
                    org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err_exists)
                Response.StatusCode.NOT_A_DIRECTORY ->
                    org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err_not_dir, path)
                Response.StatusCode.OP_UNSUPPORTED ->
                    org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err_not_supported)
                else -> {
                    val msg = (cause.message ?: "").trim()
                    if (msg.isEmpty()) org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err) else Ssh.trimMsg(msg)
                }
            }
        }
        val msg = (e.message ?: "").trim()
        return if (msg.isEmpty()) org.rxsync.ui.Str.get(org.rxsync.app.R.string.sftp_err) else Ssh.trimMsg(msg)
    }

    private fun firstSftp(e: Throwable): SFTPException? {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth < 6) {
            if (t is SFTPException) return t
            t = t.cause
            depth++
        }
        return null
    }
}
