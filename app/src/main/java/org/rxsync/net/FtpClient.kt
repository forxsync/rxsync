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
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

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
    private val prompt: FingerprintPrompt? = null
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

    fun connect(host: String, port: Int) {
        this.host = host
        this.serverPort = port
        val s = Socket()
        s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
        s.soTimeout = READ_TIMEOUT
        socket = s
        input = BufferedInputStream(s.getInputStream())
        output = BufferedOutputStream(s.getOutputStream())
        val r = reply()
        if (r.code !in 200..299) throw IOException(r.text)
        if (ftps) startTls()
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
        if (t.code / 100 != 2) throw IOException(t.text)
    }

    fun cwd(path: String) {
        val r = command("CWD " + path.ifEmpty { "/" })
        if (r.code / 100 != 2) throw IOException(r.text)
    }

    /** Создать папку [path] (абсолютный путь от корня). */
    fun makeDir(path: String) {
        val r = command("MKD " + path)
        if (r.code / 100 != 2) throw IOException(r.text)
    }

    /** Полный листинг каталога: каталоги и файлы. */
    fun listEntries(path: String): List<Entry> {
        cwd(path)
        val out = ArrayList<Entry>()
        try {
            for (line in transfer("MLSD")) parseMlsx(line)?.let { out.add(it) }
            return out
        } catch (e: FtpException) {
            val unsupported = e.code == 500 || e.code == 501 || e.code == 502 || e.code == 504
            if (!unsupported) throw e
            out.clear()
        }
        for (line in transfer("LIST")) parseListLine(line)?.let { out.add(it) }
        return out
    }

    fun close() {
        try {
            val out = output
            if (out != null) {
                out.write("QUIT\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            }
        } catch (ignored: IOException) {
        }
        try {
            socket?.close()
        } catch (ignored: IOException) {
        }
        socket = null
        input = null
        output = null
    }

    // ---------- TLS ----------

    private fun startTls() {
        val r = command("AUTH TLS")
        if (r.code != 234) throw IOException("Сервер не поддерживает FTPS (ответ ${r.code})")

        val ctx = SSLContext.getInstance("TLS")
        var seen: String? = null
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}

            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
                val cert = chain?.firstOrNull() ?: throw java.security.cert.CertificateException("Нет сертификата")
                seen = sha256Hex(cert.encoded)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        ctx.init(null, arrayOf<TrustManager>(tm), SecureRandom())

        val plain = socket ?: throw IOException("Нет соединения")
        val ssl = ctx.socketFactory.createSocket(plain, host, plain.port, true) as SSLSocket
        ssl.useClientMode = true
        ssl.soTimeout = READ_TIMEOUT
        ssl.startHandshake()

        tlsProtocol = ssl.session.protocol
        tlsCipher = ssl.session.cipherSuite
        val fp = seen ?: throw IOException("Сервер не прислал сертификат")
        if (!expectedFingerprint.isNullOrEmpty()) {
            if (!expectedFingerprint.equals(fp, true)) {
                throw IOException(
                    "Сертификат сервера не совпадает с сохранённым. Если сервер заменён " +
                        "осознанно, сбрось доверие в профиле (блок «Сертификат сервера (FTPS)»)"
                )
            }
        } else {
            // Первое подключение: без явного согласия пользователя сертификат не принимаем.
            val ok = prompt?.confirmNew(host, serverPort, fp) ?: false
            if (!ok) throw IOException("Сертификат сервера не подтверждён — подключение отменено")
        }
        fingerprint = fp
        socket = ssl
        input = BufferedInputStream(ssl.inputStream)
        output = BufferedOutputStream(ssl.outputStream)

        val pbsz = command("PBSZ 0")
        if (pbsz.code / 100 != 2) throw IOException("FTPS: PBSZ отклонён (${pbsz.code})")
        val prot = command("PROT P")
        if (prot.code / 100 != 2) throw IOException("FTPS: сервер не разрешил шифрование данных (${prot.code})")
        dataEncrypted = true
    }

    // ---------- обмен ----------

    private fun reply(): Reply {
        val inp = input ?: throw IOException("Нет соединения")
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
        val out = output ?: throw IOException("Нет соединения")
        // Управляющие символы (в первую очередь перевод строки) недопустимы: иначе строка
        // разорвёт команду на две, и сервер выполнит подставленную (логин или путь профиля).
        if (line.any { it < ' ' || it == '\u007F' }) {
            throw IOException("Недопустимый символ в команде FTP")
        }
        out.write(line.toByteArray(Charsets.UTF_8))
        out.write(CRLF)
        out.flush()
        return reply()
    }

    /** Команда PASS: пароль кодируется в UTF-8 без создания строки, буфер затирается. */
    private fun commandPassword(pass: CharArray): Reply {
        val out = output ?: throw IOException("Нет соединения")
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
            throw IOException("Недопустимый символ в пароле FTP")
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
            if (b < 0) throw IOException("Соединение закрыто")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            // Слишком длинная строка ответа — сломанный или чужой сервер, не читаем дальше.
            if (buf.size() > MAX_LINE) throw IOException("Слишком длинная строка ответа FTP-сервера")
        }
        return String(buf.toByteArray(), Charsets.UTF_8)
    }

    // ---------- канал данных ----------

    private fun transfer(cmd: String): List<String> {
        val data = openData()
        val r = command(cmd)
        if (r.code != 150 && r.code != 125) {
            closeQuietly(data)
            throw FtpException(r.code, r.text)
        }
        val stream = protectData(data)
        val text: String = try {
            readAll(stream)
        } finally {
            closeQuietly(stream)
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
            closeQuietly(plain)
            throw IOException("Сертификат сервера не подтверждён — подключение отменено")
        }
        val ctx = SSLContext.getInstance("TLS")
        var seen: String? = null
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}

            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
                val cert = chain?.firstOrNull() ?: throw java.security.cert.CertificateException("Нет сертификата")
                seen = sha256Hex(cert.encoded)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        ctx.init(null, arrayOf<TrustManager>(tm), SecureRandom())
        val ssl = try {
            (ctx.socketFactory.createSocket(plain, host, plain.port, true) as SSLSocket).also {
                it.useClientMode = true
                it.soTimeout = DATA_TIMEOUT
                it.startHandshake()
            }
        } catch (e: Exception) {
            closeQuietly(plain)
            throw e
        }
        val fp = seen
        if (fp == null || !pinned.equals(fp, true)) {
            closeQuietly(ssl)
            throw IOException(
                "Сертификат канала данных не совпадает с сертификатом канала управления — подключение отменено"
            )
        }
        return ssl
    }

    private fun readAll(s: Socket): String {
        val out = ByteArrayOutputStream(4096)
        val inp = s.getInputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = inp.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_LISTING) throw IOException("Слишком большой листинг FTP-сервера")
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun openData(): Socket {
        var port = -1
        val p = command("PASV")
        if (p.code == 227) port = parsePasv(p.text)
        if (port <= 0) {
            val e = command("EPSV")
            if (e.code == 229) port = parseEpsv(e.text)
        }
        if (port <= 0) throw IOException("Не удалось открыть пассивное соединение")
        val d = Socket()
        // Адрес берём управляющего соединения: это работает и за NAT/пробросом портов.
        d.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
        d.soTimeout = DATA_TIMEOUT
        return d
    }

    private fun parsePasv(text: String): Int {
        val a = text.indexOf('(')
        val b = text.lastIndexOf(')')
        if (a < 0 || b <= a) return -1
        val parts = text.substring(a + 1, b).split(',')
        if (parts.size < 6) return -1
        val hi = parts[4].trim().toIntOrNull() ?: return -1
        val lo = parts[5].trim().toIntOrNull() ?: return -1
        return hi * 256 + lo
    }

    private fun parseEpsv(text: String): Int {
        val a = text.indexOf("|||")
        if (a < 0) return -1
        val b = text.indexOf('|', a + 3)
        if (b < 0) return -1
        return text.substring(a + 3, b).toIntOrNull() ?: -1
    }

    private fun closeQuietly(c: java.io.Closeable) {
        try {
            c.close()
        } catch (ignored: IOException) {
        }
    }

    // ---------- разбор листингов ----------

    private fun parseMlsx(line: String): Entry? {
        val sp = line.indexOf(' ')
        if (sp <= 0) return null
        val facts = line.substring(0, sp).lowercase()
        val name = line.substring(sp + 1).trim()
        if (name.isEmpty() || name == "." || name == "..") return null
        val e = Entry()
        e.name = name
        val type = fact(facts, "type")
        if (type == "cdir" || type == "pdir") return null
        e.dir = type == "dir"
        fact(facts, "size")?.toLongOrNull()?.let { e.size = it }
        return e
    }

    private fun fact(facts: String, key: String): String? {
        for (part in facts.split(';')) {
            val eq = part.indexOf('=')
            if (eq > 0 && part.substring(0, eq).trim() == key) return part.substring(eq + 1).trim()
        }
        return null
    }

    private fun parseListLine(line: String): Entry? {
        val t = line.trimEnd()
        if (t.isEmpty()) return null
        return parseUnixLine(t) ?: parseDosLine(t)
    }

    private fun parseUnixLine(t: String): Entry? {
        val c = t[0]
        if (c != 'd' && c != '-' && c != 'l') return null
        // perms links owner group size month day time|year name
        val fields = ArrayList<String>(8)
        var i = 0
        while (fields.size < 8 && i < t.length) {
            while (i < t.length && t[i] == ' ') i++
            if (i >= t.length) break
            val start = i
            while (i < t.length && t[i] != ' ') i++
            fields.add(t.substring(start, i))
        }
        if (fields.size < 8) return null
        var name = t.substring(i).trim()
        if (c == 'l') {
            val arrow = name.indexOf(" -> ")
            if (arrow > 0) name = name.substring(0, arrow)
        }
        if (name.isEmpty() || name == "." || name == "..") return null
        val e = Entry()
        e.name = name
        e.dir = c == 'd'
        e.size = fields[4].toLongOrNull() ?: -1L
        return e
    }

    private fun parseDosLine(t: String): Entry? {
        val m = DOS_LINE.matchEntire(t) ?: return null
        val name = m.groupValues[2].trim()
        if (name.isEmpty() || name == "." || name == "..") return null
        val e = Entry()
        e.name = name
        val kind = m.groupValues[1]
        if (kind.equals("<DIR>", true)) {
            e.dir = true
        } else {
            e.dir = false
            e.size = kind.toLongOrNull() ?: -1L
        }
        return e
    }

    companion object {
        private val CRLF = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
        private val DOS_LINE = Regex("^\\d\\d-\\d\\d-\\d\\d\\s+\\d\\d:\\d\\d(?::\\d\\d)?(?:\\s*[AP]M)?\\s+(<DIR>|\\d+)\\s+(.+)$", RegexOption.IGNORE_CASE)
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
