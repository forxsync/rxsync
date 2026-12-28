package org.rxsync.net

import android.content.Context
import androidx.core.content.edit
import java.security.Security
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider

/**
 * TLS для FTPS на Bouncy Castle (провайдер BCJSSE): системный стек Android
 * с 15-й версии не даёт приложениям TLS 1.0/1.1, а старые FTP-серверы (например,
 * ReadyNAS) выше TLS 1.0 не поднимаются. BCJSSE не зависит от версии Android
 * и в TLS 1.3 предлагает постквантовый гибрид X25519MLKEM768.
 *
 * Один общий [SSLContext] на приложение: канал данных возобновляет сессию канала
 * управления (этого требуют vsftpd с `require_ssl_reuse=YES` и FileZilla Server),
 * а повторные подключения к тому же серверу — сессию прошлого подключения.
 * Послабления для устаревших серверов (снятие запрета TLS 1.0/1.1 из
 * `jdk.tls.disabledAlgorithms`, DH от 1024 бит, возобновление сессии без Extended
 * Master Secret — `jdk.tls.allowLegacyResumption`) включает [ensureLegacy].
 * BCJSSE читает эти свойства один раз при загрузке классов, а своих ограничений для
 * отдельного сокета, которые могли бы разрешить запрещённое свойством, у него нет
 * (BCAlgorithmConstraints, заданные сокету, только сужают список), поэтому послабления
 * включаются один раз при запуске приложения ([org.rxsync.app.App]) — и «Режим
 * совместимости» работает сразу после галочки в профиле, без перезапуска приложения.
 * На современные подключения это не влияет: каждой версии TLS — свой общий контекст
 * ([sharedContext]), а список версий в рукопожатии задаётся явно: TLS 1.3/1.2 у
 * обычных профилей ([MODERN]) и только TLS 1.1/1.0 у режима совместимости ([LEGACY]).
 */
object FtpTls {

    /** Провайдер BCJSSE (Bouncy Castle JSSE). */
    const val PROVIDER = "BCJSSE"

    /** Современные версии: предлагаются первыми. */
    val MODERN = arrayOf("TLSv1.3", "TLSv1.2")

    /** Устаревшие версии: только для серверов, которые не понимают TLS 1.2/1.3. */
    val LEGACY = arrayOf("TLSv1.1", "TLSv1")

    private const val PREFS = "rxsync_ftp_tls"
    private const val DISABLED = "jdk.tls.disabledAlgorithms"

    /**
     * Запреты BCJSSE, когда свойство `jdk.tls.disabledAlgorithms` не задано (на Android
     * штатного файла java.security нет): тот же список BCJSSE по умолчанию, но без TLSv1,
     * TLSv1.1 и SSLv3 — иначе BCJSSE сам запрещает устаревшие версии.
     */
    private const val DEFAULT_DISABLED =
        "DTLSv1.0, RC4, DES, MD5withRSA, DH keySize < 1024, EC keySize < 224, " +
            "3DES_EDE_CBC, anon, NULL, ECDH"

    @Volatile
    private var ready = false

    @Volatile
    private var legacyApplied = false

    /** Общий контекст TLS для современных подключений (TLS 1.3/1.2). */
    @Volatile
    private var sharedModern: SSLContext? = null

    /** Общий контекст TLS для «Режима совместимости» (TLS 1.1/1.0). */
    @Volatile
    private var sharedLegacy: SSLContext? = null

    /** Короткая запись версии TLS: "TLSv1.2" → "1.2", "TLSv1" → "1.0". */
    fun shortVersion(protocol: String): String {
        val p = protocol.removePrefix("TLSv").removePrefix("TLS")
        return if (p == "1" || p.isEmpty()) "1.0" else p
    }

    /** Версия устаревшая (TLS 1.0 или 1.1): соединение защищено слабо. */
    fun isLegacy(protocol: String): Boolean {
        val v = shortVersion(protocol)
        return v == "1.1" || v == "1.0"
    }

    /** Готовит провайдер BCJSSE; один раз за запуск. Послаблений для старых серверов не включает. */
    @Synchronized
    fun ensure() {
        if (ready) return
        try {
            Ssh.ensureProvider()
            if (Security.getProvider(PROVIDER) == null) {
                Security.addProvider(BouncyCastleJsseProvider())
            }
            ready = true
        } catch (e: Throwable) {
            // Не удалось — подключение пойдёт без BCJSSE и сообщит обычную ошибку TLS.
        }
    }

    /**
     * Включает послабления для устаревших серверов («Режим совместимости»).
     * BCJSSE читает свойства процесса ниже один раз при загрузке своих классов, поэтому
     * вызывать это нужно до первого FTPS-подключения: [org.rxsync.app.App] делает это при
     * каждом запуске — тогда галочка «Режим совместимости» в профиле действует сразу, без
     * перезапуска приложения. Современные подключения идут со своим контекстом
     * ([sharedContext] без параметра) и предлагают только TLS 1.3/1.2 ([MODERN]).
     */
    @Synchronized
    fun ensureLegacy() {
        if (legacyApplied) {
            ensure()
            return
        }
        try {
            // До загрузки классов BCJSSE: убирает TLSv1/TLSv1.1 из запретов провайдера.
            allowLegacyProtocols()
            // BCJSSE по умолчанию требует DH не меньше 2048 бит; у старых серверов 1024.
            System.setProperty("org.bouncycastle.jsse.client.dh.minimumPrimeBits", "1024")
            System.setProperty("org.bouncycastle.jsse.client.dh.unrestrictedGroups", "true")
            // Возобновление сессии TLS 1.0/1.1 без Extended Master Secret: по RFC 7627
            // BCJSSE по умолчанию его запрещает, и каждый канал данных заново проходит
            // полное рукопожатие с обменом ключами (на слабом сервере — около 2 секунд).
            System.setProperty("jdk.tls.allowLegacyResumption", "true")
            legacyApplied = true
        } catch (e: Throwable) {
            // Не удалось — подключение в режиме совместимости сообщит обычную ошибку TLS.
        }
        ensure()
    }

    /**
     * До загрузки классов BCJSSE убирает TLSv1 и TLSv1.1 из `jdk.tls.disabledAlgorithms`:
     * иначе провайдер не даст включить эти версии даже явно. Остальные запреты остаются.
     * Если свойства нет (Android), записывается список BCJSSE по умолчанию без этих версий:
     * без явного значения BCJSSE взял бы свой список с TLSv1/TLSv1.1, и откат на них
     * кончался бы ошибкой «No usable protocols enabled».
     */
    private fun allowLegacyProtocols() {
        val value = Security.getProperty(DISABLED)
        if (value == null) {
            Security.setProperty(DISABLED, DEFAULT_DISABLED)
            return
        }
        val items = value.split(',').map { it.trim() }
        val kept = items.filter { it != "TLSv1" && it != "TLSv1.1" && it != "SSLv3" }
        if (kept.size != items.size) Security.setProperty(DISABLED, kept.joinToString(", "))
    }

    /**
     * Контекст TLS на BCJSSE со своим проверяющим сертификат (проверка идёт по отпечатку).
     * При [legacy] (режим совместимости) включает послабления для старых серверов.
     */
    fun context(tm: X509TrustManager, legacy: Boolean = false): SSLContext {
        if (legacy) ensureLegacy() else ensure()
        val ctx = SSLContext.getInstance("TLS", PROVIDER)
        ctx.init(null, arrayOf<TrustManager>(tm), SecureRandom())
        return ctx
    }

    /**
     * Общий контекст для FTPS-подключений: создаётся один раз на режим, поэтому BCJSSE
     * не перепроверяет криптографию при каждом открытии папки, а кэш сессий контекста
     * позволяет возобновлять сессию при повторном подключении к тому же серверу.
     * [legacy] — «Режим совместимости» (TLS 1.1/1.0); у него свой контекст.
     */
    fun sharedContext(legacy: Boolean = false): SSLContext {
        val cached = if (legacy) sharedLegacy else sharedModern
        cached?.let { return it }
        synchronized(this) {
            val again = if (legacy) sharedLegacy else sharedModern
            again?.let { return it }
            val ctx = context(trustManager(), legacy)
            if (legacy) sharedLegacy = ctx else sharedModern = ctx
            return ctx
        }
    }

    /**
     * Проверяющий для [context]: цепочку сертификатов не проверяет — сертификат сервера
     * сверяется по отпечатку SHA-256 (TOFU, см. FtpClient). Клиентские сертификаты
     * серверу не показываются.
     */
    @android.annotation.SuppressLint("CustomX509TrustManager")
    fun trustManager(): X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {
            throw java.security.cert.CertificateException(
                org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_client_cert)
            )
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
            if (chain.isNullOrEmpty()) {
                throw java.security.cert.CertificateException(
                    org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_err_no_cert)
                )
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** Запоминает версию TLS последнего подключения к host:port по профилю. */
    fun remember(context: Context, profileId: String, host: String, port: Int, protocol: String) {
        if (protocol.isEmpty()) return
        val h = FtpLs.normalizeHost(host)
        prefs(context).edit { putString(profileId, "$h:$port|$protocol") }
    }

    /** Версия TLS последнего подключения к этому host:port; null — ещё не подключались. */
    fun last(context: Context, profileId: String, host: String, port: Int): String? {
        val value = prefs(context).getString(profileId, null) ?: return null
        val cut = value.lastIndexOf('|')
        if (cut < 0 || value.substring(0, cut) != "${FtpLs.normalizeHost(host)}:$port") return null
        return value.substring(cut + 1)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
