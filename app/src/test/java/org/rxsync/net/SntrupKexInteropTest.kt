package org.rxsync.net

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Factory as SshFactory
import net.schmizz.sshj.transport.kex.KeyExchange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Интероперабельность обмена sntrup761x25519-sha512 с настоящим OpenSSH-сервером.
 *
 * Тест сам поднимает локальный sshd (OpenSSH 8.5+) с единственным обменом
 * `sntrup761x25519-sha512@openssh.com` и подключается к нему через sshj с фабрикой
 * приложения (та же, что Ssh.kt вставляет в список обменов). Проверяется:
 *  - согласован именно sntrup761x25519-sha512@openssh.com;
 *  - подпись сервера под обменным хешем прошла (иначе sshd разорвал бы соединение);
 *  - после обмена выполняется команда и читается её вывод.
 *
 * Нужен sshd (RXSYNC_SSHD, OPENSSH99_DIR/sbin/sshd или системный) и ssh-keygen; авторизация — по ключу, сгенерированному
 * самим тестом (AuthorizedKeysFile в конфиге), поэтому стенд не зависит от
 * существующих пользователей машины. Без sshd/ssh-keygen тест пропускается (Assume).
 * На GitHub Actions sshd есть в образе ubuntu-latest — тест работает и там.
 */
class SntrupKexInteropTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /**
     * Путь к sshd: переменная RXSYNC_SSHD (полный путь), иначе
     * OPENSSH99_DIR/sbin/sshd, иначе системный.
     */
    private fun sshdPath(): String? {
        val candidates = buildList {
            System.getenv("RXSYNC_SSHD")?.let { add(it) }
            val dir = System.getenv("OPENSSH99_DIR")
            if (dir != null) add("$dir/sbin/sshd")
            add("/usr/sbin/sshd")
            add("/usr/bin/sshd")
        }
        return candidates.firstOrNull { File(it).canExecute() }
    }

    private fun sshKeygenPath(): String? {
        val candidates = buildList {
            val dir = System.getenv("OPENSSH99_DIR")
            if (dir != null) add("$dir/bin/ssh-keygen")
            add("/usr/bin/ssh-keygen")
            add("/usr/local/bin/ssh-keygen")
        }
        return candidates.firstOrNull { File(it).canExecute() }
    }

    @Test
    fun keyExchangeWithLocalOpenSsh() {
        val sshd = sshdPath()
        val keygen = sshKeygenPath()
        Assume.assumeTrue("sshd не установлен — тест пропущен", sshd != null)
        Assume.assumeTrue("ssh-keygen не установлен — тест пропущен", keygen != null)

        val dir = tmp.newFolder("sshd")
        val hostKey = File(dir, "hostkey")
        val keyProc = ProcessBuilder(keygen, "-q", "-t", "ed25519", "-N", "", "-f", hostKey.absolutePath)
            .redirectErrorStream(true).start()
        assertTrue(
            "ssh-keygen должен завершиться успешно",
            keyProc.waitFor(30, TimeUnit.SECONDS) && keyProc.exitValue() == 0
        )

        // Авторизация по ключу: создаём пару ключей здесь же, чтобы не зависеть
        // от существующих пользователей машины (на GitHub Actions rsxtest нет).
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

        val port = 22222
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
            KexAlgorithms sntrup761x25519-sha512@openssh.com,curve25519-sha256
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
            // Ждём порт (не дольше 10 секунд).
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

            // Список обменов как в Ssh.kt: sntrup (имя OpenSSH) первым.
            val cfg = DefaultConfig()
            val algs = ArrayList<SshFactory.Named<KeyExchange>>(cfg.keyExchangeFactories)
            algs.add(0, Sntrup761X25519Sha512Factory(Sntrup761X25519Sha512.OPENSSH_NAME))
            cfg.keyExchangeFactories = algs

            val ssh = SSHClient(cfg)
            ssh.connectTimeout = 10_000
            ssh.timeout = 10_000
            ssh.addHostKeyVerifier(object : net.schmizz.sshj.transport.verification.HostKeyVerifier {
                override fun verify(hostname: String, port: Int, key: java.security.PublicKey): Boolean = true
                override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
            }) // доверяем: проверяется сам обмен
            val negotiated = AtomicReference("")
            ssh.addAlgorithmsVerifier { alg ->
                negotiated.set(alg.keyExchangeAlgorithm)
                true
            }
            try {
                ssh.connect("127.0.0.1", port)
                ssh.authPublickey(user, ssh.loadKeys(clientKey.absolutePath))
                assertEquals(
                    "должен быть согласован sntrup761x25519-sha512@openssh.com",
                    Sntrup761X25519Sha512.OPENSSH_NAME,
                    negotiated.get()
                )
                val session = ssh.startSession()
                session.exec("echo interop-ok")
                val out = session.inputStream.bufferedReader().readText().trim()
                assertEquals("вывод команды после обмена", "interop-ok", out)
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
