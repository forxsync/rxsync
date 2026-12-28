package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Экранирование аргументов удалённой команды (SshTransport.shellQuote):
 * метасимволы оболочки и rrsync должны экранироваться обратным слэшем,
 * безопасные символы — проходить как есть. Управляющие символы отсекаются
 * раньше (проверка в handle), здесь — форма строки.
 */
class SshTransportQuoteTest {

    @Test
    fun shellMetacharactersEscaped() {
        assertEquals("a\\;b", SshTransport.shellQuote("a;b"))
        assertEquals("\\$\\(x\\)", SshTransport.shellQuote("$(x)"))
        assertEquals("\\`id\\`", SshTransport.shellQuote("`id`"))
        assertEquals("a\\&\\&b", SshTransport.shellQuote("a&&b"))
        assertEquals("a\\|b", SshTransport.shellQuote("a|b"))
        assertEquals("x\\ y", SshTransport.shellQuote("x y"))
        assertEquals("\\\"q\\\"", SshTransport.shellQuote("\"q\""))
        assertEquals("\\'q\\'", SshTransport.shellQuote("'q'"))
        assertEquals("a\\\$HOME", SshTransport.shellQuote("a\$HOME"))
        assertEquals("\\*\\?\\[", SshTransport.shellQuote("*?["))
        assertEquals("a\\<b\\>c", SshTransport.shellQuote("a<b>c"))
        assertEquals("\\#tag", SshTransport.shellQuote("#tag"))
        assertEquals("\\\\path", SshTransport.shellQuote("\\path"))
    }

    @Test
    fun safeCharsUntouched() {
        val safe = "rsync-3.5.2_-./:+,=@%abcXYZ019"
        assertEquals(safe, SshTransport.shellQuote(safe))
        assertEquals("--server", SshTransport.shellQuote("--server"))
    }
}
