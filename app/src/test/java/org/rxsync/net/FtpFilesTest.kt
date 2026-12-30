package org.rxsync.net

import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.rxsync.ops.FtpOps

/**
 * Файловые команды FTP-клиента против поддельного сервера на loopback: чтение (RETR),
 * запись (STOR), удаление (DELE, RMD), переименование (RNFR, RNTO) и драйвер [FtpOps].
 */
class FtpFilesTest {

    private var server: FakeFtpServer? = null

    @After
    fun tearDown() {
        server?.stop()
        server = null
    }

    private fun client() = FtpClient(false, null, null, false)

    @Test
    fun retrReadsFileAndReplyOnClose() {
        var passive: ServerSocket? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "PASV" -> passive = s.pasv()
                cmd == "RETR /a/file.txt" -> s.listing(passive!!, "содержимое")
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        val text = c.openRead("/a/file.txt").use { it.readBytes().toString(Charsets.UTF_8) }
        c.close()
        assertEquals("содержимое", text)
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(listOf("PASV", "RETR /a/file.txt", "QUIT"), server!!.received)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun storWritesFileAndReplyOnClose() {
        var passive: ServerSocket? = null
        var stored: ByteArray? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "PASV" -> passive = s.pasv()
                cmd == "STOR /b/new.txt" -> stored = s.store(passive!!)
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        c.openWrite("/b/new.txt").use { it.write("данные".toByteArray(Charsets.UTF_8)) }
        c.close()
        assertEquals("данные", stored?.toString(Charsets.UTF_8))
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(listOf("PASV", "STOR /b/new.txt", "QUIT"), server!!.received)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun deleteAndRenameCommands() {
        server = FakeFtpServer("220 ready") { cmd, s ->
            when (cmd) {
                "DELE /a/f.txt" -> s.reply("250 Deleted")
                "RMD /a/empty" -> s.reply("250 Removed")
                "RNFR /a/old.txt" -> s.reply("350 Ready")
                "RNTO /a/new.txt" -> s.reply("250 Renamed")
                "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        c.delete("/a/f.txt", false)
        c.delete("/a/empty", true)
        c.rename("/a/old.txt", "/a/new.txt")
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(
            listOf("DELE /a/f.txt", "RMD /a/empty", "RNFR /a/old.txt", "RNTO /a/new.txt", "QUIT"),
            server!!.received
        )
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun retrFailureKeepsControlChannel() {
        var passive: ServerSocket? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when (cmd) {
                "PASV" -> passive = s.pasv()
                "RETR /none.txt" -> s.reply("550 No such file")
                "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        try {
            c.openRead("/none.txt")
            fail("ожидался отказ 550")
        } catch (e: FtpClient.FtpException) {
            assertEquals(550, e.code)
        }
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(listOf("PASV", "RETR /none.txt", "QUIT"), server!!.received)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun ftpOpsListAndDelete() {
        var passive: ServerSocket? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "USER u" -> s.reply("331 Password required")
                cmd == "PASS p" -> s.reply("230 Logged in")
                cmd == "TYPE I" -> s.reply("200 Type set")
                cmd == "PASV" -> passive = s.pasv()
                cmd.startsWith("MLSD") ->
                    s.listing(passive!!, "type=dir;size=0; sub\r\ntype=file;size=5; f.txt\r\n")
                cmd == "DELE /d/f.txt" -> s.reply("250 Deleted")
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val ops = FtpOps("127.0.0.1", server!!.port, "u", false, null, null, { "p".toCharArray() })
        val entries = ops.list("/d")
        ops.delete("/d/f.txt", false)
        ops.close()
        assertEquals(2, entries.size)
        assertEquals("sub", entries[0].name)
        assertTrue(entries[0].dir)
        assertEquals("f.txt", entries[1].name)
        assertEquals(5L, entries[1].size)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }
}
