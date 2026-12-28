package org.rxsync.net

import com.hierynomus.sshj.userauth.certificate.Certificate
import java.security.PublicKey
import java.security.SecureRandom
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.DisconnectReason
import net.schmizz.sshj.common.Factory as SshFactory
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.common.Message
import net.schmizz.sshj.common.SSHPacket
import net.schmizz.sshj.transport.Transport
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.transport.digest.SHA512
import net.schmizz.sshj.transport.kex.KeyExchange
import net.schmizz.sshj.transport.kex.KeyExchangeBase
import org.bouncycastle.math.ec.rfc7748.X25519
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKEMExtractor
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKeyGenerationParameters
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKeyPairGenerator
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeParameters
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimePrivateKeyParameters
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimePublicKeyParameters

/**
 * Гибридный обмен ключами `sntrup761x25519-sha512` (Streamlined NTRU Prime sntrup761
 * и X25519, хеш SHA-512) по описанию OpenSSH (файл PROTOCOL, раздел 10). В sshj 0.50.0
 * этого обмена нет, поэтому он собран из открытых классов sshj и облегчённых классов
 * Bouncy Castle — без `javax.crypto.KEM`, работает на Android 12.
 *
 * Сообщения: `SSH_MSG_KEX_ECDH_INIT` несёт строку `C_INIT` — открытый ключ sntrup761
 * (1158 байт) и открытый ключ X25519 (32 байта); `SSH_MSG_KEX_ECDH_REPLY` — `K_S`,
 * строку `S_REPLY` (шифртекст sntrup761, 1039 байт, и открытый ключ X25519 сервера,
 * 32 байта) и подпись. Общий секрет K = SHA-512(секрет sntrup761 ‖ секрет X25519).
 */
class Sntrup761X25519Sha512 : KeyExchangeBase(SHA512()) {

    private val random = SecureRandom()
    private var clientKey: SNTRUPrimePrivateKeyParameters? = null
    private val clientX25519 = ByteArray(X25519_LEN)
    private var cInit = ByteArray(0)
    private var kEncoded = ByteArray(0)

    override fun init(trans: Transport, V_S: String, V_C: String, I_S: ByteArray, I_C: ByteArray) {
        super.init(trans, V_S, V_C, I_S, I_C)
        digest.init()
        val generator = SNTRUPrimeKeyPairGenerator()
        generator.init(SNTRUPrimeKeyGenerationParameters(random, PARAMS))
        val pair = generator.generateKeyPair()
        clientKey = pair.getPrivate() as SNTRUPrimePrivateKeyParameters
        val publicKey = (pair.getPublic() as SNTRUPrimePublicKeyParameters).encoded
        X25519.generatePrivateKey(random, clientX25519)
        // C_INIT: ключ sntrup761, за ним ключ X25519 — порядок как в OpenSSH.
        cInit = ByteArray(PUBLIC_KEY_LEN + X25519_LEN)
        publicKey.copyInto(cInit)
        X25519.generatePublicKey(clientX25519, 0, cInit, PUBLIC_KEY_LEN)
        trans.write(SSHPacket(Message.KEXDH_INIT).putBytes(cInit))
    }

    override fun next(msg: Message, packet: SSHPacket): Boolean {
        if (msg != Message.KEXDH_31) {
            throw TransportException(DisconnectReason.KEY_EXCHANGE_FAILED, "Unexpected packet: $msg")
        }
        val kS = packet.readBytes()
        val sReply = packet.readBytes()
        val signature = packet.readBytes()
        val key = try {
            Buffer.PlainBuffer(kS).readPublicKey()
        } catch (e: Buffer.BufferException) {
            throw TransportException(e)
        }
        hostKey = key
        if (sReply.size != CIPHERTEXT_LEN + X25519_LEN) {
            throw TransportException(
                DisconnectReason.KEY_EXCHANGE_FAILED,
                "S_REPLY must be ${CIPHERTEXT_LEN + X25519_LEN} bytes but was ${sReply.size}"
            )
        }
        val ciphertext = sReply.copyOfRange(0, CIPHERTEXT_LEN)
        val serverX25519 = sReply.copyOfRange(CIPHERTEXT_LEN, sReply.size)
        val kemSecret = SNTRUPrimeKEMExtractor(clientKey).extractSecret(ciphertext)
        val xSecret = ByteArray(X25519_LEN)
        if (!X25519.calculateAgreement(clientX25519, 0, serverX25519, 0, xSecret, 0) || allZero(xSecret)) {
            throw TransportException(
                DisconnectReason.KEY_EXCHANGE_FAILED,
                "X25519 key agreement produced an all-zero shared secret"
            )
        }
        // K — хеш от секретов sntrup761 и X25519; в обменном хеше он идёт строкой.
        digest.init()
        digest.update(kemSecret, 0, kemSecret.size)
        digest.update(xSecret, 0, xSecret.size)
        kEncoded = digest.digest()
        java.util.Arrays.fill(kemSecret, 0.toByte())
        java.util.Arrays.fill(xSecret, 0.toByte())
        val transcript = initializedBuffer()
            .putString(kS)
            .putString(cInit)
            .putString(sReply)
            .putString(kEncoded)
        digest.init()
        digest.update(transcript.array(), transcript.rpos(), transcript.available())
        val exchangeHash = digest.digest()
        H = exchangeHash
        verifyHost(key, exchangeHash, kS, signature)
        return true
    }

    /**
     * Подпись сервера под обменным хешем и, для сертификата ключа, проверка сертификата.
     * В проверку сертификата идёт сырой блоб ключа хоста [kS] (как в sshj), а не обменный хеш.
     */
    private fun verifyHost(key: PublicKey, exchangeHash: ByteArray, kS: ByteArray, signature: ByteArray) {
        val verifier = trans.hostKeyAlgorithm.newSignature()
        verifier.initVerify((key as? Certificate<*>)?.key ?: key)
        verifier.update(exchangeHash, 0, exchangeHash.size)
        if (!verifier.verify(signature)) {
            throw TransportException(
                DisconnectReason.KEY_EXCHANGE_FAILED,
                "KeyExchange signature verification failed"
            )
        }
        val certificate = key as? Certificate<*> ?: return
        if (!trans.config.isVerifyHostKeyCertificates) return
        val error = try {
            KeyType.CertUtils.verifyHostCertificate(kS, certificate, trans.remoteHost)
        } catch (e: Exception) {
            throw TransportException(DisconnectReason.KEY_EXCHANGE_FAILED, "KeyExchange certificate check failed", e)
        }
        if (error != null) {
            throw TransportException(DisconnectReason.KEY_EXCHANGE_FAILED, "KeyExchange certificate check failed: $error")
        }
    }

    override fun putSharedSecret(plainBuffer: Buffer.PlainBuffer) {
        plainBuffer.putString(kEncoded)
    }

    override fun getK(): java.math.BigInteger =
        throw UnsupportedOperationException("K is a fixed-length string for hybrid KEX; use putSharedSecret(...)")

    companion object {

        /** Имя обмена в SSH (IANA; OpenSSH 9.9 и новее). */
        const val IANA_NAME = "sntrup761x25519-sha512"

        /** Прежнее имя того же обмена (OpenSSH 8.5 и новее). */
        const val OPENSSH_NAME = "sntrup761x25519-sha512@openssh.com"

        /** Размеры sntrup761 в OpenSSH; при других размерах обмен несовместим. */
        private const val PUBLIC_KEY_LEN = 1158
        private const val CIPHERTEXT_LEN = 1039
        private const val X25519_LEN = 32

        private val PARAMS = SNTRUPrimeParameters.sntrup761

        /** Обмен доступен, если параметры Bouncy Castle совпадают с OpenSSH (секрет — в битах). */
        fun isSupported(): Boolean = try {
            PARAMS.publicKeyBytes == PUBLIC_KEY_LEN &&
                PARAMS.encapsulationLength == CIPHERTEXT_LEN &&
                PARAMS.sessionKeySize == X25519_LEN * 8
        } catch (e: Throwable) {
            false
        }

        private fun allZero(bytes: ByteArray): Boolean {
            var acc = 0
            for (b in bytes) acc = acc or b.toInt()
            return acc == 0
        }
    }
}

/** Фабрика обмена для списка алгоритмов sshj: имя алгоритма задаётся при создании. */
class Sntrup761X25519Sha512Factory(private val algorithm: String) : SshFactory.Named<KeyExchange> {
    override fun create(): KeyExchange = Sntrup761X25519Sha512()
    override fun getName(): String = algorithm
}
