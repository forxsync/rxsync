package org.rxsync.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Разбор листингов FTP: MLSD, UNIX, DOS и адреса пассивного режима. */
class FtpParsersTest {

    @Test
    fun mlsxParsesFileAndDir() {
        val file = FtpParsers.parseMlsx("type=file;size=1200;modify=20240101120000; doc.txt")
        assertNotNull(file)
        assertFalse(file!!.dir)
        assertEquals("doc.txt", file.name)
        assertEquals(1200L, file.size)

        val dir = FtpParsers.parseMlsx("type=dir; photos")
        assertNotNull(dir)
        assertTrue(dir!!.dir)
        assertEquals("photos", dir.name)
    }

    @Test
    fun mlsxSkipsServiceEntriesAndBadLines() {
        assertNull(FtpParsers.parseMlsx("type=cdir; ."))
        assertNull(FtpParsers.parseMlsx("type=pdir; .."))
        assertNull(FtpParsers.parseMlsx("type=file;size=1; ."))
        assertNull(FtpParsers.parseMlsx("type=file;size=1; .."))
        assertNull(FtpParsers.parseMlsx("безпробела"))
        assertNull(FtpParsers.parseMlsx(""))
    }

    @Test
    fun unixLineParsesDirFileAndSymlink() {
        val dir = FtpParsers.parseListLine("drwxr-xr-x 2 user group 4096 Jan 01 12:00 photos")
        assertNotNull(dir)
        assertTrue(dir!!.dir)
        assertEquals("photos", dir.name)

        val file = FtpParsers.parseListLine("-rw-r--r-- 1 user group 12345 Jan 01 2024 report.pdf")
        assertNotNull(file)
        assertFalse(file!!.dir)
        assertEquals("report.pdf", file.name)
        assertEquals(12345L, file.size)

        val link = FtpParsers.parseListLine("lrwxrwxrwx 1 root root 6 Jan 01 12:00 link -> target")
        assertNotNull(link)
        assertFalse(link!!.dir)
        assertEquals("link", link.name)
        assertTrue(link.link)
        assertFalse(file!!.link)
    }

    @Test
    fun mlsxMarksSymlink() {
        val link = FtpParsers.parseMlsx("type=OS.unix=slink;size=6; link")
        assertNotNull(link)
        assertTrue(link!!.link)
        assertFalse(link.dir)
        val file = FtpParsers.parseMlsx("type=file;size=1; doc.txt")
        assertNotNull(file)
        assertFalse(file!!.link)
    }

    @Test
    fun unixLineWithSpacesInName() {
        val f = FtpParsers.parseListLine("-rw-r--r-- 1 u g 10 Jan 01 12:00 my file name.txt")
        assertNotNull(f)
        assertEquals("my file name.txt", f!!.name)
    }

    @Test
    fun unixLineSkipsDotsAndGarbage() {
        assertNull(FtpParsers.parseListLine("drwxr-xr-x 2 u g 4096 Jan 01 12:00 ."))
        assertNull(FtpParsers.parseListLine("drwxr-xr-x 2 u g 4096 Jan 01 12:00 .."))
        assertNull(FtpParsers.parseListLine("total 12"))
        assertNull(FtpParsers.parseListLine(""))
    }

    /** Пустая строка в UNIX-разборе: раньше падала на `t[0]`. */
    @Test
    fun emptyUnixLineReturnsNull() {
        assertNull(FtpParsers.parseUnixLine(""))
    }

    @Test
    fun dosLineParsesDirAndFile() {
        val dir = FtpParsers.parseListLine("01-02-24  10:30AM       <DIR>          Docs")
        assertNotNull(dir)
        assertTrue(dir!!.dir)
        assertEquals("Docs", dir.name)

        val file = FtpParsers.parseListLine("01-02-24  10:30AM            12345 readme.txt")
        assertNotNull(file)
        assertFalse(file!!.dir)
        assertEquals("readme.txt", file.name)
        assertEquals(12345L, file.size)
    }

    @Test
    fun pasvAndEpsvPorts() {
        assertEquals(21 * 256 + 42, FtpParsers.parsePasv("227 Entering Passive Mode (192,168,1,5,21,42)."))
        assertEquals(-1, FtpParsers.parsePasv("227 Entering Passive Mode"))
        assertEquals(-1, FtpParsers.parsePasv("227 (1,2,3)"))
        assertEquals(4500, FtpParsers.parseEpsv("229 Entering Extended Passive Mode (|||4500|)."))
        assertEquals(-1, FtpParsers.parseEpsv("229 без скобок"))
    }
}
