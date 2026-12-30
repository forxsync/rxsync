package org.rxsync.sync

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import android.net.LocalSocket
import org.rxsync.util.Io

/** Каналы rsync через SSH: перекачка потоков между сокетом и exec-каналом, чтение заголовка и аргументов. */

internal fun SshTransport.pumpToRemote(input: InputStream, remoteIn: OutputStream) {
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

internal fun SshTransport.pumpFromRemote(remoteOut: InputStream, sock: LocalSocket, output: OutputStream) {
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

internal fun SshTransport.pumpStderr(err: InputStream) {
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

internal fun SshTransport.readHeader(input: InputStream): String? {
    val sb = StringBuilder()
    while (sb.length <= 128) {
        val b = input.read()
        if (b < 0) return null
        if (b == '\n'.code) return sb.toString().trimEnd('\r')
        sb.append(b.toChar())
    }
    return null
}

internal fun SshTransport.readArgs(input: InputStream): List<String>? {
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
