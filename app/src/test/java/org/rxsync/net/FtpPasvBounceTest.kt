package org.rxsync.net

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PASV bounce: канал данных должен подключаться к адресу управляющего
 * соединения, а не к адресу из ответа PASV (FtpClient.openData).
 *
 * Стенд: управляющий сервер отвечает PASV-адресом 127.0.0.2 (злой адрес),
 * «правильный» сервер данных слушает 127.0.0.1 на том же порту. Если бы
 * клиент доверял адресу из PASV, соединение данных ушло бы на 127.0.0.2.
 * Проверяется, что все соединения данных приходят на 127.0.0.1, а на
 * «злом» адресе — ни одного.
 */
class FtpPasvBounceTest {

    @Test
    fun dataChannelIgnoresPasvAddress() {
        // Правильный сервер данных: 127.0.0.1, порт из PASV-ответа.
        val good = ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
        val goodPort = good.localPort
        good.soTimeout = 5000
        val goodHits = AtomicInteger(0)

        // «Злой» сервер данных: 127.0.0.2, тот же порт.
        val evil = ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.2"))
        evil.soTimeout = 300
        val evilHits = AtomicInteger(0)
        val evilThread = Thread({
            while (true) {
                try {
                    val s = evil.accept()
                    evilHits.incrementAndGet()
                    s.close()
                } catch (e: Exception) {
                    break // таймаут accept — выходим, когда тест закончился
                }
            }
        }, "ftp-evil-data")
        evilThread.isDaemon = true
        evilThread.start()

        // Управляющий сервер: MLSD не поддерживает (откат на LIST), PASV —
        // злой адрес 127.0.0.2 с портом правильного сервера.
        val control = ServerSocket(0, 2, java.net.InetAddress.getByName("127.0.0.1"))
        control.soTimeout = 8000
        val controlThread = Thread({
            try {
                val s = control.accept()
                s.soTimeout = 8000
                val out = s.getOutputStream()
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
                out.write("220 mock ready\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
                while (true) {
                    val line = reader.readLine() ?: break
                    when {
                        line.startsWith("PASV") -> {
                            val p1 = goodPort / 256
                            val p2 = goodPort % 256
                            out.write("227 Entering Passive Mode (127,0,0,2,$p1,$p2)\r\n".toByteArray(Charsets.US_ASCII))
                            out.flush()
                            // Ждём подключения канала данных к правильному адресу.
                            try {
                                val d = good.accept()
                                goodHits.incrementAndGet()
                                d.getOutputStream().write("total 0\r\n".toByteArray(Charsets.US_ASCII))
                                d.getOutputStream().flush()
                                d.close()
                            } catch (e: Exception) {
                                // Нет соединения данных — тест это увидит.
                            }
                        }
                        line.startsWith("MLSD") -> {
                            out.write("500 No MLSD\r\n".toByteArray(Charsets.US_ASCII))
                            out.flush()
                        }
                        line.startsWith("CWD") -> {
                            out.write("250 ok\r\n".toByteArray(Charsets.US_ASCII))
                            out.flush()
                        }
                        line.startsWith("LIST") -> {
                            out.write("150 Opening\r\n".toByteArray(Charsets.US_ASCII))
                            out.flush()
                            out.write("226 Done\r\n".toByteArray(Charsets.US_ASCII))
                            out.flush()
                        }
                        line.startsWith("QUIT") -> break
                        else -> {
                            out.write("200 ok\r\n".toByteArray(Charsets.US_ASCII))
                            out.flush()
                        }
                    }
                }
                s.close()
            } catch (e: Exception) {
                // Таймаут/обрыв — тест завершается.
            }
        }, "ftp-control")
        controlThread.isDaemon = true
        controlThread.start()

        val client = FtpClient(ftps = false, expectedFingerprint = null)
        try {
            client.connect("127.0.0.1", control.localPort)
            client.listEntries("/") // путь: MLSD / → 550, CWD /, MLSD → 550, LIST
        } finally {
            client.close()
            controlThread.join(3000)
            good.close()
            evil.close()
            evilThread.join(2000)
        }

        assertTrue(
            "соединения данных должны приходить на адрес управляющего соединения (получено: ${goodHits.get()})",
            goodHits.get() >= 1
        )
        assertEquals(
            "на адрес из PASV-ответа (127.0.0.2) соединений быть не должно",
            0, evilHits.get()
        )
    }
}
