package org.rxsync.net

import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «Режим совместимости» после обычного FTPS в том же запуске (находка стенда lab):
 * раньше после современного FTPS (TLS 1.2/1.3) переключение на TLS 1.1/1.0 в том же
 * процессе кончалось «No usable protocols enabled»: BCJSSE читает
 * `jdk.tls.disabledAlgorithms` один раз при загрузке своих классов. Теперь послабления
 * включаются при запуске приложения всегда ([FtpTls.ensureLegacy] в App.onCreate) —
 * здесь это первый шаг, как в приложении.
 *
 * Отдельный класс: у каждого тестового класса свой JVM (см. `forkEvery` в
 * `app/build.gradle`), поэтому послабления свойств не задевают другие тесты.
 */
class FtpClientCompatAfterModernTest {

    private var server: FakeFtpServer? = null

    private val MODERN = arrayOf("TLSv1.3", "TLSv1.2")
    private val LEGACY = arrayOf("TLSv1.1", "TLSv1")

    @After
    fun tearDown() {
        server?.stop()
        server = null
    }

    /** Стандартный FTPS-обмен: AUTH TLS, PBSZ/PROT, вход, MLSD с путём. */
    private fun startTlsListingServer(protocols: Array<String>, ctx: javax.net.ssl.SSLContext) {
        var passive: ServerSocket? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "AUTH TLS" -> s.upgradeToTls(ctx, protocols)
                cmd == "PBSZ 0" -> s.reply("200 PBSZ ok")
                cmd == "PROT P" -> s.reply("200 PROT ok")
                cmd == "USER alice" -> s.reply("331 pw")
                cmd == "PASS secret" -> s.reply("230 ok")
                cmd == "TYPE I" -> s.reply("200 ok")
                cmd == "PASV" -> passive = s.pasv()
                cmd == "MLSD /" -> s.listing(
                    passive!!,
                    "type=dir;size=0; photos\r\ntype=file;size=42; b.txt\r\n"
                )
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
    }

    @Test
    fun legacyWorksAfterModernInSameProcess() {
        // 0. Как App.onCreate: послабления включены при запуске, до загрузки BCJSSE.
        FtpTls.ensureLegacy()

        // 1. Обычное FTPS-подключение: с послаблениями всё равно только TLS 1.2/1.3.
        startTlsListingServer(MODERN, FakeTls.context)
        val modern = FtpClient(
            ftps = true,
            expectedFingerprint = FakeTls.fingerprintHex(),
            prompt = null
        )
        modern.connect("127.0.0.1", server!!.port)
        assertTrue(
            "ожидалась TLS 1.2/1.3: ${modern.tlsProtocol}",
            modern.tlsProtocol in listOf("TLSv1.3", "TLSv1.2")
        )
        modern.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        tearDown()

        // 2. Режим совместимости после него в том же запуске: TLS 1.1/1.0
        // согласуются, обзор папки проходит.
        startTlsListingServer(LEGACY, FakeTls.sunContext())
        val legacy = FtpClient(
            ftps = true,
            expectedFingerprint = FakeTls.fingerprintHex(),
            prompt = null,
            legacyOnly = true
        )
        legacy.connect("127.0.0.1", server!!.port)
        assertTrue(
            "ожидалась TLS 1.0/1.1: ${legacy.tlsProtocol}",
            legacy.tlsProtocol in listOf("TLSv1.1", "TLSv1")
        )
        legacy.login("alice", "secret".toCharArray())
        val entries = legacy.listEntries("/")
        legacy.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
        assertTrue("листинг должен вернуться", entries.isNotEmpty())
    }
}
