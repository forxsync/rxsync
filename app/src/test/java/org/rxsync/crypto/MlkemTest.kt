package org.rxsync.crypto

import java.security.Security
import java.util.Arrays
import net.schmizz.sshj.transport.kex.MLKEM768
import net.schmizz.sshj.transport.kex.MLKEM768X25519SHA256
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Гибридный обмен ключами sshj (mlkem768x25519-sha256) на Bouncy Castle 1.87:
 * без javax.crypto.KEM (Java 21) обмен должен работать через облегчённые классы ML-KEM.
 * Те же вызовы делает проба SshKex и сам обмен при подключении.
 */
class MlkemTest {

    private fun ensureBc() {
        val existing = Security.getProvider("BC")
        if (existing == null) Security.addProvider(BouncyCastleProvider())
    }

    @Test
    fun sshjHybridIsSupportedWithBouncyCastle() {
        ensureBc()
        assertTrue("гибридный обмен должен быть доступен", MLKEM768X25519SHA256.isSupported())
    }

    @Test
    fun encapsulationRoundTrip() {
        ensureBc()
        val kem = MLKEM768()
        val publicKey = kem.generateKeyPair()
        assertEquals("открытый ключ ML-KEM-768 в формате SSH", 1184, publicKey.size)
        val encapsulated = MLKEM768.encapsulate(publicKey)
        assertEquals(1088, encapsulated.ciphertext.size)
        assertEquals(32, encapsulated.sharedSecret.size)
        val secret = kem.decapsulate(encapsulated.ciphertext)
        assertArrayEquals(encapsulated.sharedSecret, secret)
    }

    @Test
    fun differentKeysGiveDifferentSecrets() {
        ensureBc()
        val a = MLKEM768()
        val b = MLKEM768()
        val keyA = a.generateKeyPair()
        val keyB = b.generateKeyPair()
        val encA = MLKEM768.encapsulate(keyA)
        val encB = MLKEM768.encapsulate(keyB)
        assertTrue("ключи должны быть разными", !Arrays.equals(keyA, keyB))
        assertTrue("секреты должны быть разными", !Arrays.equals(encA.sharedSecret, encB.sharedSecret))
    }
}
