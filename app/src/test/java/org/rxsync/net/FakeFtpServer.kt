package org.rxsync.net

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Поддельный FTP/FTPS-сервер на loopback для тестов FtpClient.
 *
 * Слушает 127.0.0.1 на случайном порту (порт 0), принимает одно управляющее
 * соединение и на каждую команду клиента вызывает [handler]. Специальные
 * действия (пассивный порт, листинг, переход на TLS, обрыв) — через [Session].
 *
 * Никаких sleep: клиент блокируется на connect/чтении, сервер — на
 * чтении команды. Тест завершается, когда обмен исчерпан.
 */
class FakeFtpServer(
    private val greet: String,
    private val handler: (String, Session) -> Unit
) {

    /** Сессия управляющего соединения: ответы и серверные действия. */
    class Session internal constructor(private val owner: FakeFtpServer, private var socket: Socket) {
        private var writer: OutputStream = socket.getOutputStream()
        internal var reader: BufferedReader =
            BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII))
        private var tlsContext: SSLContext? = null
        private var tlsProtocols: Array<String> = emptyArray()
        private var tlsActive = false

        /** Однострочный ответ сервера. */
        fun reply(line: String) {
            writer.write((line + "\r\n").toByteArray(Charsets.US_ASCII))
            writer.flush()
        }

        /** Пассивный порт на 127.0.0.1 и ответ «227 ... (127,0,0,1,p1,p2)». */
        fun pasv(): ServerSocket {
            val s = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
            owner.passiveSockets.add(s)
            reply("227 Entering Passive Mode (127,0,0,1,${s.localPort / 256},${s.localPort % 256})")
            return s
        }

        /** Ответ «229 ... (|||port|)» для уже открытого пассивного порта. */
        fun epsv(s: ServerSocket) {
            reply("229 Entering Extended Passive Mode (|||${s.localPort}|)")
        }

        /**
         * Листинг: 150 → принимает соединение данных (при активном TLS оборачивает
         * его в TLS) → пишет [text] → закрывает канал → 226.
         */
        fun listing(s: ServerSocket, text: String) {
            reply("150 Opening data connection")
            val channel = acceptData(s)
            channel.getOutputStream().write(text.toByteArray(Charsets.UTF_8))
            channel.getOutputStream().flush()
            channel.close()
            reply("226 Done")
        }

        /**
         * Приём файла: 150 → принимает соединение данных → читает всё до закрытия
         * клиентом → закрывает канал → 226. Возвращает принятые байты.
         */
        fun store(s: ServerSocket): ByteArray {
            reply("150 Ready for transfer")
            val channel = acceptData(s)
            val out = java.io.ByteArrayOutputStream()
            val inp = channel.getInputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = try {
                    inp.read(buf)
                } catch (e: Exception) {
                    -1
                }
                if (n < 0) break
                out.write(buf, 0, n)
            }
            channel.close()
            reply("226 Done")
            return out.toByteArray()
        }

        /** Принимает соединение данных на пассивном порту; при активном TLS — оборачивает в TLS. */
        private fun acceptData(s: ServerSocket): Socket {
            val d = try {
                s.soTimeout = 5000
                s.accept()
            } catch (e: Exception) {
                throw java.io.IOException("нет соединения данных: $e")
            } finally {
                owner.passiveSockets.remove(s)
                s.close()
            }
            if (!tlsActive) return d
            val ssl = tlsContext!!.socketFactory.createSocket(d, null, d.port, false) as SSLSocket
            ssl.useClientMode = false
            ssl.enabledProtocols = tlsProtocols
            ssl.enabledCipherSuites = ssl.supportedCipherSuites
            ssl.soTimeout = 10000
            ssl.startHandshake()
            return ssl
        }

        /** AUTH TLS: отвечает 234 и переводит управляющее соединение на TLS. */
        fun upgradeToTls(ctx: SSLContext, protocols: Array<String>) {
            reply("234 Proceed with negotiation")
            val ssl = ctx.socketFactory.createSocket(socket, null, socket.port, false) as SSLSocket
            ssl.useClientMode = false
            ssl.enabledProtocols = protocols
            // Для TLS 1.0/1.1 BCJSSE по умолчанию сужает набор включённых шифров
            // SSLSocket; включаем все поддерживаемые, как это делает старый сервер.
            ssl.enabledCipherSuites = ssl.supportedCipherSuites
            ssl.soTimeout = 10000
            ssl.startHandshake()
            socket = ssl
            writer = ssl.getOutputStream()
            reader = BufferedReader(InputStreamReader(ssl.getInputStream(), Charsets.US_ASCII))
            tlsContext = ctx
            tlsProtocols = protocols
            tlsActive = true
        }

        /** Обрыв управляющего соединения без ответа. */
        fun drop() {
            socket.close()
        }
    }

    private val control = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val passiveSockets = Collections.synchronizedList(ArrayList<ServerSocket>())
    private val commands = Collections.synchronizedList(ArrayList<String>())
    private val errors = Collections.synchronizedList(ArrayList<String>())
    private val finished = java.util.concurrent.CountDownLatch(1)
    @Volatile
    private var stopped = false
    private val thread: Thread

    init {
        control.soTimeout = 10000
        thread = Thread({ runLoop() }, "fake-ftp")
        thread.isDaemon = true
        thread.start()
    }

    /** Порт управляющего соединения. */
    val port: Int get() = control.localPort

    /** Команды, полученные сервером, по порядку. */
    val received: List<String> get() = commands.toList()

    /** Ошибки в цикле сервера (неожиданные исключения обработчика). */
    fun errorText(): String = errors.joinToString("\n")

    private fun runLoop() {
        try {
            val s = control.accept()
            s.soTimeout = 10000
            val session = Session(this, s)
            session.reply(greet)
            while (!stopped) {
                val line = try {
                    session.reader.readLine()
                } catch (e: Exception) {
                    null
                } ?: break
                commands.add(line)
                handler(line, session)
            }
            try {
                s.close()
            } catch (ignored: Exception) {
            }
        } catch (e: Exception) {
            if (!stopped) errors.add(e.toString())
        } finally {
            finished.countDown()
        }
    }

    /** Ожидает завершения цикла сервера (клиент закрыл соединение). */
    fun awaitFinished(timeoutMs: Long): Boolean =
        finished.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)

    /** Закрывает сервер и все пассивные порты; вызывать в @After. */
    fun stop() {
        stopped = true
        try {
            control.close()
        } catch (ignored: Exception) {
        }
        synchronized(passiveSockets) {
            for (s in passiveSockets) try {
                s.close()
            } catch (ignored: Exception) {
            }
            passiveSockets.clear()
        }
        thread.join(3000)
    }
}
