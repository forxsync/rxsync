package org.rxsync.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** NetBIOS: запрос имени узла и разбор ответа NBSTAT. */
class NetbiosNamesTest {

    @Test
    fun queryHasWildcardNameAndNbstatType() {
        val q = NetbiosNames.query()
        assertEquals(34, q.size)
        assertEquals(16, q[12].toInt())
        assertEquals('*'.code, q[13].toInt())
        assertEquals(0x20, q[28].toInt() and 0xFF)
        assertEquals(0x00, q[29].toInt())
        assertEquals(0x21, q[31].toInt() and 0xFF)
        assertEquals(1, q[33].toInt())
    }

    @Test
    fun parseNameAndGroupFromResponse() {
        val r = response(listOf(
            entry("NAS-5F-07-63", 0x00, false),
            entry("WORKGROUP", 0x00, true),
            entry("NAS-5F-07-63", 0x20, false)
        ))
        val info = NetbiosNames.parse(r, r.size)!!
        assertEquals("NAS-5F-07-63", info.name)
        assertEquals("WORKGROUP", info.group)
    }

    @Test
    fun parseSkipsRequestAndForeignAnswers() {
        assertNull(NetbiosNames.parse(NetbiosNames.query(), 34))
        assertEquals(null, NetbiosNames.parse(ByteArray(4), 4))
    }

    private fun entry(name: String, suffix: Int, group: Boolean): ByteArray {
        val b = ByteArray(18)
        val n = name.padEnd(15, ' ').toByteArray(Charsets.US_ASCII)
        System.arraycopy(n, 0, b, 0, 15)
        b[15] = suffix.toByte()
        b[16] = if (group) 0x80.toByte() else 0x00
        b[17] = 0x00
        return b
    }

    private fun response(entries: List<ByteArray>): ByteArray {
        val out = ArrayList<Byte>()
        // Заголовок: ответ, 1 запись в ответе.
        out.addAll(listOf(0x52, 0x58, 0x85.toByte(), 0x80.toByte(), 0, 0, 0, 1, 0, 0, 0, 0).map { it.toInt().toByte() })
        // Имя вопроса: метка из 16 байт «*» и 15 пробелов, затем ноль.
        out.add(16)
        out.add('*'.code.toByte())
        repeat(15) { out.add(0x20) }
        out.add(0)
        // Тип NBSTAT (0x0021), класс IN, TTL, длина данных.
        out.addAll(listOf(0, 0x21, 0, 1, 0, 0, 0, 0).map { it.toInt().toByte() })
        val rdLen = 1 + entries.size * 18
        out.add((rdLen shr 8).toByte())
        out.add((rdLen and 0xFF).toByte())
        out.add(entries.size.toByte())
        for (e in entries) for (b in e) out.add(b)
        return out.toByteArray()
    }
}
