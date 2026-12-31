package org.rxsync.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Пути обзора SMB и запрос списка общих папок (srvsvc). */
class SmbPathsTest {

    @Test
    fun splitShareAndInner() {
        assertEquals("" to "", SmbPaths.split(SmbPaths.ROOT))
        assertEquals("share" to "", SmbPaths.split("/share"))
        assertEquals("share" to "dir", SmbPaths.split("/share/dir"))
        assertEquals("share" to "dir\\sub", SmbPaths.split("/share/dir/sub/"))
        assertEquals("share", SmbPaths.shareOf("/share/dir"))
        assertEquals("dir\\sub", SmbPaths.inner("/share/dir/sub"))
    }

    @Test
    fun joinAndParent() {
        assertEquals("/share", SmbPaths.join(SmbPaths.ROOT, "share"))
        assertEquals("/share/dir", SmbPaths.join("/share", "dir"))
        assertEquals("/share", SmbPaths.parentOf("/share/dir"))
        assertEquals("/", SmbPaths.parentOf("/share"))
        assertEquals("/", SmbPaths.parentOf(SmbPaths.ROOT))
    }

    @Test
    fun sameShareIgnoresCase() {
        assertTrue(SmbPaths.sameShare("/rw/a", "/rw/b/c"))
        assertTrue(SmbPaths.sameShare("/RW/a", "/rw/a"))
        assertTrue(!SmbPaths.sameShare("/rw/a", "/auth/a"))
        assertTrue(SmbPaths.sameShare("/a", "/a/b"))
    }

    @Test
    fun hostNormalizesBracketsAndSpaces() {
        assertEquals("192.168.1.107", SmbPaths.normalizeHost(" 192.168.1.107 "))
        assertEquals("fe80::1", SmbPaths.normalizeHost("[fe80::1]"))
        assertEquals("", SmbPaths.normalizeHost(null))
    }

    @Test
    fun bindAndEnumRequests() {
        val bind = SmbSrvsvc.bind(1)
        // Заголовок DCE/RPC: версия 5.0, тип 11 (bind), длина фрагмента — весь пакет.
        assertEquals(5, bind[0].toInt())
        assertEquals(11, bind[2].toInt())
        assertEquals(bind.size, (bind[8].toInt() and 0xFF) or ((bind[9].toInt() and 0xFF) shl 8))
        assertEquals(1, bind[12].toInt())

        val req = SmbSrvsvc.shareEnum(2, "192.168.1.107")
        assertEquals(0, req[2].toInt())
        assertEquals(req.size, (req[8].toInt() and 0xFF) or ((req[9].toInt() and 0xFF) shl 8))
        assertEquals(2, req[12].toInt())
        // opnum 15 (NetrShareEnum) в заголовке запроса.
        assertEquals(15, req[22].toInt())
        assertTrue(String(req, 40, req.size - 40, Charsets.UTF_16LE).startsWith("\\\\192.168.1.107"))
    }

    @Test
    fun parseSharesSkipsServiceShares() {
        val data = response(listOf("Public" to "Общая", "IPC$" to ""))
        assertEquals(listOf("Public"), SmbSrvsvc.parseShares(data))
    }

    @Test
    fun parseSharesEmptyOnShortData() {
        assertTrue(SmbSrvsvc.parseShares(ByteArray(10)).isEmpty())
    }

    private fun response(shares: List<Pair<String, String>>): ByteArray {
        val out = ArrayList<Byte>()
        repeat(36) { out.add(0) }
        out.addAll(intLe(shares.size))
        // Указатель на массив записей: 8 байт до самих записей SHARE_INFO_1.
        repeat(8) { out.add(0) }
        // Указатели на записи SHARE_INFO_1: по 12 байт на запись.
        for (i in shares.indices) {
            out.addAll(intLe(0x00020000))
            out.addAll(intLe(0))
            out.addAll(intLe(0))
        }
        for ((name, comment) in shares) {
            out.addAll(intLe(name.length + 1))
            out.addAll(intLe(0))
            out.addAll(intLe(name.length + 1))
            addUtf16(out, name)
            out.addAll(intLe(comment.length + 1))
            out.addAll(intLe(0))
            out.addAll(intLe(comment.length + 1))
            addUtf16(out, comment)
        }
        return out.toByteArray()
    }

    private fun addUtf16(out: ArrayList<Byte>, s: String) {
        val bytes = (s + "\u0000").toByteArray(Charsets.UTF_16LE)
        for (b in bytes) out.add(b)
        if ((s.length + 1) % 2 != 0) {
            out.add(0)
            out.add(0)
        }
    }

    private fun intLe(v: Int): List<Byte> = listOf(
        (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()
    )
}
