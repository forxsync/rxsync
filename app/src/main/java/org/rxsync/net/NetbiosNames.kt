package org.rxsync.net

/** NetBIOS: запрос имён узла (NBSTAT, UDP 137) и разбор ответа — чистые функции для юнит-теста. */
internal object NetbiosNames {

    /** Имя компьютера и рабочая группа из ответа; пустые строки, если поля нет. */
    class Info(val name: String, val group: String)

    /** Запрос NBSTAT: имя «*», дополненное пробелами до 16 байт, тип 0x0021, класс IN. */
    fun query(): ByteArray {
        val out = ByteArray(12 + 1 + 16 + 1 + 4)
        out[0] = 0x52
        out[1] = 0x58
        out[5] = 0x01
        out[12] = 16
        out[13] = '*'.code.toByte()
        for (i in 14..28) out[i] = 0x20
        out[29] = 0x00
        out[30] = 0x00
        out[31] = 0x21
        out[32] = 0x00
        out[33] = 0x01
        return out
    }

    /** Имя компьютера и рабочая группа из ответа NBSTAT; null — не ответ или ответ не по теме. */
    fun parse(data: ByteArray, len: Int): Info? {
        if (len < 12) return null
        // Бит ответа в заголовке: запросы и чужие пакеты не разбираем.
        if (data[2].toInt() and 0x80 == 0) return null
        val answers = u16(data, 6)
        if (answers < 1) return null
        var p = skipName(data, len, 12) ?: return null
        if (p + 10 > len) return null
        if (u16(data, p) != 0x21) return null
        val rdLen = u16(data, p + 8)
        val rdStart = p + 10
        if (rdLen < 1 || rdStart + rdLen > len) return null
        val count = data[rdStart].toInt() and 0xFF
        var name = ""
        var group = ""
        var q = rdStart + 1
        for (i in 0 until count) {
            if (q + 18 > rdStart + rdLen) break
            val raw = String(data, q, 15, Charsets.US_ASCII).trim()
            val suffix = data[q + 15].toInt() and 0xFF
            val groupName = u16(data, q + 16) and 0x8000 != 0
            if (suffix == 0x00) {
                if (groupName) {
                    if (group.isEmpty()) group = raw
                } else if (name.isEmpty()) {
                    name = raw
                }
            }
            q += 18
        }
        return Info(name, group)
    }

    private fun u16(d: ByteArray, i: Int): Int = ((d[i].toInt() and 0xFF) shl 8) or (d[i + 1].toInt() and 0xFF)

    /** Пропуск имени NetBIOS (метки или указатель); конец имени — ноль. */
    private fun skipName(d: ByteArray, len: Int, start: Int): Int? {
        var p = start
        while (p < len) {
            val b = d[p].toInt() and 0xFF
            if (b == 0) return p + 1
            if (b and 0xC0 == 0xC0) return if (p + 2 <= len) p + 2 else null
            p += 1 + b
        }
        return null
    }
}
