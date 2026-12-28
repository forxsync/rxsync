package org.rxsync.net

import java.security.SecureRandom
import java.util.Arrays
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKEMExtractor
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKEMGenerator
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKeyGenerationParameters
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeKeyPairGenerator
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimeParameters
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimePrivateKeyParameters
import org.bouncycastle.pqc.crypto.ntruprime.SNTRUPrimePublicKeyParameters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Гибрид sntrup761x25519-sha512: размеры sntrup761 как в OpenSSH (1158 / 1039 / 32)
 * и полный цикл инкапсуляции ключами Bouncy Castle — те же вызовы, что в обмене.
 */
class SntrupTest {

    private fun keyPair(random: SecureRandom): Pair<SNTRUPrimePublicKeyParameters, SNTRUPrimePrivateKeyParameters> {
        val generator = SNTRUPrimeKeyPairGenerator()
        generator.init(SNTRUPrimeKeyGenerationParameters(random, SNTRUPrimeParameters.sntrup761))
        val pair = generator.generateKeyPair()
        return pair.getPublic() as SNTRUPrimePublicKeyParameters to pair.getPrivate() as SNTRUPrimePrivateKeyParameters
    }

    @Test
    fun parametersMatchOpenSsh() {
        val params = SNTRUPrimeParameters.sntrup761
        assertEquals("открытый ключ sntrup761", 1158, params.publicKeyBytes)
        assertEquals("шифртекст sntrup761", 1039, params.encapsulationLength)
        assertEquals("секрет sntrup761 (в битах)", 256, params.sessionKeySize)
        assertTrue("обмен должен быть доступен", Sntrup761X25519Sha512.isSupported())
    }

    @Test
    fun encapsulationRoundTrip() {
        val random = SecureRandom()
        val (publicKey, privateKey) = keyPair(random)
        assertEquals(1158, publicKey.encoded.size)
        val encapsulated = SNTRUPrimeKEMGenerator(random).generateEncapsulated(publicKey)
        assertEquals(1039, encapsulated.encapsulation.size)
        assertEquals(32, encapsulated.secret.size)
        val secret = SNTRUPrimeKEMExtractor(privateKey).extractSecret(encapsulated.encapsulation)
        assertArrayEquals(encapsulated.secret, secret)
    }

    @Test
    fun differentKeysGiveDifferentSecrets() {
        val random = SecureRandom()
        val (publicA, _) = keyPair(random)
        val (publicB, _) = keyPair(random)
        val generator = SNTRUPrimeKEMGenerator(random)
        val encA = generator.generateEncapsulated(publicA)
        val encB = generator.generateEncapsulated(publicB)
        assertFalse("ключи должны быть разными", Arrays.equals(publicA.encoded, publicB.encoded))
        assertFalse("секреты должны быть разными", Arrays.equals(encA.secret, encB.secret))
    }

    @Test
    fun wrongCiphertextGivesDifferentSecret() {
        val random = SecureRandom()
        val (publicKey, privateKey) = keyPair(random)
        val encapsulated = SNTRUPrimeKEMGenerator(random).generateEncapsulated(publicKey)
        val damaged = encapsulated.encapsulation.copyOf()
        damaged[0] = (damaged[0].toInt() xor 1).toByte()
        val secret = SNTRUPrimeKEMExtractor(privateKey).extractSecret(damaged)
        assertFalse("испорченный шифртекст не должен дать тот же секрет", Arrays.equals(encapsulated.secret, secret))
    }
}
