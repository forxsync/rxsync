package org.rxsync.net

import android.content.Context
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import org.rxsync.data.Profile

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
            r.error = "Не указан сервер"
            return r
        }
        val ssh = try {
            Ssh.connect(ctx, profile, prompt)
        } catch (e: Exception) {
            r.error = Ssh.trimMsg(e.message ?: "Ошибка SSH")
            return r
        }
        var sftp: SFTPClient? = null
        try {
            val client: SFTPClient = try {
                ssh.newSFTPClient()
            } catch (e: Exception) {
                throw Ssh.SshException("SFTP-подсистема недоступна на сервере")
            }
            sftp = client
            val target = if (path.isNullOrBlank()) {
                try {
                    client.canonicalize(".")
                } catch (e: Exception) {
                    "/"
                }
            } else path
            val infos = try {
                client.ls(target)
            } catch (e: Exception) {
                throw Ssh.SshException(describeSftp(e, target))
            }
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
                }
            }
            return r
        } catch (e: Exception) {
            r.error = Ssh.trimMsg(e.message ?: e.javaClass.simpleName)
            return r
        } finally {
            try {
                sftp?.close()
            } catch (ignored: Exception) {
            }
            Ssh.closeQuietly(ssh)
        }
    }

    /** Создаёт папку [path]. Возвращает текст ошибки или null при успехе. */
    fun createDir(ctx: Context, profile: Profile, path: String, prompt: Ssh.HostKeyPrompt): String? {
        if (profile.host.trim().isEmpty()) return "Не указан сервер"
        val ssh = try {
            Ssh.connect(ctx, profile, prompt)
        } catch (e: Exception) {
            return Ssh.trimMsg(e.message ?: "Ошибка SSH")
        }
        var sftp: SFTPClient? = null
        try {
            val client: SFTPClient = try {
                ssh.newSFTPClient()
            } catch (e: Exception) {
                throw Ssh.SshException("SFTP-подсистема недоступна на сервере")
            }
            sftp = client
            client.mkdir(path)
            return null
        } catch (e: Exception) {
            return Ssh.trimMsg(describeSftp(e, path))
        } finally {
            try {
                sftp?.close()
            } catch (ignored: Exception) {
            }
            Ssh.closeQuietly(ssh)
        }
    }

    private fun describeSftp(e: Throwable, path: String): String {
        val cause = firstSftp(e)
        if (cause != null) {
            return when (cause.statusCode) {
                Response.StatusCode.NO_SUCH_FILE, Response.StatusCode.NO_SUCH_PATH ->
                    "Папка не найдена: $path"
                Response.StatusCode.PERMISSION_DENIED ->
                    "Нет доступа: $path"
                Response.StatusCode.FILE_ALREADY_EXISTS ->
                    "Такая папка уже существует"
                Response.StatusCode.NOT_A_DIRECTORY ->
                    "Это не папка: $path"
                Response.StatusCode.OP_UNSUPPORTED ->
                    "Сервер не поддерживает операцию"
                else -> {
                    val msg = (cause.message ?: "").trim()
                    if (msg.isEmpty()) "Ошибка SFTP" else Ssh.trimMsg(msg)
                }
            }
        }
        val msg = (e.message ?: "").trim()
        return if (msg.isEmpty()) "Ошибка SFTP" else Ssh.trimMsg(msg)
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
