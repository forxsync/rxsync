package org.rxsync.net

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMB3EncryptionCipher
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import com.hierynomus.smbj.share.PipeShare
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import org.rxsync.app.R
import org.rxsync.ui.Str
import org.rxsync.util.Io

/** Отказ SMB с текстом для пользователя. */
class SmbException(message: String) : Exception(message)

/** SMB2/3 (общие папки Windows и Samba): одно соединение и один сеанс на окно обзора или задание.
 * Корень «/» — список общих папок сервера, «/шара/папка» — путь внутри шары. Шифрование
 * запрашивается всегда ([SmbConfig.withEncryptData]); идёт, когда его поддерживает сервер. */
class SmbFs(
    host: String?,
    port: Int,
    private val user: String,
    private val domain: String,
    private val password: () -> CharArray
) {

    class Entry(val name: String, val dir: Boolean, val size: Long)

    class Res(val dirs: List<String>, val files: List<Entry>, val error: String?)

    private val hostValue = SmbPaths.normalizeHost(host)
    private val portValue = if (port > 0) port else PORT

    private var client: SMBClient? = null
    private var conn: Connection? = null
    private var session: Session? = null
    private val shares = HashMap<String, DiskShare>()

    /** Версия протокола последнего подключения: «3.1.1», «3.0.2», «2.1». */
    var protocol: String = ""
        private set

    /** Шифр сеанса («AES-128-GCM»); пусто — соединение без шифрования. */
    var cipher: String = ""
        private set

    private fun open(): Session {
        session?.let { return it }
        if (hostValue.isEmpty()) throw SmbException(Str.get(R.string.srv_err_no_server))
        // Гостевой сеанс шифровать нельзя: сервер с «желательным» шифрованием отвечает
        // согласием, а ключа у гостя нет — обмен падает. Поэтому шифрование просим только при входе
        // с логином; если сервер всё равно дал гостевой сеанс — переподключаемся без шифрования.
        var t = dial(user.isNotEmpty())
        if (user.isNotEmpty() && guestWithoutKey(t.third)) {
            Io.close { t.first.close() }
            t = dial(false)
        }
        client = t.first
        conn = t.second
        session = t.third
        protocol = dialectName(t.second.negotiatedProtocol?.dialect)
        val ctx = t.third.sessionContext
        cipher = if (ctx?.encryptionKey != null) cipherName(t.second.connectionContext?.cipherId) else ""
        return t.third
    }

    private fun dial(encrypt: Boolean): Triple<SMBClient, Connection, Session> {
        val cfg = SmbConfig.builder()
            .withEncryptData(encrypt)
            .withTimeout(20, TimeUnit.SECONDS)
            .build()
        val c = SMBClient(cfg)
        try {
            val cn = c.connect(hostValue, portValue)
            return Triple(c, cn, auth(cn))
        } catch (e: Throwable) {
            Io.close { c.close() }
            throw e
        }
    }

    /** Сервер согласился шифровать сеанс, но ключа шифрования нет — это гостевой вход. */
    private fun guestWithoutKey(s: Session): Boolean {
        val ctx = s.sessionContext ?: return false
        return ctx.isEncryptData && ctx.encryptionKey == null
    }

    private fun auth(cn: Connection): Session {
        if (user.isEmpty()) {
            // Гостевой вход: сначала как «Guest», затем анонимно — у Samba и Windows правила разные.
            return try {
                cn.authenticate(AuthenticationContext.guest())
            } catch (e: Exception) {
                cn.authenticate(AuthenticationContext.anonymous())
            }
        }
        val pass = password()
        try {
            return cn.authenticate(AuthenticationContext(user, pass, domain))
        } finally {
            pass.fill('\u0000')
        }
    }

    @Synchronized
    fun listRes(path: String): Res = try {
        if (SmbPaths.isRoot(path)) {
            Res(shareNames().sortedBy { it.lowercase() }, emptyList(), null)
        } else {
            val (dirs, files) = entries(path)
            Res(dirs, files, null)
        }
    } catch (e: Exception) {
        close()
        Res(emptyList(), emptyList(), describe(e))
    }

    /** Создаёт папку; возвращает текст ошибки или null. */
    @Synchronized
    fun makeDirRes(path: String): String? = try {
        mkdir(path)
        null
    } catch (e: Exception) {
        describe(e)
    }

    @Synchronized
    fun mkdir(path: String) = guard { shareOf(path).mkdir(innerPath(path)) }

    @Synchronized
    fun stat(path: String): Entry? = guard {
        val (sh, inner) = locate(path)
        if (inner.isEmpty()) return@guard Entry(SmbPaths.shareOf(path), dir = true, size = -1L)
        try {
            val info = sh.getFileInformation(inner)
            val std = info.standardInformation
            Entry(innerName(inner), std.isDirectory, if (std.isDirectory) -1L else std.endOfFile)
        } catch (e: SMBApiException) {
            if (e.status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND ||
                e.status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND
            ) null else throw e
        }
    }

    @Synchronized
    fun deleteFile(path: String) = guard { shareOf(path).rm(innerPath(path)) }

    @Synchronized
    fun deleteDir(path: String) = guard { shareOf(path).rmdir(innerPath(path), false) }

    @Synchronized
    fun rename(from: String, to: String) = guard {
        // Перемещение между разными общими папками — не переименование: пусть задание
        // копирует объект и удалит источник.
        if (!SmbPaths.sameShare(from, to)) {
            throw SmbException(Str.get(R.string.ops_err_rename, innerName(SmbPaths.inner(from))))
        }
        val (sh, inner) = locate(from)
        val dir = stat(from)?.dir == true
        val target = SmbPaths.inner(to)
        val handle = if (dir) sh.openDirectory(
            inner,
            EnumSet.of(AccessMask.GENERIC_READ, AccessMask.DELETE),
            null,
            EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE, SMB2ShareAccess.FILE_SHARE_DELETE),
            SMB2CreateDisposition.FILE_OPEN,
            null
        ) else sh.openFile(
            inner,
            EnumSet.of(AccessMask.GENERIC_READ, AccessMask.DELETE),
            null,
            EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE, SMB2ShareAccess.FILE_SHARE_DELETE),
            SMB2CreateDisposition.FILE_OPEN,
            null
        )
        try {
            handle.rename(target, true)
        } finally {
            Io.close { handle.close() }
        }
    }

    @Synchronized
    fun openRead(path: String): InputStream = guard {
        val (sh, inner) = locate(path)
        val f = sh.openFile(
            inner,
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE, SMB2ShareAccess.FILE_SHARE_DELETE),
            SMB2CreateDisposition.FILE_OPEN,
            null
        )
        FileIn(f)
    }

    @Synchronized
    fun openWrite(path: String): OutputStream = guard {
        val (sh, inner) = locate(path)
        val f = sh.openFile(
            inner,
            EnumSet.of(AccessMask.GENERIC_WRITE),
            null,
            EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ),
            SMB2CreateDisposition.FILE_OVERWRITE_IF,
            null
        )
        FileOut(f)
    }

    @Synchronized
    fun close() {
        for (sh in shares.values) Io.close { sh.close() }
        shares.clear()
        Io.close { session?.close() }
        Io.close(conn)
        Io.close(client)
        session = null
        conn = null
        client = null
    }

    private fun entries(path: String): Pair<List<String>, List<Entry>> {
        val (sh, inner) = locate(path)
        val list = sh.list(inner)
        val dirs = ArrayList<String>()
        val files = ArrayList<Entry>()
        for (e in list) {
            val name = e.fileName ?: continue
            if (name == "." || name == "..") continue
            val dir = e.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
            if (dir) dirs.add(name) else files.add(Entry(name, false, e.endOfFile))
        }
        dirs.sortBy { it.lowercase() }
        files.sortBy { it.name.lowercase() }
        return dirs to files
    }

    private fun shareNames(): List<String> {
        val s = open()
        val ipc = s.connectShare("IPC$") as? PipeShare
            ?: throw SmbException(Str.get(R.string.smb_err_shares))
        try {
            val pipe = ipc.open(
                "srvsvc",
                SMB2ImpersonationLevel.Impersonation,
                EnumSet.of(AccessMask.FILE_READ_DATA, AccessMask.FILE_WRITE_DATA),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                SMB2CreateDisposition.FILE_OPEN,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
            )
            try {
                val out = ByteArray(65536)
                val bind = SmbSrvsvc.bind(1)
                val n1 = pipe.ioctl(FSCTL_PIPE_TRANSCEIVE, true, bind, 0, bind.size, out, 0, out.size)
                // Ответ на привязку — bind_ack (12); иначе список шар не получить.
                if (n1 < 16 || (out[2].toInt() and 0xFF) != 12) {
                    throw SmbException(Str.get(R.string.smb_err_shares))
                }
                val req = SmbSrvsvc.shareEnum(2, hostValue)
                val n2 = pipe.ioctl(FSCTL_PIPE_TRANSCEIVE, true, req, 0, req.size, out, 0, out.size)
                return SmbSrvsvc.parseShares(out.copyOf(n2))
            } finally {
                Io.close { pipe.close() }
            }
        } finally {
            Io.close { ipc.close() }
        }
    }

    private fun shareOf(path: String): DiskShare = locate(path).first

    private fun locate(path: String): Pair<DiskShare, String> {
        val (name, inner) = SmbPaths.split(path)
        if (name.isEmpty()) throw SmbException(Str.get(R.string.smb_err_no_share_given))
        val cached = shares[name]
        if (cached != null) return cached to inner
        val sh = open().connectShare(name) as? DiskShare
            ?: throw SmbException(Str.get(R.string.smb_err_no_share, name))
        shares[name] = sh
        return sh to inner
    }

    private fun innerPath(path: String): String {
        val inner = SmbPaths.inner(path)
        if (inner.isEmpty()) throw SmbException(Str.get(R.string.smb_err_root_op))
        return inner
    }

    private fun innerName(inner: String): String {
        val cut = inner.lastIndexOf('\\')
        return if (cut < 0) inner else inner.substring(cut + 1)
    }

    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: SmbException) {
        throw e
    } catch (e: Exception) {
        close()
        throw SmbException(describe(e))
    }

    private class FileIn(private val f: SmbFile) : InputStream() {
        private val inp = f.inputStream
        override fun read(): Int = inp.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = inp.read(b, off, len)
        override fun close() {
            Io.close(inp)
            Io.close { f.close() }
        }
    }

    private class FileOut(private val f: SmbFile) : OutputStream() {
        private val out = f.outputStream
        override fun write(b: Int) = out.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun flush() = out.flush()
        override fun close() {
            Io.close(out)
            Io.close { f.close() }
        }
    }

    companion object {
        const val PORT = 445

        /** Код управления каналом: запись и чтение за один обмен (FSCTL_PIPE_TRANSCEIVE). */
        private const val FSCTL_PIPE_TRANSCEIVE = 0x0011C017L

        fun dialectName(d: SMB2Dialect?): String = when (d) {
            SMB2Dialect.SMB_3_1_1 -> "3.1.1"
            SMB2Dialect.SMB_3_0_2 -> "3.0.2"
            SMB2Dialect.SMB_3_0 -> "3.0"
            SMB2Dialect.SMB_2_1 -> "2.1"
            SMB2Dialect.SMB_2_0_2 -> "2.0.2"
            else -> ""
        }

        fun cipherName(c: SMB3EncryptionCipher?): String = when (c) {
            SMB3EncryptionCipher.AES_128_GCM -> "AES-128-GCM"
            SMB3EncryptionCipher.AES_128_CCM -> "AES-128-CCM"
            else -> ""
        }

        /** Текст ошибки SMB для пользователя. */
        fun describe(e: Throwable): String {
            val api = e as? SMBApiException
            if (api != null) {
                return when (api.status) {
                    NtStatus.STATUS_LOGON_FAILURE -> Str.get(R.string.smb_err_login)
                    NtStatus.STATUS_ACCESS_DENIED -> Str.get(R.string.smb_err_denied)
                    NtStatus.STATUS_BAD_NETWORK_NAME -> Str.get(R.string.smb_err_not_found)
                    NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND ->
                        Str.get(R.string.smb_err_not_found)
                    else -> Str.get(R.string.smb_err_other, api.message ?: api.status.name)
                }
            }
            if (e is SmbException) return e.message ?: Str.get(R.string.smb_err_connect)
            return Str.get(R.string.smb_err_connect)
        }
    }
}
