package org.rxsync.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import org.bouncycastle.jsse.BCExtendedSSLSession
import org.bouncycastle.jsse.BCSSLSocket
import org.bouncycastle.tls.TlsNoCloseNotifyException
import org.rxsync.util.Io

/**
 * Канал данных FTP/FTPS: пассивное соединение (PASV, затем EPSV), шифрование канала
 * при PROT P с проверкой отпечатка сертификата и возобновлением TLS-сессии канала
 * управления, чтение листинга. Команды идут через канал управления [FtpWire].
 */
internal class FtpData(
    private val wire: FtpWire,
    private val legacyOnly: Boolean
) {

    /** Адрес сервера и порт канала управления (PASV/EPSV, возобновление сессии TLS). */
    var host: String = ""
    var serverPort: Int = 21

    /** Канал данных шифруется (FTPS: после PROT P). */
    var encrypted: Boolean = false
    /** Отпечаток SHA-256 сертификата, закреплённый на канале управления. */
    var pinned: String? = null
    /** Сессия канала управления: её же возобновляет канал данных (BCJSSE, TLS 1.2). */
    var controlSession: BCExtendedSSLSession? = null
    /** Версии TLS канала управления: канал данных предлагает те же, иначе сессия не возобновится. */
    var protocols: Array<String> = FtpTls.MODERN

    /** Листинг по команде [cmd] (MLSD, LIST): строки ответа канала данных. */
    fun transfer(cmd: String): List<String> {
        val data = open()
        val r = wire.command(cmd)
        if (r.code != 150 && r.code != 125) {
            Io.close(data)
            throw FtpClient.FtpException(r.code, r.text)
        }
        val stream = protect(data)
        val text: String = try {
            readAll(stream)
        } catch (e: Exception) {
            // Передача прервалась: итоговый ответ всё равно дочитываем, иначе он
            // станет ответом на следующую команду (канал разъедется).
            Io.close(stream)
            Io.close { wire.reply() }
            throw e
        } finally {
            Io.close(stream)
        }
        val fin = wire.reply()
        if (fin.code !in 200..299) throw FtpClient.FtpException(fin.code, fin.text)
        return text.split('\n')
    }

    /**
     * Чтение файла по команде [cmd] (RETR): поток канала данных. Закрытие потока читает
     * итоговый ответ сервера и при отказе бросает [FtpClient.FtpException].
     */
    fun receive(cmd: String): InputStream {
        val sock = start(cmd)
        val inp = sock.getInputStream()
        return object : InputStream() {
            private var closed = false

            override fun read(): Int = try {
                inp.read()
            } catch (e: TlsNoCloseNotifyException) {
                -1
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int = try {
                inp.read(b, off, len)
            } catch (e: TlsNoCloseNotifyException) {
                -1
            }

            override fun close() {
                if (closed) return
                closed = true
                Io.close(sock)
                finish()
            }
        }
    }

    /**
     * Запись файла по команде [cmd] (STOR): поток канала данных. Закрытие потока закрывает
     * канал, читает итоговый ответ сервера и при отказе бросает [FtpClient.FtpException].
     */
    fun send(cmd: String): OutputStream {
        val sock = start(cmd)
        val out = sock.getOutputStream()
        return object : OutputStream() {
            private var closed = false

            override fun write(b: Int) = out.write(b)

            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)

            override fun flush() = out.flush()

            override fun close() {
                if (closed) return
                closed = true
                Io.close { out.flush() }
                if (encrypted) drain(sock)
                Io.close(out)
                Io.close(sock)
                finish()
            }
        }
    }

    /**
     * Дочитывает служебные сообщения сервера перед закрытием канала записи: при TLS 1.3
     * это билеты сессии; иначе сокет закрывается разрывом (RST) и vsftpd отвечает 426
     * вместо 226. Ожидание прерывается по короткому таймауту.
     */
    private fun drain(sock: Socket) {
        try {
            val old = sock.soTimeout
            sock.soTimeout = DRAIN_TIMEOUT
            try {
                val inp = sock.getInputStream()
                val buf = ByteArray(1024)
                while (inp.read(buf) >= 0) {
                    // Служебные сообщения обрабатывает TLS-стек; содержимое не нужно.
                }
            } catch (e: Exception) {
                // Таймаут — данных больше нет; другая ошибка — закрытие всё равно завершится.
            } finally {
                Io.close { sock.soTimeout = old }
            }
        } catch (e: Exception) {
            // Закрытие продолжается обычным путём.
        }
    }

    /** Начало передачи: пассивный канал данных, команда [cmd], ответ 150 и защита канала. */
    private fun start(cmd: String): Socket {
        val sock = open()
        val r = wire.command(cmd)
        if (r.code != 150 && r.code != 125) {
            Io.close(sock)
            throw FtpClient.FtpException(r.code, r.text)
        }
        return try {
            protect(sock)
        } catch (e: Exception) {
            // Команда уже принята сервером: дочитываем итоговый ответ, чтобы канал
            // управления остался согласованным, и передаём ошибку дальше.
            Io.close(sock)
            Io.close { wire.reply() }
            throw e
        }
    }

    /** Итоговый ответ сервера после передачи данных (обычно 226). */
    private fun finish() {
        val fin = wire.reply()
        if (fin.code !in 200..299) throw FtpClient.FtpException(fin.code, fin.text)
    }

    private fun protect(plain: Socket): Socket {
        if (!encrypted) return plain
        // Канал данных сверяем с отпечатком сертификата, закреплённым на канале управления:
        // подменить канал данных другим сервером (MITM) не выйдет.
        val pin = pinned
        if (pin.isNullOrEmpty()) {
            Io.close(plain)
            throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_not_confirmed))
        }
        val ctx = FtpTls.sharedContext(legacyOnly)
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
                it.enabledProtocols = protocols
                it.startHandshake()
            }
        } catch (e: Exception) {
            Io.close(plain)
            throw e
        }
        val fp = FtpTlsSupport.sessionFingerprint(ssl)
        if (fp == null || !pin.equals(fp, true)) {
            Io.close(ssl)
            throw IOException(
                org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_data_cert)
            )
        }
        return ssl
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

    private fun open(): Socket {
        var port = -1
        val p = wire.command("PASV")
        if (p.code == 227) port = FtpParsers.parsePasv(p.text)
        if (port <= 0) {
            val e = wire.command("EPSV")
            if (e.code == 229) port = FtpParsers.parseEpsv(e.text)
        }
        if (port <= 0) throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_passive))
        val d = Socket()
        // Адрес берём управляющего соединения: это работает и за NAT/пробросом портов.
        d.connect(InetSocketAddress(host, port), FtpWire.CONNECT_TIMEOUT)
        d.soTimeout = DATA_TIMEOUT
        return d
    }

    companion object {
        /** Предел объёма листинга — защита от вредного или сломанного сервера. */
        private const val MAX_LISTING = 64 * 1024 * 1024
        private const val DATA_TIMEOUT = 30000
        /** Ожидание служебных сообщений сервера перед закрытием канала записи. */
        private const val DRAIN_TIMEOUT = 300
    }
}
