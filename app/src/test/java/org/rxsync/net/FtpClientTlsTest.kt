package org.rxsync.net

import java.io.IOException
import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Явный FTPS (AUTH TLS) FtpClient против поддельного TLS-сервера на BCJSSE:
 * отпечаток сертификата, подтверждение (да/нет), режим совместимости,
 * шифрованный канал данных.
 */
class FtpClientTlsTest {

    private var server: FakeFtpServer? = null

    private val MODERN = arrayOf("TLSv1.3", "TLSv1.2")
    private val LEGACY = arrayOf("TLSv1.1", "TLSv1")

    @After
    fun tearDown() {
        server?.stop()
        server = null
    }

    /** Стандартный FTPS-обмен: AUTH TLS, PBSZ/PROT, вход, MLSD с путём. */
    private fun startTlsListingServer(protocols: Array<String>, ctx: javax.net.ssl.SSLContext = FakeTls.context) {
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
    fun tlsListingPinsFingerprintAndProtocol() {
        startTlsListingServer(MODERN)
        var seenFingerprint: String? = null
        val c = FtpClient(
            ftps = true,
            expectedFingerprint = null,
            prompt = object : FtpClient.FingerprintPrompt {
                override fun confirmNew(host: String, port: Int, fingerprint: String): Boolean {
                    seenFingerprint = fingerprint
                    return true
                }
            }
        )
        c.connect("127.0.0.1", server!!.port)
        assertEquals("отпечаток должен совпасть с DER-сертификатом", FakeTls.fingerprintHex(), c.fingerprint)
        assertEquals(FakeTls.fingerprintHex(), seenFingerprint)
        assertNotNull("версия TLS должна быть записана", c.tlsProtocol)
        assertTrue("ожидалась TLS 1.2/1.3: ${c.tlsProtocol}", c.tlsProtocol in listOf("TLSv1.3", "TLSv1.2"))
        c.login("alice", "secret".toCharArray())
        val entries = c.listEntries("/")
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(2, entries.size)
        assertEquals("photos", entries[0].name)
        assertTrue(entries[0].dir)
        assertEquals("b.txt", entries[1].name)
        assertEquals(42L, entries[1].size)
        assertEquals(
            listOf("AUTH TLS", "PBSZ 0", "PROT P", "USER alice", "PASS secret", "TYPE I", "PASV", "MLSD /", "QUIT"),
            server!!.received
        )
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun promptDeclineAbortsConnect() {
        startTlsListingServer(MODERN)
        var seenFingerprint: String? = null
        val c = FtpClient(
            ftps = true,
            expectedFingerprint = null,
            prompt = object : FtpClient.FingerprintPrompt {
                override fun confirmNew(host: String, port: Int, fingerprint: String): Boolean {
                    seenFingerprint = fingerprint
                    return false
                }
            }
        )
        try {
            c.connect("127.0.0.1", server!!.port)
            fail("ожидался IOException при отказе подтвердить сертификат")
        } catch (e: IOException) {
            // ftp_err_not_confirmed — Str.get в JVM пуст; тип исключения и есть проверка.
        } finally {
            c.close()
        }
        assertEquals("промпт должен получить реальный отпечаток", FakeTls.fingerprintHex(), seenFingerprint)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun expectedFingerprintMismatchAbortsWithoutPrompt() {
        startTlsListingServer(MODERN)
        var prompted = false
        val c = FtpClient(
            ftps = true,
            expectedFingerprint = "0".repeat(64),
            prompt = object : FtpClient.FingerprintPrompt {
                override fun confirmNew(host: String, port: Int, fingerprint: String): Boolean {
                    prompted = true
                    return true
                }
            }
        )
        try {
            c.connect("127.0.0.1", server!!.port)
            fail("ожидался IOException при несовпадении отпечатка")
        } catch (e: IOException) {
            // ftp_err_cert_changed — Str.get в JVM пуст.
        } finally {
            c.close()
        }
        assertFalse("при заданном отпечатке промпт не вызывается", prompted)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun modernClientAgainstLegacyServerGivesHint() {
        startTlsListingServer(LEGACY)
        val c = FtpClient(ftps = true, expectedFingerprint = null, prompt = null)
        try {
            c.connect("127.0.0.1", server!!.port)
            fail("ожидался IOException: сервер не понимает TLS 1.2/1.3")
        } catch (e: IOException) {
            // needsLegacy: есть английский запасной текст.
            assertTrue("должна быть подсказка про режим совместимости: ${e.message}", e.message!!.isNotEmpty())
        } finally {
            c.close()
        }
    }
}
