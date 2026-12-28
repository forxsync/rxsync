package org.rxsync.net

import com.hierynomus.sshj.key.KeyAlgorithms
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.Message
import net.schmizz.sshj.common.SSHPacket
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.transport.TransportImpl
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.math.ec.rfc7748.X25519
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKEMGenerator
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKeyGenerationParameters
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKeyPairGenerator
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeParameters
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimePublicKeyParameters
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Негативные сценарии разбора `SSH_MSG_KEX_ECDH_REPLY` в Sntrup761X25519Sha512.
 *
 * Пакет собирается вручную: `K_S` (валидный блоб ssh-ed25519), `S_REPLY`
 * (валидный шифртекст sntrup761 на 1039 байт + открытый ключ X25519 сервера на
 * 32 байта — сгенерирован в тесте, чтобы разбор дошёл до проверки подписи) и
 * подпись. Проверяется реакция на мусорную подпись, неверную длину S_REPLY,
 * обрыв пакета и мусорный K_S.
 *
 * Стенд — TransportImpl без реального соединения (байтовые потоки); обмен
 * положительный покрыт SntrupKexInteropTest с настоящим sshd.
 */
class SntrupKexReplyTest {

    private val rng = SecureRandom()

    /** Валидный блоб открытого ключа ssh-ed25519. */
    private fun ed25519KeyBlob(): ByteArray {
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pub = gen.generateKeyPair().public as Ed25519PublicKeyParameters
        return Buffer.PlainBuffer().putString("ssh-ed25519").putBytes(pub.encoded).compactData
    }

    /** Валидный S_REPLY: шифртекст sntrup761 (1039) + открытый ключ X25519 (32). */
    private fun validSReply(): ByteArray {
        val kg = SNTRUPrimeKeyPairGenerator()
        kg.init(SNTRUPrimeKeyGenerationParameters(rng, SNTRUPrimeParameters.sntrup761))
        val pub = kg.generateKeyPair().public as SNTRUPrimePublicKeyParameters
        val encapsulation = SNTRUPrimeKEMGenerator(rng).generateEncapsulated(pub).encapsulation
        val serverX = ByteArray(32)
        X25519.generatePrivateKey(rng, serverX)
        val serverXPub = ByteArray(32)
        X25519.generatePublicKey(serverX, 0, serverXPub, 0)
        return encapsulation + serverXPub
    }

    /** Обмен с фейковым транспортом; KEXDH_INIT пишется в байтовый поток. */
    private fun newKex(): Sntrup761X25519Sha512 {
        val cfg = DefaultConfig()
        val trans = TransportImpl(cfg)
        trans.setHostKeyAlgorithm(KeyAlgorithms.EdDSA25519().create())
        val inStream = ByteArrayInputStream("SSH-2.0-test-srv\r\n".toByteArray())
        trans.init("localhost", 22, inStream, ByteArrayOutputStream())
        val kex = Sntrup761X25519Sha512()
        kex.init(trans, "SSH-2.0-test-cl", "SSH-2.0-test-srv", ByteArray(0), ByteArray(0))
        return kex
    }

    /** Подпись в SSH-формате: строка «ssh-ed25519» + 64 байта. */
    private fun fakeSignature(): ByteArray =
        Buffer.PlainBuffer().putString("ssh-ed25519").putBytes(ByteArray(64)).compactData

    @Test
    fun wrongSignatureRejected() {
        val kex = newKex()
        val packet = SSHPacket()
            .putBytes(ed25519KeyBlob())
            .putBytes(validSReply())
            .putBytes(fakeSignature())
        try {
            kex.next(Message.KEXDH_31, packet)
            fail("ожидался TransportException")
        } catch (e: TransportException) {
            assertTrue("сообщение об ошибке подписи: ${e.message}", e.message!!.contains("signature verification failed"))
        }
    }

    @Test
    fun wrongSReplyLengthRejected() {
        val kex = newKex()
        val packet = SSHPacket()
            .putBytes(ed25519KeyBlob())
            .putBytes(ByteArray(100))
            .putBytes(fakeSignature())
        try {
            kex.next(Message.KEXDH_31, packet)
            fail("ожидался TransportException")
        } catch (e: TransportException) {
            assertTrue("сообщение о размере S_REPLY: ${e.message}", e.message!!.contains("S_REPLY must be 1071 bytes"))
        }
    }

    @Test
    fun truncatedPacketRejected() {
        val kex = newKex()
        val packet = SSHPacket()
            .putBytes(ed25519KeyBlob())
            .putBytes(validSReply())
        // Подписи нет — пакет оборван.
        try {
            kex.next(Message.KEXDH_31, packet)
            fail("ожидалось исключение разбора")
        } catch (e: Exception) {
            // Buffer.BufferException (обрыв) или TransportException — главное, что не прошёл.
        }
    }

    @Test
    fun garbageKeyBlobRejected() {
        val kex = newKex()
        val packet = SSHPacket()
            .putBytes(ByteArray(16) { it.toByte() })
            .putBytes(validSReply())
            .putBytes(fakeSignature())
        try {
            kex.next(Message.KEXDH_31, packet)
            fail("ожидался TransportException")
        } catch (e: TransportException) {
            // readPublicKey не разобрал мусорный K_S.
        }
    }
}
