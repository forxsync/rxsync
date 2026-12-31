package org.rxsync.ops

import android.content.Context
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RemoteFile
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import org.rxsync.app.R
import org.rxsync.data.Profile
import org.rxsync.net.SftpLs
import org.rxsync.net.Ssh
import org.rxsync.ui.Str
import org.rxsync.util.Io

/** Файловые операции на стороне SFTP: одно SSH-соединение и один SFTP-канал на всё задание. Вход —
 * по ключу или паролю профиля, как в окне обзора ([Ssh.connect]). */
class SftpOps(
    private val ctx: Context,
    private val profile: Profile,
    private val prompt: Ssh.HostKeyPrompt
) : FileOps {

    private var ssh: SSHClient? = null
    private var sftp: SFTPClient? = null

    private fun open(): SFTPClient {
        sftp?.let { return it }
        if (profile.host.trim().isEmpty()) throw OpsException(Str.get(R.string.srv_err_no_server))
        val c = try {
            Ssh.connect(ctx, profile, prompt)
        } catch (e: Exception) {
            throw OpsException(Ssh.trimMsg(e.message ?: Str.get(R.string.ssh_err)))
        }
        try {
            sftp = c.newSFTPClient()
        } catch (e: Exception) {
            Ssh.closeQuietly(c)
            throw OpsException(Str.get(R.string.sftp_err_no_subsystem))
        }
        ssh = c
        return sftp!!
    }

    /** Действие с каналом; ошибка — [OpsException] с текстом для пользователя. После ошибки
     * соединение закрывается: следующее действие откроет новое. */
    private inline fun <T> act(path: String, block: (SFTPClient) -> T): T {
        val c = open()
        return try {
            block(c)
        } catch (e: Ssh.SshException) {
            close()
            throw OpsException(Ssh.trimMsg(e.message ?: Str.get(R.string.sftp_err)))
        } catch (e: Exception) {
            close()
            throw OpsException(Ssh.trimMsg(SftpLs.describeSftp(e, path)))
        }
    }

    override fun list(path: String): List<OpsEntry> = act(path) { c ->
        val out = ArrayList<OpsEntry>()
        for (info in c.ls(path)) {
            val name = info.name
            if (name == "." || name == "..") continue
            val type = info.attributes.type
            if (type == FileMode.Type.SYMLINK) {
                // Символическая ссылка не раскрывается: по ней не переходим.
                out.add(OpsEntry(name, false, 0L, true))
                continue
            }
            when (type) {
                FileMode.Type.DIRECTORY -> out.add(OpsEntry(name, true, -1L))
                FileMode.Type.REGULAR -> out.add(OpsEntry(name, false, info.attributes.size))
                else -> {
                }
            }
        }
        out
    }

    override fun stat(path: String): OpsEntry? {
        // lstat: символическая ссылка остаётся ссылкой, по ней не переходим.
        val attrs = try {
            open().lstat(path)
        } catch (e: Exception) {
            if (missing(e)) return null
            close()
            throw OpsException(Ssh.trimMsg(SftpLs.describeSftp(e, path)))
        }
        val link = attrs.type == FileMode.Type.SYMLINK
        val dir = attrs.type == FileMode.Type.DIRECTORY
        return OpsEntry(OpsPath.name(path), dir, if (dir) -1L else if (link) 0L else attrs.size, link)
    }

    /** Сервер ответил «нет такого файла» или «нет такого пути» — объекта нет. */
    private fun missing(e: Throwable): Boolean {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth < 6) {
            if (t is SFTPException && (t.statusCode == Response.StatusCode.NO_SUCH_FILE ||
                    t.statusCode == Response.StatusCode.NO_SUCH_PATH)) return true
            t = t.cause
            depth++
        }
        return false
    }

    override fun mkdir(path: String) {
        act(path) { it.mkdir(path) }
    }

    override fun delete(path: String, dir: Boolean) {
        act(path) { if (dir) it.rmdir(path) else it.rm(path) }
    }

    override fun rename(from: String, to: String) {
        act(from) { it.rename(from, to) }
    }

    override fun openRead(path: String): InputStream {
        val file = act(path) { it.open(path, EnumSet.of(OpenMode.READ)) }
        return GuardedInput(SftpIn(file)) { close() }
    }

    override fun openWrite(path: String): OutputStream {
        // TRUNC обрезает существующий файл до нуля — запись всегда с заменой.
        val file = act(path) { it.open(path, EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)) }
        return GuardedOutput(SftpOut(file)) { close() }
    }

    override fun close() {
        Io.close(sftp)
        sftp = null
        Ssh.closeQuietly(ssh)
        ssh = null
    }
}

/** Поток чтения открытого файла SFTP: чтение с текущей позиции, не больше [CHUNK] за раз. */
private class SftpIn(private val file: RemoteFile) : InputStream() {
    private var pos = 0L
    private var closed = false

    override fun read(): Int {
        val one = ByteArray(1)
        val n = read(one, 0, 1)
        return if (n <= 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val n = file.read(pos, b, off, minOf(len, CHUNK))
        if (n > 0) pos += n
        return n
    }

    override fun close() {
        if (closed) return
        closed = true
        file.close()
    }
}

/** Поток записи открытого файла SFTP: запись с текущей позиции, не больше [CHUNK] за раз. */
private class SftpOut(private val file: RemoteFile) : OutputStream() {
    private var pos = 0L
    private var closed = false

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var done = 0
        while (done < len) {
            val n = minOf(len - done, CHUNK)
            file.write(pos, b, off + done, n)
            pos += n
            done += n
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        file.close()
    }
}

/** Предел одного запроса чтения и записи SFTP: больше сервер может не принять. */
private const val CHUNK = 32 * 1024
