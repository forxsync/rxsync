package org.rxsync.net

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import org.bouncycastle.jsse.BCExtendedSSLSession
import org.bouncycastle.jsse.BCSSLSocket
import org.bouncycastle.tls.AlertDescription
import org.bouncycastle.tls.TlsFatalAlert
import org.bouncycastle.tls.TlsFatalAlertReceived
import org.bouncycastle.tls.TlsNoCloseNotifyException
import org.rxsync.data.Diag
import org.rxsync.util.Io

/**
 * Небольшой FTP/FTPS-клиент только для просмотра каталогов.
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

    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private var host: String = ""
    private var serverPort: Int = 21
    private var dataEncrypted: Boolean = false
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
        openControl()
        if (!ftps) return
        // Режим совместимости: только устаревшие TLS 1.1/1.0 — современные не предлагаются.
        // Иначе только TLS 1.3/1.2; старый сервер получит понятную ошибку с подсказкой.
        tlsProtocols = if (legacyOnly) FtpTls.LEGACY else FtpTls.MODERN
        try {
            startTls()
        } catch (e: Exception) {
            if (!legacyOnly && needsLegacy(e)) {
                val msg = org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_legacy_needed)
                throw IOException(msg.ifEmpty { "Server does not support TLS 1.2/1.3 (enable compatibility mode)" })
            }
            if (legacyOnly && handshakeRejected(e)) {
                val msg = org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_legacy_rejected)
                throw IOException(
                    msg.ifEmpty { "The server did not accept the outdated TLS 1.0/1.1 (turn off compatibility mode)" } +
                        " (" + causeText(e) + ")"
                )
            }
            throw e
        }
    }

    /** TCP-соединение с сервером и приветствие 220. */
    private fun openControl() {
        val s = Socket()
        s.connect(InetSocketAddress(host, serverPort), CONNECT_TIMEOUT)
        s.soTimeout = READ_TIMEOUT
        socket = s
        input = BufferedInputStream(s.getInputStream())
        output = BufferedOutputStream(s.getOutputStream())
        val r = reply()
        if (r.code !in 200..299) throw IOException(r.text)
    }

    /**
     * Рукопожашение TLS не состоялось по вине выбранной версии или шифров: alert
     * (в том числе internal_error — так отвечает OpenSSL на неподдерживаемую версию)
     * или ошибка рукопожатия JSSE. В режиме совместимости это значит, что сервер
     * устаревшие TLS 1.0/1.1 не принимает. Обрыв соединения — не повод так считать.
     */
    private fun handshakeRejected(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            if (t is SSLHandshakeException || t is TlsFatalAlertReceived || t is TlsFatalAlert) return true
            t = t.cause
        }
        return false
    }

    /** Краткая причина для сообщения: класс и текст последнего звена цепочки причин. */
    private fun causeText(e: Throwable): String {
        var t: Throwable = e
        while (t.cause != null && t.cause !== t) t = t.cause!!
        val cls = t.javaClass.simpleName.ifEmpty { t.javaClass.name.substringAfterLast('.') }
        val m = t.message?.trim()?.replace(Regex("\\s+"), " ")
        val s = if (m.isNullOrEmpty()) cls else "$cls: $m"
        return if (s.length > 140) s.take(140) + "…" else s
    }

    /**
     * Сервер ответил TLS-alert'ом о неподходящей версии или не выбрал параметры:
     * имеет смысл повторить с TLS 1.1/1.0. Обрыв связи и прочие ошибки — не повод.
     */
    private fun needsLegacy(e: Throwable): Boolean {
        var t: Throwable? = e
        var alert = false
        while (t != null) {
            if (t is TlsFatalAlertReceived || t is TlsFatalAlert) {
                val d = (t as? TlsFatalAlertReceived)?.alertDescription ?: (t as TlsFatalAlert).alertDescription
                if (d == AlertDescription.protocol_version || d == AlertDescription.handshake_failure ||
                    d == AlertDescription.insufficient_security
                ) {
                    alert = true
                }
            }
            t = t.cause
        }
        return alert || e is SSLHandshakeException && e.message?.contains("protocol", ignoreCase = true) == true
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
        var r = command("USER " + u)
        if (r.code == 331 || r.code == 332) {
            r = if (anon && pass.isEmpty()) commandPassword(ANON_PASS.toCharArray())
            else commandPassword(pass)
        }
        // Отказ на USER/PASS (530 — неверный логин или пароль, 430 — нет ресурса для
        // входа, 503 — команда не по порядку) — это отказ входа, а не общий сбой.
        if (r.code == 530 || r.code == 503 || r.code == 430) {
            throw FtpException(r.code, lastLine(r.text))
        }
        if (r.code != 230 && r.code != 202 && r.code != 200) throw IOException(r.text)
        val t = command("TYPE I")
        if (t.code / 100 != 2) {
            // Ответ сервера — только в журнал диагностики: в сообщение пользователю
            // идёт свой текст с кодом, без сырой строки сервера.
            Diag.warn("FtpClient", IOException("TYPE I: ответ сервера " + t.text))
            val msg = org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_type, t.code)
            throw IOException(msg.ifEmpty { "The server did not set binary transfer mode (TYPE I), reply ${t.code}" })
        }
    }

    fun cwd(path: String) {
        val r = command("CWD " + path.ifEmpty { "/" })
        if (r.code / 100 != 2) throw FtpException(r.code, r.text)
    }

    /** Создать папку [path] (абсолютный путь от корня). */
    fun makeDir(path: String) {
        val r = command("MKD " + path)
        if (r.code / 100 != 2) throw FtpException(r.code, r.text)
    }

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
                for (line in transfer("MLSD $p")) FtpParsers.parseMlsx(line)?.let { out.add(it) }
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
            for (line in transfer("LIST")) FtpParsers.parseListLine(line)?.let { out.add(it) }
            return out
        }
        try {
            for (line in transfer("MLSD")) FtpParsers.parseMlsx(line)?.let { out.add(it) }
            mlsdSupported[key] = true
            return out
        } catch (e: FtpException) {
            if (!unsupported(e)) throw e
            mlsdSupported[key] = false
            out.clear()
        }
        for (line in transfer("LIST")) FtpParsers.parseListLine(line)?.let { out.add(it) }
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
        try {
            val out = output
            if (out != null) {
                out.write("QUIT\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            }
        } catch (ignored: IOException) {
            // Прощание с сервером: соединение всё равно закрывается.
        }
        Io.close(socket)
        socket = null
        input = null
        output = null
    }

    // ---------- TLS ----------

    private fun startTls() {
        val r = command("AUTH TLS")
        if (r.code != 234) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_ftps, r.code))

        val ctx = tlsContext ?: FtpTls.sharedContext(legacyOnly).also { tlsContext = it }
        val plain = socket ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_conn))
        val ssl = ctx.socketFactory.createSocket(plain, host, plain.port, true) as SSLSocket
        ssl.useClientMode = true
        ssl.soTimeout = READ_TIMEOUT
        ssl.enabledProtocols = tlsProtocols
        ssl.startHandshake()

        tlsProtocol = ssl.session.protocol
        tlsCipher = ssl.session.cipherSuite
        controlSession = (ssl as? BCSSLSocket)?.getBCSession()
        // Отпечаток берётся из сессии: при возобновлении сессии (канал данных)
        // проверяющий сертификат повторно не вызывается.
        val fp = sessionFingerprint(ssl) ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_server_cert))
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
        socket = ssl
        input = BufferedInputStream(ssl.inputStream)
        output = BufferedOutputStream(ssl.outputStream)

        val pbsz = command("PBSZ 0")
        if (pbsz.code / 100 != 2) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_pbsz, pbsz.code))
        val prot = command("PROT P")
        if (prot.code / 100 != 2) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_prot, prot.code))
        dataEncrypted = true
    }

    // ---------- обмен ----------

    private fun reply(): Reply {
        val inp = input ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_conn))
        val all = StringBuilder()
        while (true) {
            val line = readLine(inp)
            all.append(line).append('\n')
            if (line.length >= 4 && line[0].isDigit() && line[1].isDigit() &&
                line[2].isDigit() && line[3] == ' '
            ) {
                return Reply(line.substring(0, 3).toInt(), all.toString().trim())
            }
            if (line.length == 3 && line.all { it.isDigit() }) {
                return Reply(line.toInt(), all.toString().trim())
            }
        }
    }

    private fun command(line: String): Reply {
        val out = output ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_conn))
        // Управляющие символы (в первую очередь перевод строки) недопустимы: иначе строка
        // разорвёт команду на две, и сервер выполнит подставленную (логин или путь профиля).
        if (line.any { it < ' ' || it == '\u007F' }) {
            throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_bad_cmd_char))
        }
        out.write(line.toByteArray(Charsets.UTF_8))
        out.write(CRLF)
        out.flush()
        return reply()
    }

    /** Команда PASS: пароль кодируется в UTF-8 без создания строки, буфер затирается. */
    private fun commandPassword(pass: CharArray): Reply {
        val out = output ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_conn))
        val enc = Charsets.UTF_8.newEncoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE)
        val cb = java.nio.CharBuffer.wrap(pass)
        val bb = java.nio.ByteBuffer.allocate(pass.size * 4 + 8)
        enc.encode(cb, bb, true)
        enc.flush(bb)
        bb.flip()
        val bytes = ByteArray(bb.remaining())
        bb.get(bytes)
        // Управляющие символы в пароле тоже разорвали бы команду PASS.
        if (bytes.any { it.toInt() and 0xFF < 0x20 || it.toInt() == 0x7F }) {
            java.util.Arrays.fill(bytes, 0.toByte())
            if (bb.hasArray()) java.util.Arrays.fill(bb.array(), 0.toByte())
            throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_bad_pass_char))
        }
        out.write("PASS ".toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        java.util.Arrays.fill(bytes, 0.toByte())
        if (bb.hasArray()) java.util.Arrays.fill(bb.array(), 0.toByte())
        out.write(CRLF)
        out.flush()
        return reply()
    }

    private fun readLine(inp: InputStream): String {
        val buf = ByteArrayOutputStream(64)
        while (true) {
            val b = inp.read()
            if (b < 0) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_closed))
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            // Слишком длинная строка ответа — сломанный или чужой сервер, не читаем дальше.
            if (buf.size() > MAX_LINE) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_long_line))
        }
        return String(buf.toByteArray(), Charsets.UTF_8)
    }

    // ---------- канал данных ----------

    private fun transfer(cmd: String): List<String> {
        val data = openData()
        val r = command(cmd)
        if (r.code != 150 && r.code != 125) {
            Io.close(data)
            throw FtpException(r.code, r.text)
        }
        val stream = protectData(data)
        val text: String = try {
            readAll(stream)
        } finally {
            Io.close(stream)
        }
        val fin = reply()
        if (fin.code !in 200..299) throw FtpException(fin.code, fin.text)
        return text.split('\n')
    }

    private fun protectData(plain: Socket): Socket {
        if (!dataEncrypted) return plain
        // Канал данных сверяем с отпечатком сертификата, закреплённым на канале управления:
        // подменить канал данных другим сервером (MITM) не выйдет.
        val pinned = fingerprint
        if (pinned.isNullOrEmpty()) {
            Io.close(plain)
            throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_not_confirmed))
        }
        val ctx = tlsContext ?: FtpTls.sharedContext(legacyOnly).also { tlsContext = it }
        val ssl = try {
            // Имя и порт в createSocket — это «адрес сервера» для поиска сессии в кэше
            // контекста: указываем канал управления (host:serverPort), тогда канал данных
            // с того же адреса возобновляет его TLS-сессию (require_ssl_reuse в vsftpd).
            (ctx.socketFactory.createSocket(plain, host, serverPort, true) as SSLSocket).also {
                it.useClientMode = true
                it.soTimeout = DATA_TIMEOUT
                // BCJSSE ищет сессию для возобновления по адресу сокета, а у канала данных
                // адрес свой (порт PASV), поэтому сессию канала управления передаём явно.
                val sess = controlSession
                if (sess != null) (it as? BCSSLSocket)?.setBCSessionToResume(sess)
                // Те же версии, что на канале управления: иначе сессия не возобновится.
                it.enabledProtocols = tlsProtocols
                it.startHandshake()
            }
        } catch (e: Exception) {
            Io.close(plain)
            throw e
        }
        val fp = sessionFingerprint(ssl)
        if (fp == null || !pinned.equals(fp, true)) {
            Io.close(ssl)
            throw IOException(
                org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_data_cert)
            )
        }
        return ssl
    }

    /** Отпечаток SHA-256 сертификата сервера из сессии TLS (есть и у возобновлённой). */
    private fun sessionFingerprint(ssl: SSLSocket): String? = try {
        val cert = ssl.session.peerCertificates.firstOrNull() as? X509Certificate
        cert?.let { sha256Hex(it.encoded) }
    } catch (e: Exception) {
        null
    }

    private fun readAll(s: Socket): String {
        val out = ByteArrayOutputStream(4096)
        val inp = s.getInputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = try {
                inp.read(buf)
            } catch (e: TlsNoCloseNotifyException) {
                // Сервер закрыл канал данных без close_notify: данные уже получены.
                break
            }
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_LISTING) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_big_listing))
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun openData(): Socket {
        var port = -1
        val p = command("PASV")
        if (p.code == 227) port = FtpParsers.parsePasv(p.text)
        if (port <= 0) {
            val e = command("EPSV")
            if (e.code == 229) port = FtpParsers.parseEpsv(e.text)
        }
        if (port <= 0) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_passive))
        val d = Socket()
        // Адрес берём управляющего соединения: это работает и за NAT/пробросом портов.
        d.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
        d.soTimeout = DATA_TIMEOUT
        return d
    }

    companion object {
        private val CRLF = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
        /** Поддержка MLSD по серверам «host:port»: ответ сервера запоминается на время запуска. */
        private val mlsdSupported = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        /** Принимает ли сервер путь в команде MLSD (если нет — листинг с CWD). */
        private val mlsdPathOk = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        /** Предел строки ответа сервера и объёма листинга — защита от вредного/сломанного сервера. */
        private const val MAX_LINE = 8 * 1024
        private const val MAX_LISTING = 64 * 1024 * 1024
        private const val CONNECT_TIMEOUT = 12000
        private const val READ_TIMEOUT = 20000
        private const val DATA_TIMEOUT = 30000
        /** Условный пароль для анонимного входа, когда пароль не задан (RFC 1635: адрес почты). */
        private const val ANON_PASS = "rxsync@example.org"

        /** Последняя строка ответа сервера (в ней код и причина; приветствие и 331 не нужны). */
        private fun lastLine(text: String): String {
            val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            return lines.lastOrNull() ?: text.trim()
        }

        private fun sha256Hex(data: ByteArray): String {
            val d = MessageDigest.getInstance("SHA-256").digest(data)
            val sb = StringBuilder(d.size * 2)
            for (b in d) {
                sb.append(String.format("%02x", b.toInt() and 0xFF))
            }
            return sb.toString()
        }
    }
}
