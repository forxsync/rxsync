package org.rxsync.net

import com.hierynomus.sshj.userauth.certificate.Certificate
import java.util.Base64
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Сертификат ключа хоста OpenSSH (ssh-ed25519-cert-v01@openssh.com) и проверка
 * `KeyType.CertUtils.verifyHostCertificate`.
 *
 * Фикстуры — настоящие сертификаты, выпущенные OpenSSH 9.6 (ssh-keygen -s ca -h):
 *  - VALID: хост-сертификат, принципал «testhost», окно действия — с 01.12.2026 по 01.12.2036;
 *  - EXPIRED: хост-сертификат, окно действия полностью в прошлом;
 *  - USER: пользовательский сертификат (тип 1), принципал «alice».
 *
 * Здесь воспроизводится вызов из обмена `sntrup761x25519-sha512`
 * (Sntrup761X25519Sha512.kt, verifyHost): первым аргументом туда передаётся
 * `exchangeHash`, а не сырой блоб сертификата K_S. Штатный sshj-код
 * (KexHostKeyCertificateVerifier.verify) передаёт K_S.
 *
 * Вывод: для одного и того же валидного сертификата проверка с K_S проходит,
 * а с exchangeHash — нет (исключение или сообщение об ошибке). То есть с
 * сертификатом хоста обмен sntrup761x25519-sha512 в текущем коде всегда
 * обрывает подключение.
 */
class SntrupCertTest {

    companion object {
        private const val VALID_B64 =
            "AAAAIHNzaC1lZDI1NTE5LWNlcnQtdjAxQG9wZW5zc2guY29tAAAAIO6035dip2Xn0fQKXDn2/W22JF4IXb2JlJfcpEWkYwAfAAAAIG1os0NMnPXVwmKRY379DzQTZBLMff3S4AIsvCTnky19AAAAAAAAAAEAAAACAAAACHRlc3Rob3N0AAAADAAAAAh0ZXN0aG9zdAAAAABrDg4AAAAAAH3eBYAAAAAAAAAAAAAAAAAAAAAzAAAAC3NzaC1lZDI1NTE5AAAAIN4aQ6HednPXS2KG/5b4lGyZmwcd0FnvEfMSVPsUbEsIAAAAUwAAAAtzc2gtZWQyNTUxOQAAAECekZBrbmjFStOnnYzCIp84qfKHOAs5Fr/GFgzt11H5GbVuUlBhvV0BWdWX3TQaxEaDztlRzHnl4J8tQqeL74kB"

        private const val EXPIRED_B64 =
            "AAAAIHNzaC1lZDI1NTE5LWNlcnQtdjAxQG9wZW5zc2guY29tAAAAIAhQAjWayz3n/Co9pA5QJlqHah5oRq6gWMOQeVKGJPvAAAAAIBqbH8eK3UTJMPEeWa2N/0cJpZhdhilT/ju2HavJ6FkHAAAAAAAAAAUAAAACAAAAB3Rlc3QtY2EAAAAMAAAACHRlc3Rob3N0AAAAAGsw0tgAAAAAazDg6AAAAAAAAAAAAAAAAAAAADMAAAALc3NoLWVkMjU1MTkAAAAg6vnJHJqjg5cwPKjQaDPJzqLY2an70/Lsq1sbvd/AYv4AAABTAAAAC3NzaC1lZDI1NTE5AAAAQAYZI0r66YeLBczDWVtqgwe24cQVDEQhvIQpUJ2PwE11mDmuboAwBXG+dPTtIkkII9KAovrdU3iRqw+4/IVxBg4="

        private const val USER_B64 =
            "AAAAIHNzaC1lZDI1NTE5LWNlcnQtdjAxQG9wZW5zc2guY29tAAAAINL8tg4Dt/a7h+i4QqVpM2QZrTUKBZoIoP8sJc1xsh3BAAAAIBqbH8eK3UTJMPEeWa2N/0cJpZhdhilT/ju2HavJ6FkHAAAAAAAAAAcAAAABAAAAB3Rlc3QtY2EAAAAJAAAABWFsaWNlAAAAAGsw4OgAAAAAazJAeAAAAAAAAACCAAAAFXBlcm1pdC1YMTEtZm9yd2FyZGluZwAAAAAAAAAXcGVybWl0LWFnZW50LWZvcndhcmRpbmcAAAAAAAAAFnBlcm1pdC1wb3J0LWZvcndhcmRpbmcAAAAAAAAACnBlcm1pdC1wdHkAAAAAAAAADnBlcm1pdC11c2VyLXJjAAAAAAAAAAAAAAAzAAAAC3NzaC1lZDI1NTE5AAAAIOr5yRyao4OXMDyo0Ggzyc6i2Nmp+9Py7KtbG73fwGL+AAAAUwAAAAtzc2gtZWQyNTUxOQAAAECQK4xCvxjHMZLW359j+Rg5K4aN9a+F5WPStYppghOGqKo7aXA/SUWtiispswwL2X+tgHpGAxlwsvQx+elbwIkN"
    }

    private fun blob(b64: String): ByteArray = Base64.getDecoder().decode(b64)

    private fun parse(b64: String): Certificate<*> =
        Buffer.PlainBuffer(blob(b64)).readPublicKey() as Certificate<*>

    @Test
    fun parsesAsHostCertificate() {
        val cert = parse(VALID_B64)
        assertTrue("тип 2 — хост", cert.type == 2L)
        assertNotNull("подпись сертификата", cert.signature)
    }

    /** Правильное употребление (как в штатном sshj): сырой блоб K_S. */
    @Test
    fun validCertificatePassesWithRawKS() {
        val error = try {
            KeyType.CertUtils.verifyHostCertificate(blob(VALID_B64), parse(VALID_B64), "testhost")
        } catch (e: Exception) {
            "исключение: " + e
        }
        assertNull("валидный сертификат должен пройти проверку, а получено: $error", error)
    }

    /** Так вызывать нельзя: с exchangeHash вместо K_S проверка валидного сертификата не проходит. */
    @Test
    fun appStyleCallWithExchangeHashFails() {
        val exchangeHash = ByteArray(64) { it.toByte() }
        val error = try {
            KeyType.CertUtils.verifyHostCertificate(exchangeHash, parse(VALID_B64), "testhost")
        } catch (e: Exception) {
            "исключение: " + e.javaClass.simpleName
        }
        assertTrue(
            "проверка с exchangeHash вместо K_S должна падать, а получено: $error",
            error != null
        )
    }

    /** Тот же сертификат, но для другого имени хоста: принципал не совпадает. */
    @Test
    fun wrongPrincipalRejected() {
        val error = KeyType.CertUtils.verifyHostCertificate(blob(VALID_B64), parse(VALID_B64), "otherhost")
        assertNotNull("принципал должен не совпасть", error)
        assertTrue(error!!.contains("principals"))
    }

    /** Сертификат пользователя (тип 1) не должен сходить за сертификат хоста. */
    @Test
    fun userCertificateRejectedAsHost() {
        val error = try {
            KeyType.CertUtils.verifyHostCertificate(blob(USER_B64), parse(USER_B64), "alice")
        } catch (e: Exception) {
            "исключение: " + e
        }
        assertNotNull("сертификат пользователя не должен проходить проверку хоста", error)
        assertTrue(error!!.contains("Not a host certificate"))
    }

    /** Срок действия истёк: validBefore в прошлом. */
    @Test
    fun expiredCertificateRejected() {
        val error = try {
            KeyType.CertUtils.verifyHostCertificate(blob(EXPIRED_B64), parse(EXPIRED_B64), "testhost")
        } catch (e: Exception) {
            "исключение: " + e
        }
        assertNotNull("просроченный сертификат должен не пройти", error)
        assertTrue(error!!.contains("valid before"))
    }
}
