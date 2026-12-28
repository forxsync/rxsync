package org.rxsync.net

import android.content.Context
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.PublicKey
import java.security.Security
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeoutException
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Factory
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.kex.KeyExchange
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.UserAuthException
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.data.Profile
import org.rxsync.data.Secrets
import org.rxsync.data.SshAuth
import org.rxsync.data.SshConfig
import org.rxsync.data.SshKey
import org.rxsync.data.SshKeys
import org.rxsync.data.SshKnownHosts
import org.rxsync.util.Io

/**
 * SSH-подключение (sshj): проверка ключа сервера по общему списку known_hosts,
 * вход по ключу или паролю, таймауты и keepalive.
 */
object Ssh {

    /** Ошибка SSH с готовым для пользователя текстом. */
    class SshException(message: String) : Exception(message)

    /** Ключ сервера не совпал с сохранённым: подключение остановлено до сброса доверия. */
    class HostKeyChangedException(
        val host: String,
        val port: Int,
        val oldFingerprint: String,
        val newFingerprint: String,
        val keyType: String
    ) : Exception(
        org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_hostkey_changed, host, port, oldFingerprint, newFingerprint, keyType)
    )

    /** Вопросы к пользователю во время проверки ключа сервера. Вызывается из рабочего потока. */
    interface HostKeyPrompt {
        /** Первое подключение к host:port. true — доверять и запомнить отпечаток. */
        fun confirmNew(host: String, port: Int, keyType: String, fingerprint: String): Boolean

        /** true — спросить пользователя нельзя (запуск в фоне): отказ с понятной подсказкой. */
        fun silent(): Boolean = false
    }

    private const val CONNECT_TIMEOUT_MS = 15000
    private const val READ_TIMEOUT_MS = 15000
    private const val KEEPALIVE_SEC = 30

    @Volatile
    private var providerReady = false

    /**
     * Полный Bouncy Castle вместо урезанного системного: sshj нужен X25519 и Ed25519.
     * Системный провайдер "BC" на Android не содержит этих алгоритмов.
     */
    @Synchronized
    fun ensureProvider() {
        if (providerReady) return
        try {
            val existing = Security.getProvider("BC")
            if (existing != null && existing.javaClass.name.startsWith("org.bouncycastle")) {
                providerReady = true
                return
            }
            if (existing != null) Security.removeProvider("BC")
            Security.addProvider(org.bouncycastle.jce.provider.BouncyCastleProvider())
            providerReady = true
        } catch (e: Throwable) {
            // Повторим при следующем подключении.
        }
    }

    private class Verifier(
        private val ctx: Context,
        private val host: String,
        private val port: Int,
        private val prompt: HostKeyPrompt
    ) : HostKeyVerifier {
        var changed: HostKeyChangedException? = null
        var declined = false

        override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
            val type = keyTypeOf(key)
            val fp = SshKeys.fingerprint(key)
            val known = SshKnownHosts.get(ctx, host, port)
            if (known != null) {
                if (known.fingerprint == fp) return true
                changed = HostKeyChangedException(host, port, known.fingerprint, fp, type)
                return false
            }
            val ok = prompt.confirmNew(host, port, type, fp)
            if (ok) {
                SshKnownHosts.trust(ctx, host, port, type, fp)
                return true
            }
            declined = true
            return false
        }

        override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
    }

    /**
     * Настройки sshj: к его списку обменов ключами добавляются гибриды с NTRU Prime
     * (оба имени sntrup761x25519-sha512) сразу после mlkem768x25519-sha256, а если
     * ML-KEM на устройстве недоступен — первыми. Порядок списка — порядок выбора.
     */
    private fun config(): DefaultConfig {
        val config = DefaultConfig()
        if (!Sntrup761X25519Sha512.isSupported()) return config
        val algorithms = ArrayList<Factory.Named<KeyExchange>>(config.keyExchangeFactories)
        val at = if (algorithms.firstOrNull()?.name == SshKex.HYBRID) 1 else 0
        algorithms.add(at, Sntrup761X25519Sha512Factory(Sntrup761X25519Sha512.IANA_NAME))
        algorithms.add(at + 1, Sntrup761X25519Sha512Factory(Sntrup761X25519Sha512.OPENSSH_NAME))
        config.keyExchangeFactories = algorithms
        return config
    }

    private fun keyTypeOf(key: PublicKey): String = try {
        KeyType.fromKey(key).toString()
    } catch (e: Exception) {
        "unknown"
    }

    /** Подключается по SSH-настройкам обзора профиля. */
    fun connect(ctx: Context, profile: Profile, prompt: HostKeyPrompt): SSHClient =
        connect(ctx, profile, SshConfig.browse(profile), prompt)

    /**
     * Подключается по заданному SSH-подключению профиля ([SshConfig.Conn]); потоки и сокеты
     * при ошибке закрываются. Пароль берётся из Secrets по виду подключения и сразу затирается.
     */
    fun connect(ctx: Context, profile: Profile, conn: SshConfig.Conn, prompt: HostKeyPrompt): SSHClient {
        ensureProvider()
        val host = conn.host
        if (host.isEmpty()) throw SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_no_host))
        val port = conn.port
        val user = conn.user
        if (user.isEmpty()) throw SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_no_user))

        val ssh = SSHClient(config())
        ssh.connectTimeout = CONNECT_TIMEOUT_MS
        ssh.timeout = READ_TIMEOUT_MS
        val verifier = Verifier(ctx, host, port, prompt)
        ssh.addHostKeyVerifier(verifier)
        // Обмен ключами, который выбрал сервер: sshj отдаёт его проверяющему алгоритмов.
        val kex = AtomicReference("")
        ssh.addAlgorithmsVerifier { alg ->
            kex.set(alg.keyExchangeAlgorithm)
            true
        }
        try {
            ssh.connect(host, port)
        } catch (e: Exception) {
            closeQuietly(ssh)
            verifier.changed?.let { throw it }
            if (verifier.declined) {
                throw SshException(
                    if (prompt.silent()) {
                        org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_hostkey_sched)
                    } else {
                        org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_cancelled)
                    }
                )
            }
            throw SshException(describe(e, host, port))
        }
        SshKex.remember(ctx, profile.id, host, port, kex.get())
        try {
            ssh.connection.keepAlive.keepAliveInterval = KEEPALIVE_SEC
        } catch (ignored: Exception) {
            // Интервал keep-alive не критичен: соединение работает и без него.
        }
        try {
            if (conn.auth == SshAuth.PASSWORD) {
                val pass = SshConfig.password(ctx, profile, conn)
                try {
                    if (pass.isEmpty()) throw SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_no_pass))
                    ssh.authPassword(user, pass)
                } finally {
                    KeystoreSecret.wipe(pass)
                }
            } else {
                val key: SshKey = SshKeys.get(ctx, conn.keyId)
                    ?: throw SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_key_missing))
                val pem = SshKeys.privatePem(ctx, key)
                    ?: throw SshException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_key_decrypt))
                val pass = Secrets.keyPassphrase(ctx, key.id)
                val kp = try {
                    SshKeys.parse(pem, pass)
                } finally {
                    KeystoreSecret.wipe(pass)
                }
                ssh.authPublickey(user, ssh.loadKeys(kp))
            }
        } catch (e: SshException) {
            closeQuietly(ssh)
            throw e
        } catch (e: Exception) {
            closeQuietly(ssh)
            throw SshException(describeAuth(e, user, host))
        }
        return ssh
    }

    fun closeQuietly(ssh: SSHClient?) {
        if (ssh == null) return
        Io.close { ssh.disconnect() }
        Io.close(ssh)
    }

    /** Понятный текст для сетевых ошибок подключения. */
    fun describe(e: Throwable, host: String, port: Int): String {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth < 6) {
            when (t) {
                is SocketTimeoutException -> return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_timeout, host, port)
                is UnknownHostException -> return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_not_found, host)
                is ConnectException -> return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_refused, host, port)
                is NoRouteToHostException -> return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_no_route, host, port)
                is TimeoutException -> return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_timeout, host, port)
            }
            t = t.cause
            depth++
        }
        val msg = (e.message ?: "").trim()
        if (msg.contains("Unable to reach a settlement", ignoreCase = true)) {
            return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_cipher)
        }
        if (msg.contains("Connection refused", ignoreCase = true)) {
            return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_refused, host, port)
        }
        if (msg.contains("host key", ignoreCase = true) || msg.contains("HostKey", ignoreCase = true)) {
            return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_hostkey)
        }
        return if (msg.isEmpty()) org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_conn, host, port) else trimMsg(msg)
    }

    private fun describeAuth(e: Throwable, user: String, host: String): String {
        if (e is UserAuthException) {
            return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_login, user, host)
        }
        val msg = (e.message ?: "").trim()
        if (msg.contains("Auth", ignoreCase = true)) {
            return org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err_login, user, host)
        }
        return if (msg.isEmpty()) org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_err) else trimMsg(msg)
    }

    fun trimMsg(msg: String): String {
        val one = msg.replace('\n', ' ').trim()
        return if (one.length > 200) one.substring(0, 200) + "…" else one
    }
}
