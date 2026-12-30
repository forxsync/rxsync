package org.rxsync.net

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import org.bouncycastle.jsse.BCExtendedSSLSession
import org.bouncycastle.jsse.BCSSLSocket
import org.rxsync.data.Diag

/**
 * Небольшой FTP/FTPS-клиент: просмотр каталогов, удаление и переименование,
 * чтение и запись файлов.
 *
 * Обычный FTP: пассивный режим (PASV, затем EPSV), листинг MLSD с откатом на LIST.
 * FTPS — явный режим (AUTH TLS, FTPES): после приветствия канал управления переводится
 * на TLS, затем PBSZ 0 и PROT P — шифруется и канал данных.
 *
 * Сертификат сервера проверяется по отпечатку SHA-256 (TOFU): при первом подключении
 * отпечаток показывается пользователю через [prompt] и только после согласия
 * возвращается в [fingerprint] и сохраняется в профиле; при следующих подключениях
 * он должен совпадать. Пароль передаётся в [login] массивом символов и не
 * превращается в строку.
 *
 * Обмен с сервером по каналу управления — в [FtpWire], канал данных — в [FtpData],
 * разбор ошибок рукопожатия и отпечаток сертификата — в [FtpTlsSupport].
 */
class FtpClient(
    private val ftps: Boolean,
    private val expectedFingerprint: String?,
    private val prompt: FingerprintPrompt? = null,
    /** Режим совместимости: для FTPS предлагать только устаревшие TLS 1.1/1.0. */
    private val legacyOnly: Boolean = false
) {

    /** Подтверждение сертификата нового FTPS-сервера (первое подключение). */
    interface FingerprintPrompt {
        fun confirmNew(host: String, port: Int, fingerprint: String): Boolean
    }

    class Reply(val code: Int, val text: String)

    class Entry {
        var name: String = ""
        var dir: Boolean = false
        var size: Long = -1L
    }

    class FtpException(val code: Int, message: String) : IOException(message)

    /** Отпечаток SHA-256 сертификата сервера (hex), полученный при подключении. */
    var fingerprint: String? = null
        private set

    /** Параметры согласованного TLS-соединения (только для FTPS): протокол и шифр. */
    var tlsProtocol: String? = null
        private set
    var tlsCipher: String? = null
        private set

    private val wire = FtpWire()
    private val data = FtpData(wire, legacyOnly)
    private var host: String = ""
    private var serverPort: Int = 21
    /** Контекст TLS на соединение: канал данных возобновляет сессию канала управления. */
    private var tlsContext: SSLContext? = null
    /** Версии TLS, предложенные при подключении: современные или устаревшие. */
    private var tlsProtocols: Array<String> = FtpTls.MODERN
    /** Сессия канала управления: её же возобновляет канал данных (BCJSSE, TLS 1.2). */
    private var controlSession: BCExtendedSSLSession? = null

    fun connect(host: String, port: Int) {
        this.host = host
        this.serverPort = port
        tlsContext = null
        data.host = host
        data.serverPort = port
        wire.open(host, serverPort)
        if (!ftps) return
        // Режим совместимости: только устаревшие TLS 1.1/1.0 — современные не предлагаются.
        // Иначе только TLS 1.3/1.2; старый сервер получит понятную ошибку с подсказкой.
        tlsProtocols = if (legacyOnly) FtpTls.LEGACY else FtpTls.MODERN
        data.protocols = tlsProtocols
        try {
            startTls()
        } catch (e: Exception) {
            if (!legacyOnly && FtpTlsSupport.needsLegacy(e)) {
                val msg = org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_legacy_needed)
                throw IOException(msg.ifEmpty { "Server does not support TLS 1.2/1.3 (enable compatibility mode)" })
            }
            if (legacyOnly && FtpTlsSupport.handshakeRejected(e)) {
                val msg = org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_legacy_rejected)
                throw IOException(
                    msg.ifEmpty { "The server did not accept the outdated TLS 1.0/1.1 (turn off compatibility mode)" } +
                        " (" + FtpTlsSupport.causeText(e) + ")"
                )
            }
            throw e
        }
    }

    /**
     * Вход: USER/PASS. Пустой логин — анонимный доступ (RFC 1635): имя «anonymous»,
     * паролем принято считать адрес почты, поэтому пустой пароль заменяется условным.
     */
    fun login(user: String, pass: CharArray) {
        val given = user.trim()
        val anon = given.isEmpty() || given.equals("anonymous", ignoreCase = true) ||
            given.equals("ftp", ignoreCase = true)
        val u = given.ifEmpty { "anonymous" }
        var r = wire.command("USER " + u)
        if (r.code == 331 || r.code == 332) {
            r = if (anon && pass.isEmpty()) wire.commandPassword(ANON_PASS.toCharArray())
            else wire.commandPassword(pass)
        }
        // Отказ на USER/PASS (530 — неверный логин или пароль, 430 — нет ресурса для
        // входа, 503 — команда не по порядку) — это отказ входа, а не общий сбой.
        if (r.code == 530 || r.code == 503 || r.code == 430) {
            throw FtpException(r.code, lastLine(r.text))
        }
        if (r.code != 230 && r.code != 202 && r.code != 200) throw IOException(r.text)
        val t = wire.command("TYPE I")
        if (t.code / 100 != 2) {
            // Ответ сервера — только в журнал диагностики: в сообщение пользователю
            // идёт свой текст с кодом, без сырой строки сервера.
            Diag.warn("FtpClient", IOException("TYPE I: ответ сервера " + t.text))
            val msg = org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_type, t.code)
            throw IOException(msg.ifEmpty { "The server did not set binary transfer mode (TYPE I), reply ${t.code}" })
        }
    }

    fun cwd(path: String) {
        val r = wire.command("CWD " + path.ifEmpty { "/" })
        if (r.code / 100 != 2) throw FtpException(r.code, r.text)
    }

    /** Создать папку [path] (абсолютный путь от корня). */
    fun makeDir(path: String) {
        val r = wire.command("MKD " + path)
        if (r.code / 100 != 2) throw FtpException(r.code, r.text)
    }

    /** Удалить файл ([dir] = false) или пустую папку ([dir] = true). */
    fun delete(path: String, dir: Boolean) {
        val r = wire.command((if (dir) "RMD " else "DELE ") + path)
        if (r.code / 100 != 2) throw FtpException(r.code, r.text)
    }

    /** Переименовать [from] в [to] (RNFR, затем RNTO). */
    fun rename(from: String, to: String) {
        val a = wire.command("RNFR " + from)
        if (a.code != 350) throw FtpException(a.code, a.text)
        val b = wire.command("RNTO " + to)
        if (b.code / 100 != 2) throw FtpException(b.code, b.text)
    }

    /** Чтение файла [path] (RETR): поток данных; закрытие потока читает итоговый ответ. */
    fun openRead(path: String): InputStream = data.receive("RETR " + path)

    /** Запись файла [path] (STOR): поток данных; закрытие потока читает итоговый ответ. */
    fun openWrite(path: String): OutputStream = data.send("STOR " + path)

    /** Полный листинг каталога: каталоги и файлы. */
    fun listEntries(path: String): List<Entry> {
        val p = path.ifEmpty { "/" }
        val out = ArrayList<Entry>()
        // Сервер без MLSD (старый ProFTPD, часть NAS) и сервер, не принимающий путь
        // в MLSD: запоминаем на время запуска, чтобы каждый раз не открывать лишнее
        // соединение данных на ответ 500.
        val key = "${host.lowercase()}:$serverPort"
        // Листинг с путём в самой команде (RFC 3659): отдельный CWD не нужен — на один
        // круг к серверу меньше. Если сервер путь в MLSD не принимает (500–504),
        // дальше работаем по-старому: CWD, затем MLSD или LIST без пути.
        if (mlsdSupported[key] != false && mlsdPathOk[key] != false) {
            try {
                for (line in data.transfer("MLSD $p")) FtpParsers.parseMlsx(line)?.let { out.add(it) }
                mlsdSupported[key] = true
                return out
            } catch (e: FtpException) {
                if (!unsupported(e)) throw e
                mlsdPathOk[key] = false
                out.clear()
            }
        }
        cwd(p)
        if (mlsdSupported[key] == false) {
            for (line in data.transfer("LIST")) FtpParsers.parseListLine(line)?.let { out.add(it) }
            return out
        }
        try {
            for (line in data.transfer("MLSD")) FtpParsers.parseMlsx(line)?.let { out.add(it) }
            mlsdSupported[key] = true
            return out
        } catch (e: FtpException) {
            if (!unsupported(e)) throw e
            mlsdSupported[key] = false
            out.clear()
        }
        for (line in data.transfer("LIST")) FtpParsers.parseListLine(line)?.let { out.add(it) }
        return out
    }

    /**
     * Ответ на команду листинга: команда не поддерживается или не принят её аргумент.
     * 550 — отказ в доступе к именованному аргументу (MLSD с путём): для неё тоже
     * откатываемся на листинг без пути или без MLSD.
     */
    private fun unsupported(e: FtpException): Boolean =
        e.code == 500 || e.code == 501 || e.code == 502 || e.code == 504 || e.code == 550

    fun close() {
        wire.close()
    }

    // ---------- TLS ----------

    private fun startTls() {
        val r = wire.command("AUTH TLS")
        if (r.code != 234) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_ftps, r.code))

        val ctx = tlsContext ?: FtpTls.sharedContext(legacyOnly).also { tlsContext = it }
        val plain = wire.socket() ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_conn))
        val ssl = ctx.socketFactory.createSocket(plain, host, plain.port, true) as SSLSocket
        ssl.useClientMode = true
        ssl.soTimeout = FtpWire.READ_TIMEOUT
        ssl.enabledProtocols = tlsProtocols
        ssl.startHandshake()

        tlsProtocol = ssl.session.protocol
        tlsCipher = ssl.session.cipherSuite
        controlSession = (ssl as? BCSSLSocket)?.getBCSession()
        // Отпечаток берётся из сессии: при возобновлении сессии (канал данных)
        // проверяющий сертификат повторно не вызывается.
        val fp = FtpTlsSupport.sessionFingerprint(ssl) ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_server_cert))
        if (!expectedFingerprint.isNullOrEmpty()) {
            if (!expectedFingerprint.equals(fp, true)) {
                throw IOException(
org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_cert_changed)
                )
            }
        } else {
            // Первое подключение: без явного согласия пользователя сертификат не принимаем.
            val ok = prompt?.confirmNew(host, serverPort, fp) ?: false
            if (!ok) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_not_confirmed))
        }
        fingerprint = fp
        data.pinned = fp
        data.controlSession = controlSession
        wire.promote(ssl)

        val pbsz = wire.command("PBSZ 0")
        if (pbsz.code / 100 != 2) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_pbsz, pbsz.code))
        val prot = wire.command("PROT P")
        if (prot.code / 100 != 2) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_prot, prot.code))
        data.encrypted = true
    }

    companion object {
        /** Поддержка MLSD по серверам «host:port»: ответ сервера запоминается на время запуска. */
        private val mlsdSupported = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        /** Принимает ли сервер путь в команде MLSD (если нет — листинг с CWD). */
        private val mlsdPathOk = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        /** Условный пароль для анонимного входа, когда пароль не задан (RFC 1635: адрес почты). */
        private const val ANON_PASS = "rxsync@example.org"

        /** Последняя строка ответа сервера (в ней код и причина; приветствие и 331 не нужны). */
        private fun lastLine(text: String): String {
            val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            return lines.lastOrNull() ?: text.trim()
        }
    }
}
