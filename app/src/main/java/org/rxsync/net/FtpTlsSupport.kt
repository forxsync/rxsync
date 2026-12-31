package org.rxsync.net

import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import org.bouncycastle.tls.AlertDescription
import org.bouncycastle.tls.TlsFatalAlert
import org.bouncycastle.tls.TlsFatalAlertReceived

/**
 * Разбор ошибок рукопожатия TLS и отпечаток сертификата FTPS-сервера.
 * Нужны [FtpClient]: по ошибке рукопожатия выбирается режим совместимости,
 * а канал данных сверяется с отпечатком канала управления.
 */
internal object FtpTlsSupport {

    /**
     * Рукопожашение TLS не состоялось по вине выбранной версии или шифров: alert
     * (в том числе internal_error — так отвечает OpenSSL на неподдерживаемую версию)
     * или ошибка рукопожатия JSSE. В режиме совместимости это значит, что сервер
     * устаревшие TLS 1.0/1.1 не принимает. Обрыв соединения — не повод так считать.
     */
    fun handshakeRejected(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            if (t is SSLHandshakeException || t is TlsFatalAlertReceived || t is TlsFatalAlert) return true
            t = t.cause
        }
        return false
    }

    /** Краткая причина для сообщения: класс и текст последнего звена цепочки причин. */
    fun causeText(e: Throwable): String {
        var t: Throwable = e
        var next = t.cause
        while (next != null && next !== t) {
            t = next
            next = t.cause
        }
        val cls = t.javaClass.simpleName.ifEmpty { t.javaClass.name.substringAfterLast('.') }
        val m = t.message?.trim()?.replace(Regex("\\s+"), " ")
        val s = if (m.isNullOrEmpty()) cls else "$cls: $m"
        return if (s.length > 140) s.take(140) + "…" else s
    }

    /**
     * Сервер ответил TLS-alert'ом о неподходящей версии или не выбрал параметры:
     * имеет смысл повторить с TLS 1.1/1.0. Обрыв связи и прочие ошибки — не повод.
     */
    fun needsLegacy(e: Throwable): Boolean {
        var t: Throwable? = e
        var alert = false
        while (t != null) {
            if (t is TlsFatalAlertReceived || t is TlsFatalAlert) {
                val d = (t as? TlsFatalAlertReceived)?.alertDescription ?: (t as TlsFatalAlert).alertDescription
                if (d == AlertDescription.protocol_version || d == AlertDescription.handshake_failure ||
                    d == AlertDescription.insufficient_security
                ) {
                    alert = true
                }
            }
            t = t.cause
        }
        return alert || e is SSLHandshakeException && e.message?.contains("protocol", ignoreCase = true) == true
    }

    /** Отпечаток SHA-256 сертификата сервера из сессии TLS (есть и у возобновлённой). */
    fun sessionFingerprint(ssl: SSLSocket): String? = try {
        val cert = ssl.session.peerCertificates.firstOrNull() as? X509Certificate
        cert?.let { sha256Hex(it.encoded) }
    } catch (e: Exception) {
        null
    }

    private fun sha256Hex(data: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256").digest(data)
        val sb = StringBuilder(d.size * 2)
        for (b in d) {
            sb.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }
}
