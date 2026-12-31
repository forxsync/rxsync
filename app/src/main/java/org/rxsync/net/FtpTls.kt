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

/** TLS для FTPS на Bouncy Castle (провайдер BCJSSE): системный стек Android не даёт приложениям TLS
 * 1.0/1.1, а старые FTP-серверы выше не поднимаются. */
object FtpTls {

    const val PROVIDER = "BCJSSE"

    val MODERN = arrayOf("TLSv1.3", "TLSv1.2")

    val LEGACY = arrayOf("TLSv1.1", "TLSv1")

    private const val PREFS = "rxsync_ftp_tls"
    private const val DISABLED = "jdk.tls.disabledAlgorithms"

    private const val DEFAULT_DISABLED =
        "DTLSv1.0, RC4, DES, MD5withRSA, DH keySize < 1024, EC keySize < 224, " +
            "3DES_EDE_CBC, anon, NULL, ECDH"

    @Volatile
    private var ready = false

    @Volatile
    private var legacyApplied = false

    @Volatile
    private var sharedModern: SSLContext? = null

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

    /** Включает послабления для устаревших серверов («Режим совместимости»). */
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

    /** Контекст TLS на BCJSSE со своим проверяющим сертификат (проверка идёт по отпечатку). При
     * [legacy] (режим совместимости) включает послабления для старых серверов. */
    fun context(tm: X509TrustManager, legacy: Boolean = false): SSLContext {
        if (legacy) ensureLegacy() else ensure()
        val ctx = SSLContext.getInstance("TLS", PROVIDER)
        ctx.init(null, arrayOf<TrustManager>(tm), SecureRandom())
        return ctx
    }

    /** Общий контекст FTPS на режим: кэш сессий возобновляет сессию, [legacy] — свой контекст. */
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

    /** Проверяющий для [context]: цепочку сертификатов не проверяет — сертификат сервера сверяется
     * по отпечатку SHA-256 (TOFU, см. */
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
