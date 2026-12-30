package org.rxsync.net

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import org.rxsync.util.Io

/**
 * Канал управления FTP: TCP-соединение, чтение ответов сервера, отправка команд
 * (включая PASS без создания строки из пароля) и закрытие соединения.
 * После перехода на TLS [FtpClient] заменяет соединение канала и его потоки
 * через [promote].
 */
internal class FtpWire {

    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    /** TCP-соединение с сервером и приветствие 220. */
    fun open(host: String, port: Int) {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
        s.soTimeout = READ_TIMEOUT
        socket = s
        input = BufferedInputStream(s.getInputStream())
        output = BufferedOutputStream(s.getOutputStream())
        val r = reply()
        if (r.code !in 200..299) throw IOException(r.text)
    }

    /** Текущее соединение канала управления — для перехода на TLS. */
    fun socket(): Socket? = socket

    /** Заменяет соединение канала управления его TLS-обёрткой и её потоками. */
    fun promote(ssl: Socket) {
        socket = ssl
        input = BufferedInputStream(ssl.getInputStream())
        output = BufferedOutputStream(ssl.getOutputStream())
    }

    fun reply(): FtpClient.Reply {
        val inp = input ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_conn))
        val all = StringBuilder()
        while (true) {
            val line = readLine(inp)
            all.append(line).append('\n')
            if (line.length >= 4 && line[0].isDigit() && line[1].isDigit() &&
                line[2].isDigit() && line[3] == ' '
            ) {
                return FtpClient.Reply(line.substring(0, 3).toInt(), all.toString().trim())
            }
            if (line.length == 3 && line.all { it.isDigit() }) {
                return FtpClient.Reply(line.toInt(), all.toString().trim())
            }
        }
    }

    fun command(line: String): FtpClient.Reply {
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
    fun commandPassword(pass: CharArray): FtpClient.Reply {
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

    companion object {
        private val CRLF = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
        /** Предел строки ответа сервера — защита от вредного или сломанного сервера. */
        private const val MAX_LINE = 8 * 1024
        const val CONNECT_TIMEOUT = 12000
        const val READ_TIMEOUT = 20000
    }
}
