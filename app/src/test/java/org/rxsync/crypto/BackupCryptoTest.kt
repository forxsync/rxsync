package org.rxsync.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Шифрование резервной копии настроек (RXSB, Argon2id + AES-256-GCM):
 * совместимость в обе стороны, неверный пароль, повреждённые входы и затирание пароля.
 */
class BackupCryptoTest {

    private fun password(): CharArray = "backup-pass-123".toCharArray()

    private fun isWiped(p: CharArray): Boolean = p.all { it == '\u0000' }

    @Test
    fun roundTripSmall() {
        val p = password()
        val plain = "{\"profiles\":[]}".toByteArray(Charsets.UTF_8)
        val ct = BackupCrypto.encrypt(plain, p)
        assertArrayEquals(plain, BackupCrypto.decrypt(ct, password()))
    }

    @Test
    fun roundTripEmpty() {
        val p = password()
        val plain = ByteArray(0)
        val ct = BackupCrypto.encrypt(plain, p)
        assertArrayEquals(plain, BackupCrypto.decrypt(ct, password()))
    }

    @Test
    fun roundTripLarge() {
        val p = password()
        val plain = ByteArray(1024 * 1024) { (it % 233).toByte() }
        val ct = BackupCrypto.encrypt(plain, p)
        assertArrayEquals(plain, BackupCrypto.decrypt(ct, password()))
    }

    @Test
    fun wrongPasswordThrowsBadPassword() {
        val ct = BackupCrypto.encrypt("x".toByteArray(), password())
        try {
            BackupCrypto.decrypt(ct, "wrong-password".toCharArray())
            throw AssertionError("ожидался BadPassword")
        } catch (e: BackupCrypto.BadPassword) {
            // так и должно быть
        }
    }

    @Test
    fun badMagicThrowsBadPassword() {
        val ct = BackupCrypto.encrypt("x".toByteArray(), password())
        ct[0] = 'X'.code.toByte()
        try {
            BackupCrypto.decrypt(ct, password())
            throw AssertionError("ожидался BadPassword")
        } catch (e: BackupCrypto.BadPassword) {
            // так и должно быть
        }
    }

    @Test
    fun shortDataThrowsBadPassword() {
        try {
            BackupCrypto.decrypt(ByteArray(10), password())
            throw AssertionError("ожидался BadPassword")
        } catch (e: BackupCrypto.BadPassword) {
            // так и должно быть
        }
    }

    @Test
    fun badVersionThrowsNotBadPassword() {
        val ct = BackupCrypto.encrypt("x".toByteArray(), password())
        ct[4] = 9
        try {
            BackupCrypto.decrypt(ct, password())
            throw AssertionError("ожидалась ошибка версии")
        } catch (e: BackupCrypto.BadPassword) {
            throw AssertionError("чужая версия не должна выглядеть как неверный пароль")
        } catch (e: Exception) {
            // Str.get в JVM-тестах может вернуть пустую строку — тип важнее текста.
        }
    }

    @Test
    fun tamperedCiphertextThrowsBadPassword() {
        val ct = BackupCrypto.encrypt("hello".toByteArray(), password())
        ct[ct.size - 1] = (ct[ct.size - 1].toInt() xor 1).toByte()
        try {
            BackupCrypto.decrypt(ct, password())
            throw AssertionError("ожидался BadPassword")
        } catch (e: BackupCrypto.BadPassword) {
            // так и должно быть
        }
    }

    /** Договор документации BackupCrypto (строки 83-85): после вызова пароль затирается. */
    @Test
    fun passwordWipedAfterEncrypt() {
        val p = password()
        BackupCrypto.encrypt("x".toByteArray(), p)
        assertTrue("после encrypt пароль должен быть затёрт", isWiped(p))
    }

    @Test
    fun passwordWipedAfterDecrypt() {
        val ct = BackupCrypto.encrypt("x".toByteArray(), password())
        val p = password()
        BackupCrypto.decrypt(ct, p)
        assertTrue("после decrypt пароль должен быть затёрт", isWiped(p))
    }

    @Test
    fun passwordWipedAfterWrongPassword() {
        val ct = BackupCrypto.encrypt("x".toByteArray(), password())
        val p = "wrong-password".toCharArray()
        try {
            BackupCrypto.decrypt(ct, p)
        } catch (e: BackupCrypto.BadPassword) {
            // ожидаемо
        }
        assertTrue("после неудачного decrypt пароль должен быть затёрт", isWiped(p))
    }

    /** Ранние выходы decrypt (короткий вход, битая магия) тоже затирают пароль. */
    @Test
    fun passwordWipedOnEarlyExits() {
        val p1 = password()
        try {
            BackupCrypto.decrypt(ByteArray(5), p1)
        } catch (e: BackupCrypto.BadPassword) {
        }
        assertTrue("короткий вход: пароль должен быть затёрт", isWiped(p1))

        val p2 = password()
        try {
            BackupCrypto.decrypt(ByteArray(64) { 'A'.code.toByte() }, p2)
        } catch (e: BackupCrypto.BadPassword) {
        }
        assertTrue("битая магия: пароль должен быть затёрт", isWiped(p2))
    }
}
