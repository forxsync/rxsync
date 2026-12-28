package org.rxsync.net

import java.io.IOException
import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Пошаговое поведение FtpClient против поддельного FTP-сервера на loopback.
 * Тесты фиксируют сегодняшний порядок команд, разбор ответов и ошибки.
 * Сообщения Str.get в JVM пустые — проверяются типы исключений, коды и
 * непустота только там, где есть английский запасной текст (ifEmpty).
 */
class FtpClientScriptTest {

    private var server: FakeFtpServer? = null

    @After
    fun tearDown() {
        server?.stop()
        server = null
    }

    private fun client(ftps: Boolean = false, expected: String? = null, legacy: Boolean = false) =
        FtpClient(ftps, expected, null, legacy)

    @Test
    fun loginSendsUserPassTypeAndQuit() {
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "USER alice" -> s.reply("331 Password required")
                cmd == "PASS secret" -> s.reply("230 Logged in")
                cmd == "TYPE I" -> s.reply("200 Type set")
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        c.login("alice", "secret".toCharArray())
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(
            listOf("USER alice", "PASS secret", "TYPE I", "QUIT"),
            server!!.received
        )
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun anonymousLoginUsesDefaultEmail() {
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "USER anonymous" -> s.reply("331 Password required")
                cmd == "PASS rxsync@example.org" -> s.reply("230 Logged in")
                cmd == "TYPE I" -> s.reply("200 ok")
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        c.login("", "".toCharArray())
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(
            listOf("USER anonymous", "PASS rxsync@example.org", "TYPE I", "QUIT"),
            server!!.received
        )
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun mlsdListingWithPathParsesEntries() {
        val entries = runListingScenario(
            mlsdAction = "listing",
            mlsdText = "type=dir;size=0; photos\r\ntype=file;size=123; a.txt\r\n"
        )
        assertEquals(2, entries.size)
        val dir = entries[0]
        assertEquals("photos", dir.name)
        assertTrue(dir.dir)
        val file = entries[1]
        assertEquals("a.txt", file.name)
        assertEquals(123L, file.size)
    }

    /** Общий сценарий листинга: PASV отдаёт порт, MLSD/LIST отвечает 150+данные+226. */
    private fun runListingScenario(
        mlsdAction: String,
        mlsdText: String
    ): List<FtpClient.Entry> {
        var passive: ServerSocket? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "PASV" -> passive = s.pasv()
                cmd.startsWith("MLSD") -> when (mlsdAction) {
                    "listing" -> s.listing(passive!!, mlsdText)
                    "500" -> s.reply("500 No MLSD")
                    else -> s.reply("500 unexpected action")
                }
                cmd.startsWith("LIST") -> s.listing(passive!!, mlsdText)
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        val entries = c.listEntries("/")
        c.close()
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
        return entries
    }

    @Test
    fun mlsdFallbackToCwdAndList() {
        var passive: ServerSocket? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "PASV" -> passive = s.pasv()
                cmd == "MLSD /" || cmd == "MLSD" -> s.reply("500 No MLSD")
                cmd == "CWD /" -> s.reply("250 ok")
                cmd == "LIST" -> s.listing(
                    passive!!,
                    "drwxr-xr-x 2 user group 4096 Jan 01 12:00 photos\r\n" +
                        "-rw-r--r-- 1 user group 12345 Jan 01 2024 report.pdf\r\n"
                )
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        val entries = c.listEntries("/")
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(
            listOf("PASV", "MLSD /", "CWD /", "PASV", "MLSD", "PASV", "LIST", "QUIT"),
            server!!.received
        )
        assertEquals(2, entries.size)
        assertEquals("photos", entries[0].name)
        assertTrue(entries[0].dir)
        assertEquals("report.pdf", entries[1].name)
        assertEquals(12345L, entries[1].size)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun epsvUsedWhenPasvUnsupported() {
        var passive: ServerSocket? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "PASV" -> s.reply("500 PASV not supported")
                cmd == "EPSV" -> {
                    val d = ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
                    passive = d
                    s.epsv(d)
                }
                cmd == "MLSD /" || cmd == "MLSD" -> s.reply("500 No MLSD")
                cmd == "CWD /" -> s.reply("250 ok")
                cmd == "LIST" -> s.listing(passive!!, "-rw-r--r-- 1 u g 10 Jan 01 12:00 x.txt\r\n")
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        val entries = c.listEntries("")
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertTrue(
            "EPSV должен использоваться после отказа PASV: ${server!!.received}",
            server!!.received.contains("EPSV")
        )
        assertEquals(1, entries.size)
        assertEquals("x.txt", entries[0].name)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun badLoginThrowsFtpException530() {
        server = FakeFtpServer("220 ready") { cmd, s ->
            if (cmd == "USER bob") s.reply("530 Login incorrect") else s.reply("500 unexpected: $cmd")
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        try {
            c.login("bob", "pw".toCharArray())
            fail("ожидался FtpException 530")
        } catch (e: FtpClient.FtpException) {
            assertEquals(530, e.code)
        } finally {
            c.close()
        }
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun cwdFailureThrowsFtpException550() {
        server = FakeFtpServer("220 ready") { cmd, s ->
            if (cmd == "CWD /") s.reply("550 No such directory") else s.reply("500 unexpected: $cmd")
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        try {
            c.cwd("/")
            fail("ожидался FtpException 550")
        } catch (e: FtpClient.FtpException) {
            assertEquals(550, e.code)
        } finally {
            c.close()
        }
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun mlsdPath550FallsBackToListingWithoutPath() {
        var passive: ServerSocket? = null
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "PASV" -> passive = s.pasv()
                cmd == "MLSD /" -> s.reply("550 Permission denied")
                cmd == "CWD /" -> s.reply("250 ok")
                cmd == "MLSD" -> s.listing(
                    passive!!,
                    "type=dir;size=0; photos\r\ntype=file;size=7; c.txt\r\n"
                )
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        val entries = c.listEntries("/")
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(listOf("PASV", "MLSD /", "CWD /", "PASV", "MLSD", "QUIT"), server!!.received)
        assertEquals(2, entries.size)
        assertEquals("photos", entries[0].name)
        assertTrue(entries[0].dir)
        assertEquals("c.txt", entries[1].name)
        assertEquals(7L, entries[1].size)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun typeIFailureThrowsIo() {
        server = FakeFtpServer("220 ready") { cmd, s ->
            when {
                cmd == "USER u" -> s.reply("331 pw")
                cmd == "PASS p" -> s.reply("230 ok")
                cmd == "TYPE I" -> s.reply("504 Command not implemented for that parameter")
                cmd == "QUIT" -> s.reply("221 Bye")
                else -> s.reply("500 unexpected: $cmd")
            }
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        try {
            c.login("u", "p".toCharArray())
            fail("ожидался IOException на TYPE I")
        } catch (e: IOException) {
            assertTrue("сообщение должно содержать код 504: ${e.message}", e.message!!.contains("504"))
        } finally {
            c.close()
        }
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun serverDropMidCommandThrowsIo() {
        server = FakeFtpServer("220 ready") { cmd, s ->
            if (cmd == "USER u") s.drop()
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        try {
            c.login("u", "p".toCharArray())
            fail("ожидался IOException при обрыве")
        } catch (e: IOException) {
            // Str.get в JVM пуст — тип исключения и есть проверка.
        } finally {
            c.close()
        }
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun multilineGreetingParsed() {
        server = FakeFtpServer("220-Welcome\r\n220 Ready") { cmd, s -> s.reply("500 unexpected: $cmd") }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(listOf("QUIT"), server!!.received)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }

    @Test
    fun quitSentOnClose() {
        server = FakeFtpServer("220 ready") { cmd, s ->
            if (cmd == "QUIT") s.reply("221 Bye") else s.reply("500 unexpected: $cmd")
        }
        val c = client()
        c.connect("127.0.0.1", server!!.port)
        c.close()
        assertTrue("сервер должен завершить цикл", server!!.awaitFinished(5000))
        assertEquals(listOf("QUIT"), server!!.received)
        assertTrue(server!!.errorText(), server!!.errorText().isEmpty())
    }
}
