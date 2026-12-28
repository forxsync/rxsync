package org.rxsync.net

import java.security.Security
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Послабления TLS для старых серверов:
 * современный контекст FTPS ничего не ослабляет, «Режим совместимости» — ослабляет.
 *
 * Внимание: тест меняет свойства безопасности тестовой JVM, поэтому современный
 * контекст проверяется до включения режима совместимости — обе проверки в одном методе.
 */
class FtpTlsRelaxationTest {

    private fun disabled(): List<String> =
        (Security.getProperty("jdk.tls.disabledAlgorithms") ?: "").split(',').map { it.trim() }

    @Test
    fun modernStaysStrictLegacyRelaxes() {
        // 1. Современный FTPS (TLS 1.3/1.2): свойства процесса не тронуты.
        val modern = FtpTls.sharedContext()
        assertTrue(
            "TLSv1 должен оставаться в jdk.tls.disabledAlgorithms: ${disabled()}",
            disabled().any { it == "TLSv1" }
        )
        assertNull(
            "современный контекст не должен снижать DH",
            System.getProperty("org.bouncycastle.jsse.client.dh.minimumPrimeBits")
        )
        assertNull(
            "современный контекст не должен разрешать любые группы DH",
            System.getProperty("org.bouncycastle.jsse.client.dh.unrestrictedGroups")
        )
        assertNull(
            "современный контекст не должен разрешать возобновление без EMS",
            System.getProperty("jdk.tls.allowLegacyResumption")
        )
        assertSame("современный контекст один на приложение", modern, FtpTls.sharedContext())

        // 2. «Режим совместимости»: послабления включаются, контекст свой.
        val legacy = FtpTls.sharedContext(true)
        assertNotSame("у режима совместимости свой контекст", modern, legacy)
        assertFalse(
            "в режиме совместимости TLSv1/TLSv1.1 разрешены: ${disabled()}",
            disabled().any { it == "TLSv1" || it == "TLSv1.1" }
        )
        assertEquals(
            "DH от 1024 бит только в режиме совместимости",
            "1024",
            System.getProperty("org.bouncycastle.jsse.client.dh.minimumPrimeBits")
        )
        assertEquals(
            "неограниченные группы DH только в режиме совместимости",
            "true",
            System.getProperty("org.bouncycastle.jsse.client.dh.unrestrictedGroups")
        )
        assertEquals(
            "возобновление без EMS только в режиме совместимости",
            "true",
            System.getProperty("jdk.tls.allowLegacyResumption")
        )
        assertSame("контекст совместимости один на приложение", legacy, FtpTls.sharedContext(true))
    }
}
