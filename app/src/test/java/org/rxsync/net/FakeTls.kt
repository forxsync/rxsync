package org.rxsync.net

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.KeyManager
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.security.auth.x500.X500Principal
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/**
 * Самоподписанный сертификат и контексты TLS для поддельного FTPS-сервера.
 *
 * [context] — BCJSSE (как у приложения), для TLS 1.2/1.3. Для устаревших
 * TLS 1.1/1.0 BCJSSE-сервер по своей политике не выбирает ни один шифр
 * (проверено raw-рукопожатием), поэтому для режима совместимости используется
 * [sunContext] — SunJSSE (JDK 17 ещё поддерживает TLS 1.0/1.1; системный
 * запрет jdk.tls.disabledAlgorithms на время теста снимается).
 */
object FakeTls {

    val certificate: X509Certificate
    private val serverKeyManagers: Array<KeyManager>

    /** Контекст BCJSSE (TLS 1.2/1.3). */
    val context: SSLContext

    init {
        FtpTls.ensure()
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()
        val subject = X500Principal("CN=fake-ftps.local")
        val now = System.currentTimeMillis()
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger.valueOf(1L),
            Date(now - 3_600_000L),
            Date(now + 86_400_000L),
            subject,
            kp.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
        certificate = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        val ks = KeyStore.getInstance(KeyStore.getDefaultType())
        ks.load(null, null)
        ks.setKeyEntry("server", kp.private, "changeit".toCharArray(), arrayOf(certificate))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, "changeit".toCharArray())
        serverKeyManagers = kmf.keyManagers
        context = SSLContext.getInstance("TLS", FtpTls.PROVIDER)
        context.init(serverKeyManagers, null, SecureRandom())
    }

    /** Контекст SunJSSE (для устаревших TLS 1.1/1.0 на сервере). */
    fun sunContext(): SSLContext {
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(serverKeyManagers, null, SecureRandom())
        return ctx
    }

    /** Отпечаток SHA-256 DER-кодировки сертификата, hex без разделителей (как в FtpClient). */
    fun fingerprintHex(): String {
        val d = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        return d.joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
    }
}
