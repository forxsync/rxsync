package org.rxsync.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Шифрование резервной копии настроек паролем пользователя: Argon2id + AES-256-GCM.
 * Пароль нигде не хранится и не пишется на диск.
 * Формат файла: "RXSB" | версия (1 байт) | соль (16) | IV (12) | шифртекст с тегом.
 * Заголовок входит в аутентифицируемые данные.
 *
 * Шифрование симметричное, асимметричных алгоритмов в формате нет, поэтому
 * постквантовая расшифровка (алгоритм Шора) к файлу неприменима.
 */
object BackupCrypto {

    private val MAGIC = byteArrayOf('R'.code.toByte(), 'X'.code.toByte(), 'S'.code.toByte(), 'B'.code.toByte())
    private const val VERSION: Byte = 1
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val KEY_LEN = 32
    private const val TAG_BITS = 128
    private const val HEADER_LEN = 4 + 1 + SALT_LEN + IV_LEN

    // Argon2id: 64 МиБ памяти, 3 прохода, 1 поток — около секунды на телефоне.
    private const val MEMORY_KIB = 64 * 1024
    private const val ITERATIONS = 3
    private const val PARALLELISM = 1

    class BadPassword : Exception(org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_bad_password))

    /** Пароль [password] затирается после вызова в любом случае, в том числе при ошибке. */
    fun encrypt(plain: ByteArray, password: CharArray): ByteArray {
        try {
            return encryptInner(plain, password)
        } finally {
            KeystoreSecret.wipe(password)
        }
    }

    private fun encryptInner(plain: ByteArray, password: CharArray): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { rnd.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { rnd.nextBytes(it) }
        val keyBytes = deriveKey(password, salt)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
            val header = ByteBuffer.allocate(HEADER_LEN)
                .put(MAGIC).put(VERSION).put(salt).put(iv).array()
            cipher.updateAAD(header)
            val ct = cipher.doFinal(plain)
            val out = ByteArray(header.size + ct.size)
            System.arraycopy(header, 0, out, 0, header.size)
            System.arraycopy(ct, 0, out, header.size, ct.size)
            return out
        } finally {
            KeystoreSecret.wipe(keyBytes)
        }
    }

    /** Пароль [password] затирается после вызова в любом случае, в том числе при раннем выходе. */
    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        try {
            return decryptInner(data, password)
        } finally {
            KeystoreSecret.wipe(password)
        }
    }

    private fun decryptInner(data: ByteArray, password: CharArray): ByteArray {
        if (data.size <= HEADER_LEN) throw BadPassword()
        val buf = ByteBuffer.wrap(data)
        val magic = ByteArray(4).also { buf.get(it) }
        if (!magic.contentEquals(MAGIC)) throw BadPassword()
        val version = buf.get()
        if (version != VERSION) throw Exception(org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_bad_version, version))
        val salt = ByteArray(SALT_LEN).also { buf.get(it) }
        val iv = ByteArray(IV_LEN).also { buf.get(it) }
        val keyBytes = deriveKey(password, salt)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(data, 0, HEADER_LEN)
            return try {
                cipher.doFinal(data, HEADER_LEN, data.size - HEADER_LEN)
            } catch (e: Exception) {
                throw BadPassword()
            }
        } finally {
            KeystoreSecret.wipe(keyBytes)
        }
    }

    /** Выводит ключ из пароля (Argon2id). Массив [password] затирает вызывающий ([encrypt], [decrypt]). */
    private fun deriveKey(password: CharArray, salt: ByteArray): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(ITERATIONS)
            .withMemoryAsKB(MEMORY_KIB)
            .withParallelism(PARALLELISM)
            .withSalt(salt)
            .build()
        val gen = Argon2BytesGenerator()
        gen.init(params)
        val key = ByteArray(KEY_LEN)
        gen.generateBytes(password, key)
        return key
    }
}
