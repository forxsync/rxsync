package org.rxsync.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Запись версии TLS для FTPS: короткая форма и признак устаревшей версии. */
class FtpTlsTest {

    @Test
    fun shortVersionReadsTlsNames() {
        assertEquals("1.3", FtpTls.shortVersion("TLSv1.3"))
        assertEquals("1.2", FtpTls.shortVersion("TLSv1.2"))
        assertEquals("1.1", FtpTls.shortVersion("TLSv1.1"))
        assertEquals("1.0", FtpTls.shortVersion("TLSv1"))
    }

    @Test
    fun legacyOnlyTls10AndTls11() {
        assertTrue(FtpTls.isLegacy("TLSv1"))
        assertTrue(FtpTls.isLegacy("TLSv1.1"))
        assertFalse(FtpTls.isLegacy("TLSv1.2"))
        assertFalse(FtpTls.isLegacy("TLSv1.3"))
    }
}
