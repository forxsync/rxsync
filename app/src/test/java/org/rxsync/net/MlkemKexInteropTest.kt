package org.rxsync.net

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.kex.MLKEM768X25519SHA256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Интероперабельность гибрида `mlkem768x25519-sha256` (sshj) с настоящим
 * OpenSSH 9.9+.
 *
 * Тест поднимает локальный sshd, собранный из portable-исходников 9.9p1, с
 * единственным обменом `mlkem768x25519-sha256`, и подключается через sshj тем же
 * списком, что и Ssh.kt (штатный список sshj, mlkem первым). Проверяется:
 *  - согласован именно mlkem768x25519-sha256;
 *  - после обмена выполняется команда и читается её вывод.
 *
 * Нужен sshd 9.9+ (переменная RXSYNC_SSHD или OPENSSH99_DIR/sbin/sshd, по
 * умолчанию /tmp/openssh99) и ssh-keygen; при их отсутствии тест пропускается
 * (Assume). При JDK 17 sshj не находит javax.crypto.KEM, поэтому прогон требует
 * JDK 21 (в CI — job mlkem-interop).
 */
class MlkemKexInteropTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /**
     * Путь к sshd 9.9: переменная RXSYNC_SSHD (полный путь), иначе
     * OPENSSH99_DIR/sbin/sshd (по умолчанию /tmp/openssh99). Системный sshd не
     * берётся: mlkem768x25519-sha256 есть только с OpenSSH 9.9.
     */
    private fun sshdPath(): String? {
        val candidates = buildList {
            System.getenv("RXSYNC_SSHD")?.let { add(it) }
            val dir = System.getenv("OPENSSH99_DIR") ?: "/tmp/openssh99"
            add("$dir/sbin/sshd")
        }
        return candidates.firstOrNull { File(it).canExecute() }
    }

    private fun sshKeygenPath(): String? {
        val dir = System.getenv("OPENSSH99_DIR") ?: "/tmp/openssh99"
        return listOf("$dir/bin/ssh-keygen", "/tmp/openssh99/bin/ssh-keygen", "/usr/bin/ssh-keygen")
            .firstOrNull { File(it).canExecute() }
    }

    @Test
    fun keyExchangeWithOpenSsh99() {
        val sshd = sshdPath()
        val keygen = sshKeygenPath()
        Assume.assumeTrue("sshd 9.9 не собран — тест пропущен", sshd != null)
        Assume.assumeTrue("ssh-keygen не установлен — тест пропущен", keygen != null)
        // На JDK 17 нет javax.crypto.KEM — sshj не может выполнить ML-KEM.
        // Прогон интеропа — на стенде с JDK 21 (см. отчёт аудита).
        Assume.assumeTrue(
            "ML-KEM-768 недоступен на этом JDK — тест пропущен",
            MLKEM768X25519SHA256.isSupported()
        )

        val dir = tmp.newFolder("mlkem")
        val hostKey = File(dir, "hostkey")
        val keyProc = ProcessBuilder(keygen, "-q", "-t", "ed25519", "-N", "", "-f", hostKey.absolutePath)
            .redirectErrorStream(true).start()
        assertTrue(
            "ssh-keygen должен завершиться успешно",
            keyProc.waitFor(30, TimeUnit.SECONDS) && keyProc.exitValue() == 0
        )

        // Авторизация по ключу, чтобы не зависеть от пользователей машины.
        val whoami = ProcessBuilder("whoami").redirectErrorStream(true).start()
        val user = whoami.inputStream.bufferedReader().readText().trim()
        whoami.waitFor(10, TimeUnit.SECONDS)
        Assume.assumeTrue("whoami не сработал — тест пропущен", user.isNotEmpty())

        val clientKey = File(dir, "clientkey")
        val ckProc = ProcessBuilder(keygen, "-q", "-t", "ed25519", "-N", "", "-f", clientKey.absolutePath)
            .redirectErrorStream(true).start()
        assertTrue(
            "ssh-keygen для клиента должен завершиться успешно",
            ckProc.waitFor(30, TimeUnit.SECONDS) && ckProc.exitValue() == 0
        )
        val authorizedKeys = File(dir, "authorized_keys")
        authorizedKeys.writeText(File("${clientKey.absolutePath}.pub").readText().trim() + "\n")

        val port = 22223
        val config = File(dir, "sshd_config")
        config.writeText(
            """
            Port $port
            ListenAddress 127.0.0.1
            HostKey ${hostKey.absolutePath}
            PidFile ${File(dir, "sshd.pid").absolutePath}
            PermitRootLogin yes
            PasswordAuthentication no
            PubkeyAuthentication yes
            AuthorizedKeysFile ${authorizedKeys.absolutePath}
            KexAlgorithms mlkem768x25519-sha256
            StrictModes no
            UsePAM no
            LogLevel ERROR
            """.trimIndent()
        )
        val proc = ProcessBuilder(sshd, "-D", "-f", config.absolutePath)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(File(dir, "sshd.log")))
            .start()
        try {
            val deadline = System.currentTimeMillis() + 10_000
            var portUp = false
            while (System.currentTimeMillis() < deadline) {
                val probe = try {
                    java.net.Socket("127.0.0.1", port).use { true }
                } catch (e: Exception) {
                    false
                }
                if (probe) {
                    portUp = true
                    break
                }
                Thread.sleep(200)
            }
            Assume.assumeTrue("sshd не поднялся — тест пропущен", portUp)

            val cfg = DefaultConfig()
            val ssh = SSHClient(cfg)
            ssh.connectTimeout = 10_000
            ssh.timeout = 10_000
            ssh.addHostKeyVerifier(object : net.schmizz.sshj.transport.verification.HostKeyVerifier {
                override fun verify(hostname: String, port: Int, key: java.security.PublicKey): Boolean = true
                override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
            })
            val negotiated = AtomicReference("")
            ssh.addAlgorithmsVerifier { alg ->
                negotiated.set(alg.keyExchangeAlgorithm)
                true
            }
            try {
                ssh.connect("127.0.0.1", port)
                ssh.authPublickey(user, ssh.loadKeys(clientKey.absolutePath))
                assertEquals(
                    "должен быть согласован mlkem768x25519-sha256",
                    MLKEM768X25519SHA256.Factory().name,
                    negotiated.get()
                )
                val session = ssh.startSession()
                session.exec("echo mlkem-ok")
                val out = session.inputStream.bufferedReader().readText().trim()
                assertEquals("вывод команды после обмена", "mlkem-ok", out)
                session.close()
            } finally {
                try {
                    ssh.disconnect()
                } catch (ignored: Exception) {
                }
            }
        } finally {
            proc.destroy()
            proc.waitFor(5, TimeUnit.SECONDS)
        }
    }
}
