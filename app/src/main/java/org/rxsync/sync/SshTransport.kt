package org.rxsync.sync

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Collections
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.Session
import org.rxsync.data.HostSpec
import org.rxsync.data.Profile
import org.rxsync.data.SshConfig
import org.rxsync.net.Ssh
import org.rxsync.net.SshKex
import org.rxsync.util.Io

/**
 * Транспорт rsync через SSH для одного запуска синхронизации.
 *
 * Локальный rsync запускает helper rxssh (через `-e`), helper подключается к абстрактному
 * Unix-сокету (AF_UNIX) в пространстве имён этого процесса, передаёт одноразовый токен и
 * аргументы удалённой команды. Приложение проверяет токен, открывает SSH exec-канал
 * (`rsync --server ...`) и прозрачно проксирует потоки. TCP-порт не открывается,
 * имя сокета и токен случайные на каждый запуск, после работы всё закрывается.
 */
class SshTransport(
    private val context: Context,
    private val profile: Profile,
    private val prompt: Ssh.HostKeyPrompt,
    private val log: (String) -> Unit
) {
    private val sockName: String
    private val token: String
    private var server: LocalServerSocket? = null
    private var ssh: SSHClient? = null
    private var acceptor: Thread? = null
    @Volatile
    private var closed = false
    @Volatile
    var failure: String? = null
        private set
    private val workers = Collections.synchronizedList(ArrayList<Thread>())
    private val sessions = Collections.synchronizedList(ArrayList<Session>())
    private val commands = Collections.synchronizedList(ArrayList<Session.Command>())

    init {
        val rnd = ByteArray(24)
        SecureRandom().nextBytes(rnd)
        val hex = StringBuilder()
        for (b in rnd) hex.append(String.format("%02x", b))
        sockName = "rxsync-" + hex.substring(0, 24)
        token = hex.substring(24)
    }

    /** Строка для `-e`: путь к helper, имя сокета и токен (без пробелов). */
    fun helperCommand(helper: File): String =
        helper.absolutePath + " " + sockName + " " + token

    /** Подключается по SSH (с проверкой ключа сервера) и открывает локальный сокет. */
    fun start() {
        val conn = SshConfig.rsync(profile)
        ssh = Ssh.connect(context, profile, conn, prompt)
        SshKex.logLine(context, profile.id, conn.host, conn.port)?.let(log)
        server = try {
            LocalServerSocket(sockName)
        } catch (e: Exception) {
            close()
            throw Ssh.SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_socket_prefix) + Ssh.trimMsg(e.message ?: ""))
        }
        val t = Thread({ acceptLoop() }, "rxsync-ssh-accept")
        t.isDaemon = true
        acceptor = t
        t.start()
    }

    private fun acceptLoop() {
        while (!closed) {
            val sock = try {
                server?.accept()
            } catch (e: Exception) {
                break
            } ?: break
            val t = Thread({ handle(sock) }, "rxsync-ssh-conn")
            t.isDaemon = true
            workers.add(t)
            t.start()
        }
    }

    private fun handle(sock: LocalSocket) {
        try {
            val input = BufferedInputStream(sock.inputStream)
            val output = sock.outputStream
            if (readHeader(input) != "RXS1 $token") {
                // Чужой процесс или неверный токен: молча закрываем.
                return
            }
            val args = readArgs(input) ?: return
            // rsync передаёт в командной строке помощника адрес без квадратных скобок
            // (даже если в назначении IPv6 был в скобках), поэтому сравниваем без них.
            val host = HostSpec.bare(profile.host)
            var idx = 0
            if (args.size >= 2 && args[0] == "-l") idx = 2
            if (idx < args.size && args[idx] == host) {
                idx++
            } else {
                // Хост ищем только среди первых позиций ([-l логин] хост): аргумент-путь,
                // совпавший с адресом сервера, не должен сдвигать разбор.
                var hi = -1
                for (i in 0 until minOf(args.size, 3)) {
                    if (args[i] == host) {
                        hi = i
                        break
                    }
                }
                idx = hi + 1
            }
            // Адреса среди аргументов нет — команду собрать нельзя: без этой проверки
            // на сервер ушла бы строка с обрезанным адресом вместо имени rsync.
            if (idx <= 0 || idx >= args.size) {
                fail(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_parse_cmd))
                return
            }
            val cmdArgs = args.subList(idx, args.size)
            // Управляющие символы (в том числе перевод строки) в аргументах недопустимы:
            // экранирование обратным слэшем перевод строки не спасает — в оболочке это
            // продолжение строки, и аргументы склеятся.
            if (cmdArgs.any { a -> a.any { it < ' ' || it == '\u007F' } }) {
                fail(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_bad_char))
                return
            }
            // Имя программы не экранируем: rrsync проверяет, что SSH_ORIGINAL_COMMAND
            // начинается ровно с «rsync --server».
            val program = cmdArgs.first()
            val remoteCmd = (listOf(if (isPlainWord(program)) program else shellQuote(program)) +
                cmdArgs.drop(1).map { shellQuote(it) }).joinToString(" ")
            val client = ssh
            if (client == null || closed) return
            val session = try {
                client.startSession()
            } catch (e: Exception) {
                fail(Ssh.trimMsg(e.message ?: org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err)))
                return
            }
            sessions.add(session)
            val cmd = try {
                session.exec(remoteCmd)
            } catch (e: Exception) {
                fail(describeExec(e))
                Io.close(session)
                return
            }
            commands.add(cmd)

            val tIn = Thread({ pumpToRemote(input, cmd.outputStream) }, "rxsync-ssh-in")
            val tOut = Thread({ pumpFromRemote(cmd.inputStream, sock, output) }, "rxsync-ssh-out")
            val tErr = Thread({ pumpStderr(cmd.errorStream) }, "rxsync-ssh-err")
            tIn.isDaemon = true
            tOut.isDaemon = true
            tErr.isDaemon = true
            tIn.start()
            tOut.start()
            tErr.start()
            joinQuietly(tIn)
            joinQuietly(tOut)
            joinQuietly(tErr)
            Io.close(cmd)
            Io.close(session)
        } catch (e: Exception) {
            // Обрыв при остановке — не ошибка.
            if (!closed) fail(Ssh.trimMsg(e.message ?: e.javaClass.simpleName))
        } finally {
            Io.close(sock)
        }
    }

    private fun pumpToRemote(input: InputStream, remoteIn: OutputStream) {
        val buf = ByteArray(32768)
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) {
                    remoteIn.write(buf, 0, n)
                    remoteIn.flush()
                }
            }
        } catch (ignored: Exception) {
            // Поток закрылся — передача по каналу завершена.
        }
        Io.close { remoteIn.flush() }
        Io.close(remoteIn)
    }

    private fun pumpFromRemote(remoteOut: InputStream, sock: LocalSocket, output: OutputStream) {
        val buf = ByteArray(32768)
        try {
            while (true) {
                val n = remoteOut.read(buf)
                if (n < 0) break
                if (n > 0) {
                    output.write(buf, 0, n)
                    output.flush()
                }
            }
        } catch (ignored: Exception) {
            // Поток закрылся — передача по каналу завершена.
        }
        // Конец данных от сервера: helper должен увидеть EOF на сокете (stdout rsync закрыт).
        try {
            output.flush()
            sock.shutdownOutput()
        } catch (ignored: Exception) {
            // Конец данных: helper должен увидеть закрытие вывода.
        }
    }

    private fun pumpStderr(err: InputStream) {
        try {
            val reader = err.bufferedReader(Charsets.UTF_8)
            while (true) {
                val line = reader.readLine() ?: break
                val t = line.trim()
                if (t.isEmpty()) continue
                log("ssh: " + t)
                if (t.contains("does not run rsync")) {
                    log(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_rrsync))
                }
            }
        } catch (ignored: Exception) {
            // Поток stderr закрылся — читать больше нечего.
        }
    }

    private fun readHeader(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length <= 128) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
        }
        return null
    }

    private fun readArgs(input: InputStream): List<String>? {
        val din = DataInputStream(input)
        val out = ArrayList<String>()
        while (true) {
            val len = try {
                din.readInt()
            } catch (e: Exception) {
                return null
            }
            if (len == 0) break
            if (len < 0 || len > 65536 || out.size > 1024) return null
            val bytes = ByteArray(len)
            try {
                din.readFully(bytes)
            } catch (e: Exception) {
                return null
            }
            out.add(String(bytes, Charsets.UTF_8))
        }
        return out
    }

    private fun fail(message: String) {
        if (failure == null) failure = message
        log("SSH: " + message)
    }

    private fun describeExec(e: Exception): String {
        val m = (e.message ?: "").trim()
        if (m.contains("Administratively prohibited", ignoreCase = true)) {
            return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_no_exec)
        }
        if (m.contains("channel", ignoreCase = true)) {
            return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_channel_prefix) + Ssh.trimMsg(m)
        }
        return Ssh.trimMsg(m.ifEmpty { org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err) })
    }

    /** Завершает транспорт: закрывает сокет, каналы и SSH-подключение. */
    fun close() {
        closed = true
        val srv = server
        server = null
        // LocalServerSocket стал Closeable только с API 28, поэтому закрываем сам сокет,
        // а не через Io.close(Closeable): на Android 8.0/8.1 приведение к Closeable падало.
        Io.close { srv?.close() }
        val cmds = ArrayList<String>()
        synchronized(commands) {
            for (c in commands) {
                Io.close(c)
            }
            commands.clear()
        }
        synchronized(sessions) {
            for (s in sessions) Io.close(s)
            sessions.clear()
        }
        Ssh.closeQuietly(ssh)
        ssh = null
        acceptor?.interrupt()
    }

    /** Дожидается обработчиков соединений (после завершения процессов rsync). */
    fun awaitWorkers(timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val list = synchronized(workers) { ArrayList(workers) }
        for (t in list) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) break
            try {
                t.join(left)
            } catch (ignored: InterruptedException) {
                // Ожидание прервано — выходим по таймауту.
            }
        }
    }

    private fun joinQuietly(t: Thread) {
        try {
            t.join()
        } catch (ignored: InterruptedException) {
            // Ожидание прервано — возвращаем признак прерывания вызывающему.
            Thread.currentThread().interrupt()
        }
    }

    companion object {
        private const val SAFE_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-./:+,=@%"

        /**
         * Экранирование аргумента удалённой команды обратной косой чертой.
         * Так команду понимает и обычная оболочка (sh), и rrsync — он разбирает
         * SSH_ORIGINAL_COMMAND сам, обратные слэши снимает, а кавычки не понимает.
         */
        fun shellQuote(s: String): String {
            val sb = StringBuilder(s.length + 8)
            for (ch in s) {
                if (SAFE_CHARS.indexOf(ch) >= 0) sb.append(ch) else sb.append('\\').append(ch)
            }
            return sb.toString()
        }

        /** Слово без спецсимволов, которое можно передать как есть. */
        private fun isPlainWord(s: String): Boolean =
            s.isNotEmpty() && s.all { SAFE_CHARS.indexOf(it) >= 0 }
    }
}
