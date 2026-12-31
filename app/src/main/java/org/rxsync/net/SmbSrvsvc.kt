package org.rxsync.net

/** Служба сервера SMB (srvsvc): привязка DCE/RPC и запрос списка общих папок (NetrShareEnum),
 * разбор ответа. Чистые функции для юнит-теста; канал `srvsvc` на IPC$ передаёт эти байты как есть. */
internal object SmbSrvsvc {

    /** Привязка к службе сервера (контекст 0, интерфейс 4b324fc8-1670-01d3-1278-5a47bf6ee188, 3.0). */
    fun bind(callId: Int): ByteArray {
        val body = hex(
            "b810b810000000000200000000000100" +
                "c84f324b7016d30112785a47bf6ee18803000000" +
                "045d888aeb1cc9119fe808002b10486002000000" +
                "01000100c84f324b7016d30112785a47bf6ee18803000000" +
                "2c1cb76c12984045030000000000000001000000"
        )
        val out = ByteArray(12 + 4 + body.size)
        putHeader(out, 11, 12 + 4 + body.size, callId)
        putIntLe(out, 12, callId)
        System.arraycopy(body, 0, out, 16, body.size)
        return out
    }

    /** Запрос NetrShareEnum (уровень 1 — имена и комментарии), сервер в виде «\\\\имя». */
    fun shareEnum(callId: Int, server: String): ByteArray {
        val name = "\\\\$server\u0000"
        val bytes = name.toByteArray(Charsets.UTF_16LE)
        val len = name.length
        val padded = bytes.size + if (len % 2 != 0) 2 else 0
        val out = ByteArray(40 + padded + 32)
        putHeader(out, 0, out.size, callId)
        putIntLe(out, 12, callId)
        // alloc_hint (0x4c), context_id (0), opnum (15 — NetrShareEnum), указатель на строку сервера.
        putIntLe(out, 16, 0x4c)
        putIntLe(out, 20, 0x000f0000)
        putIntLe(out, 24, 0x00020000)
        // Ссылка на строку сервера: длина, смещение, фактическая длина.
        putIntLe(out, 28, len)
        putIntLe(out, 32, 0)
        putIntLe(out, 36, len)
        System.arraycopy(bytes, 0, out, 40, bytes.size)
        val tail = hex(
            "01000000010000000400020000000000" +
                "00000000ffffffff0800020000000000"
        )
        System.arraycopy(tail, 0, out, 40 + padded, tail.size)
        return out
    }

    /** Имена общих папок из ответа NetrShareEnum уровня 1; служебные с «$» пропускаются. */
    fun parseShares(data: ByteArray): List<String> {
        if (data.size < 48) return emptyList()
        // Заголовок DCE/RPC (24) и заголовок ответа NetrShareEnum до счётчика записей.
        val count = intLe(data, 36)
        if (count <= 0 || count > 4096) return emptyList()
        var off = 48
        val names = ArrayList<String>(count)
        for (i in 0 until count) {
            if (off + 12 > data.size) break
            off += 12
        }
        for (i in 0 until count) {
            if (off + 12 > data.size) break
            val len = intLe(data, off + 8)
            off += 12
            val chars = (len - 1).coerceAtLeast(0)
            if (chars > 0 && off + chars * 2 <= data.size) {
                names.add(String(data, off, chars * 2, Charsets.UTF_16LE))
            }
            off += if (len % 2 != 0) len * 2 + 2 else len * 2
            // Комментарий шары: длина и текст, дальше не нужен.
            if (off + 12 > data.size) break
            val clen = intLe(data, off + 8)
            off += 12
            off += if (clen % 2 != 0) clen * 2 + 2 else clen * 2
        }
        return names.filter { it.isNotBlank() && !it.endsWith("$") }
    }

    private fun putHeader(out: ByteArray, type: Int, fragLen: Int, callId: Int) {
        out[0] = 5
        out[1] = 0
        out[2] = type.toByte()
        out[3] = 3
        out[4] = 0x10
        out[7] = 0
        out[8] = (fragLen and 0xFF).toByte()
        out[9] = ((fragLen shr 8) and 0xFF).toByte()
    }

    private fun putIntLe(out: ByteArray, at: Int, v: Int) {
        out[at] = (v and 0xFF).toByte()
        out[at + 1] = ((v shr 8) and 0xFF).toByte()
        out[at + 2] = ((v shr 16) and 0xFF).toByte()
        out[at + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun intLe(d: ByteArray, at: Int): Int =
        (d[at].toInt() and 0xFF) or ((d[at + 1].toInt() and 0xFF) shl 8) or
            ((d[at + 2].toInt() and 0xFF) shl 16) or ((d[at + 3].toInt() and 0xFF) shl 24)

    private fun hex(s: String): ByteArray {
        val t = s.filter { !it.isWhitespace() }
        val out = ByteArray(t.length / 2)
        for (i in out.indices) {
            out[i] = t.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}
