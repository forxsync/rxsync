package org.rxsync.net

import java.util.Random
import org.junit.Test

/**
 * Фаззинг парсеров FTP: случайные и пограничные строки не должны ронять
 * чистые функции (никаких исключений — парсеры обязаны вернуть null/-1).
 *
 * Исключение: `parseUnixLine("")` — известный дефект P3 (StringIndexOutOfBounds
 * в FtpParsers.kt:66), зафиксирован отдельным тестом в FtpParsersTest; здесь
 * пустая строка пропускается, чтобы фаззер проверял остальное.
 */
class FtpParsersFuzzTest {

    private fun fuzz(f: (String) -> Any?) {
        val rnd = Random(20261227L)
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789" +
            " .;=-()|,<>/\\\"'$%&*!?\n\r\t" + "абвгдеёжз"
        repeat(4000) {
            val n = rnd.nextInt(200)
            val sb = StringBuilder(n)
            repeat(n) { sb.append(alphabet[rnd.nextInt(alphabet.length)]) }
            f(sb.toString())
        }
        // Пограничные строки.
        for (s in listOf("(", ")", "(,)", "(1,2,3,4,5,6)", "|||", "|||0|", "|||99999999|",
            "(1,2,3,4,-1,0)", "(1,2,3,4,999,999)", "type=file;size=1e18; x",
            "drwxr-xr-x 2 u g 4096 J 1 12:00 name with spaces",
            "01-02-24 10:30AM <DIR> name", "d", "l", "-",
            "\u0000\u0001\u0002", " ".repeat(300), "x".repeat(70000))) {
            f(s)
        }
    }

    @Test
    fun parsersNeverThrow() {
        fuzz { FtpParsers.parsePasv(it) }
        fuzz { FtpParsers.parseEpsv(it) }
        fuzz { FtpParsers.parseMlsx(it) }
        fuzz { FtpParsers.parseListLine(it) }
        fuzz { if (it.isNotEmpty()) FtpParsers.parseUnixLine(it) } // пустая — отдельный тест P3
        fuzz { FtpParsers.parseDosLine(it) }
    }
}
