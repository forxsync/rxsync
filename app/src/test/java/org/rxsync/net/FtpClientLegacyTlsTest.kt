package org.rxsync.net

import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «Режим совместимости» FTPS (TLS 1.1/1.0) против поддельного сервера на SunJSSE.
 *
 * Отдельный класс, а не метод в [FtpClientTlsTest]: BCJSSE читает
 * `jdk.tls.disabledAlgorithms` один раз на процесс при создании первого контекста,
 * а именно этот тест снимает системный запрет TLS 1.0/1.1 и включает послабления
 * [FtpTls.ensureLegacy]. В общем JVM современные FTPS-тесты заморозили бы строгие
 * свойства раньше, и откат на устаревшие версии падал бы с «No usable protocols
 * enabled» (у каждого тестового класса свой процесс — см. `forkEvery` в
 * `app/build.gradle`).
 */
class FtpClientLegacyTlsTest {

    private var server: FakeFtpServer? = null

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
    fun legacyOnlyNegotiatesTls10Or11() {
        // Как приложение при запуске с «Режимом совместимости»: снятие запрета
        // TLS 1.0/1.1 (Security.setProperty для jdk.tls.disabledAlgorithms) — до
        // первого контекста BCJSSE и до SunJSSE-сервера. System.setProperty здесь
        // не действует: Security.getProperty читает только свойства безопасности.
        FtpTls.ensureLegacy()
        startTlsListingServer(LEGACY, ctx = FakeTls.sunContext())
        val c = FtpClient(
            ftps = true,
            expectedFingerprint = FakeTls.fingerprintHex(),
            prompt = null,
            legacyOnly = true
        )
        c.connect("127.0.0.1", server!!.port)
        assertTrue("ожидалась TLS 1.0/1.1: ${c.tlsProtocol}", c.tlsProtocol in listOf("TLSv1.1", "TLSv1"))
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }
}
