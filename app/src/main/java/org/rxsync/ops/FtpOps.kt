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
 * Файловые операции на стороне FTP/FTPS: одно соединение на всё задание. Пароль не
 * хранится, а читается из [password] только на вход; отпечаток сертификата — в [fingerprint].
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

    /** Кэш последнего листинга: [stat] по файлам одной папки не шлёт MLSD на каждый. */
    private var cachePath: String? = null
    private var cacheList: List<OpsEntry> = emptyList()

    /**
     * Действие с соединением; ошибка — [OpsException] с текстом для пользователя. После
     * ошибки соединение закрывается: канал мог остаться несогласованным, а следующее
     * действие откроет новое.
     */
    private inline fun <T> act(block: (FtpClient) -> T): T {
        val c = open()
        return try {
            block(c)
        } catch (e: Exception) {
            close()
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

    override fun list(path: String): List<OpsEntry> {
        val p = at(path)
        val out = act { c ->
            c.listEntries(p).map { OpsEntry(it.name, it.dir, if (it.dir) -1L else it.size) }
        }
        cachePath = p
        cacheList = out
        return out
    }

    override fun stat(path: String): OpsEntry? {
        val p = at(path)
        if (p == "/") return OpsEntry("/", true, -1L)
        val parent = OpsPath.parent(p)
        val name = OpsPath.name(p)
        // Листинг папки — один раз: вставка N файлов в неё не шлёт MLSD на каждый.
        val list = if (cachePath == parent) cacheList else list(parent)
        return list.firstOrNull { it.name == name }
    }

    override fun mkdir(path: String) {
        dropCache()
        act { it.makeDir(at(path)) }
    }

    override fun delete(path: String, dir: Boolean) {
        dropCache()
        act { it.delete(at(path), dir) }
    }

    override fun rename(from: String, to: String) {
        dropCache()
        act { it.rename(at(from), at(to)) }
    }

    override fun openRead(path: String): InputStream = act { it.openRead(at(path)) }

    override fun openWrite(path: String): OutputStream {
        dropCache()
        return act { it.openWrite(at(path)) }
    }

    /** Листинг изменился (или мог измениться): кэш сбрасывается. */
    private fun dropCache() {
        cachePath = null
        cacheList = emptyList()
    }

    override fun close() {
        dropCache()
        val c = client
        client = null
        if (c != null) Io.close { c.close() }
    }
}
