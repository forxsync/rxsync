package org.rxsync.ops

import java.io.InputStream
import java.io.OutputStream
import java.util.Arrays
import org.rxsync.app.R
import org.rxsync.net.FtpClient
import org.rxsync.net.FtpLs
import org.rxsync.ui.Str
import org.rxsync.util.Io

/**
 * Файловые операции на стороне FTP/FTPS: одно соединение на всё задание.
 *
 * Параметры входа — как у окна обзора: адрес, порт, логин и отпечаток сертификата FTPS
 * (TOFU, как в [FtpLs]). Пароль не хранится, а читается из [password] только на вход
 * и сразу затирается. Отпечаток после первого подключения — в [fingerprint].
 */
class FtpOps(
    host: String?,
    port: Int,
    private val user: String,
    private val secure: Boolean,
    knownFingerprint: String?,
    private val prompt: FtpClient.FingerprintPrompt?,
    private val password: () -> CharArray,
    private val legacyOnly: Boolean = false
) : FileOps {

    private val hostValue = FtpLs.normalizeHost(host)
    private val portValue = if (port > 0) port else 21
    private var client: FtpClient? = null

    /** Отпечаток сертификата FTPS после подключения (для сохранения в профиль). */
    var fingerprint: String? = knownFingerprint
        private set

    private fun open(): FtpClient {
        client?.let { return it }
        if (hostValue.isEmpty()) throw OpsException(Str.get(R.string.srv_err_no_server))
        val pass = password()
        val c = FtpClient(secure, fingerprint, prompt, legacyOnly)
        try {
            c.connect(hostValue, portValue)
            c.login(user, pass)
        } catch (e: Exception) {
            Io.close { c.close() }
            throw OpsException(FtpLs.describe(e))
        } finally {
            Arrays.fill(pass, '\u0000')
        }
        client = c
        fingerprint = c.fingerprint ?: fingerprint
        return c
    }

    /** Действие с соединением; ошибка — [OpsException] с текстом для пользователя. */
    private inline fun <T> act(block: (FtpClient) -> T): T {
        val c = open()
        return try {
            block(c)
        } catch (e: Exception) {
            throw OpsException(FtpLs.describe(e))
        }
    }

    /** Один канал управления FTP: чтение и запись одновременно невозможны. */
    override val dualStreams: Boolean get() = false

    /** Путь на сервере — всегда от корня, без хвостовой косой черты. */
    private fun at(path: String): String {
        val p = OpsPath.trim(path)
        return if (p.startsWith("/")) p else "/$p"
    }

    override fun list(path: String): List<OpsEntry> = act { c ->
        c.listEntries(at(path)).map { OpsEntry(it.name, it.dir, if (it.dir) -1L else it.size) }
    }

    override fun stat(path: String): OpsEntry? {
        val p = at(path)
        if (p == "/") return OpsEntry("/", true, -1L)
        val name = OpsPath.name(p)
        return list(OpsPath.parent(p)).firstOrNull { it.name == name }
    }

    override fun mkdir(path: String) {
        act { it.makeDir(at(path)) }
    }

    override fun delete(path: String, dir: Boolean) {
        act { it.delete(at(path), dir) }
    }

    override fun rename(from: String, to: String) {
        act { it.rename(at(from), at(to)) }
    }

    override fun openRead(path: String): InputStream = act { it.openRead(at(path)) }

    override fun openWrite(path: String): OutputStream = act { it.openWrite(at(path)) }

    override fun close() {
        val c = client
        client = null
        if (c != null) Io.close { c.close() }
    }
}
