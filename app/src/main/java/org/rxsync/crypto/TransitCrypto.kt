package org.rxsync.crypto

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.rxsync.data.Diag

/**
 * Шифрование транзитного архива: ключ данных, обёрнутый паролем, и объекты формата RXSE1.
 *
 * Ключ данных — случайные 32 байта. В индекс архива он кладётся обёрнутым ключом,
 * выведенным из пароля (Argon2id), а на устройстве хранится ещё и под ключом Android
 * Keystore — чтобы синхронизация шла без ввода пароля.
 *
 * Объект (RXSE1): заголовок | чанки. Заголовок: "RXSE1" | версия(1) | id(16) |
 * префикс nonce(8) | размер чанка(4) | резерв(1). Каждый чанк: длина шифртекста(4) |
 * шифртекст с тегом. Nonce = префикс + номер чанка(4). AAD: заголовок, номер чанка,
 * признак последнего. Открытый текст на диск не пишется: читается из источника,
 * шифруется в памяти и сразу пишется в .part, затем fsync и переименование.
 *
 * Стойкость: шифрование симметричное (ключ из пароля через Argon2id, данные —
 * AES-256-GCM), асимметричных алгоритмов в формате нет, поэтому постквантовая
 * расшифровка (алгоритм Шора) к архиву неприменима.
 */
object TransitCrypto {

    const val CHUNK_SIZE = 256 * 1024
    internal const val TAG_BITS = 128
    private const val DATA_KEY_LEN = 32
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    internal const val ID_LEN = 16
    internal const val PREFIX_LEN = 8
    internal const val OBJ_HEADER_LEN = 5 + 1 + ID_LEN + PREFIX_LEN + 4 + 1

    internal val OBJ_MAGIC = "RXSE1".toByteArray(Charsets.US_ASCII)
    private val IDX_MAGIC = "RXSI".toByteArray(Charsets.US_ASCII)
    internal const val OBJ_VERSION: Byte = 1
    private const val IDX_VERSION: Byte = 1

    // Argon2id: 64 МиБ, 3 прохода, 1 поток — как у зашифрованного экспорта настроек.
    const val MEMORY_KIB = 64 * 1024
    const val ITERATIONS = 3
    const val PARALLELISM = 1

    private const val IDX_FIXED = 4 + 1 + 4 + 4 + 4 + SALT_LEN // до соли включительно = 33
    private const val WRAPPED_LEN = IV_LEN + DATA_KEY_LEN + 16 // nonce + ключ с тегом = 60
    private const val IDX_HEADER = IDX_FIXED + WRAPPED_LEN
    /** Потолки параметров Argon2id при чтении из файла (свои — 64 МиБ, 3, 1).
     *  Память — 256 МиБ: с запасом к своим 64 МиБ и без риска OOM на слабом устройстве. */
    private const val MAX_KDF_MEM_KIB = 256 * 1024
    private const val MAX_KDF_ITERS = 16
    private const val MAX_KDF_PAR = 4 // 93

    class CryptoException(message: String) : Exception(message)

    private val rnd = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { rnd.nextBytes(it) }

    fun hex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) sb.append(String.format("%02x", x.toInt() and 0xFF))
        return sb.toString()
    }

    fun newDataKey(): ByteArray = randomBytes(DATA_KEY_LEN)

    fun wipe(b: ByteArray?) {
        if (b != null) Arrays.fill(b, 0.toByte())
    }

    /**
     * Ключ-обёртка из пароля: Argon2id с солью и параметрами из заголовка индекса.
     * Пароль передаётся в Bouncy Castle как char[] (преобразователь UTF8 по умолчанию),
     * без создания неизменяемой строки с паролем.
     */
    fun deriveKek(password: CharArray, salt: ByteArray, memKib: Int, iters: Int, par: Int): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(iters)
            .withMemoryAsKB(memKib)
            .withParallelism(par)
            .withSalt(salt)
            .build()
        val gen = Argon2BytesGenerator()
        gen.init(params)
        val out = ByteArray(32)
        gen.generateBytes(password, out)
        return out
    }

    internal fun newCipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding")

    /**
     * Шифрует или расшифровывает один чанк готовым [cipher]. Вызов init сбрасывает состояние
     * экземпляра, поэтому его можно переиспользовать от чанка к чанку.
     */
    internal fun gcmSeal(cipher: Cipher, key: SecretKeySpec, nonce: ByteArray, aad: ByteArray, plain: ByteArray): ByteArray {
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    private fun gcmOpen(cipher: Cipher, key: SecretKeySpec, nonce: ByteArray, aad: ByteArray, ct: ByteArray): ByteArray {
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    internal fun gcmSeal(key: ByteArray, nonce: ByteArray, aad: ByteArray, plain: ByteArray): ByteArray =
        gcmSeal(newCipher(), SecretKeySpec(key, "AES"), nonce, aad, plain)

    private fun gcmOpen(key: ByteArray, nonce: ByteArray, aad: ByteArray, ct: ByteArray): ByteArray =
        gcmOpen(newCipher(), SecretKeySpec(key, "AES"), nonce, aad, ct)

    /** Расшифровка чанка без исключения: null — тег не сошёлся. */
    internal fun gcmOpenOrNull(cipher: Cipher, key: SecretKeySpec, nonce: ByteArray, aad: ByteArray, ct: ByteArray): ByteArray? =
        try {
            gcmOpen(cipher, key, nonce, aad, ct)
        } catch (e: Exception) {
            null
        }

    /** Обёртка ключа данных паролем: nonce(12) || шифртекст ключа с тегом (48). */
    fun wrapKey(dataKey: ByteArray, kek: ByteArray): ByteArray {
        val nonce = randomBytes(IV_LEN)
        val ct = gcmSeal(kek, nonce, ByteArray(0), dataKey)
        return nonce + ct
    }

    /** Обратная распаковка; null — пароль не подошёл. */
    fun unwrapKey(wrapped: ByteArray, kek: ByteArray): ByteArray? {
        if (wrapped.size != WRAPPED_LEN) return null
        return try {
            gcmOpen(kek, wrapped.copyOfRange(0, IV_LEN), ByteArray(0), wrapped.copyOfRange(IV_LEN, wrapped.size))
        } catch (e: Exception) {
            null
        }
    }

    /** Собирает зашифрованный индекс архива. */
    fun sealIndex(manifestJson: String, dataKey: ByteArray, password: CharArray): ByteArray {
        val salt = randomBytes(SALT_LEN)
        val kek = deriveKek(password, salt, MEMORY_KIB, ITERATIONS, PARALLELISM)
        try {
            val wrapped = wrapKey(dataKey, kek)
            val head = ByteBuffer.allocate(IDX_HEADER)
                .put(IDX_MAGIC).put(IDX_VERSION)
                .putInt(MEMORY_KIB).putInt(ITERATIONS).putInt(PARALLELISM)
                .put(salt).put(wrapped).array()
            val nonce = randomBytes(IV_LEN)
            val plain = manifestJson.toByteArray(Charsets.UTF_8)
            val ct = gcmSeal(dataKey, nonce, head, plain)
            wipe(plain)
            return head + nonce + ct
        } finally {
            wipe(kek)
        }
    }

    /** Открывает индекс ключом данных (обычный запуск на своём устройстве); null — не вышло. */
    fun openIndex(data: ByteArray, dataKey: ByteArray): String? {
        if (data.size <= IDX_HEADER + IV_LEN) return null
        if (!data.copyOfRange(0, 4).contentEquals(IDX_MAGIC)) return null
        if (data[4] != IDX_VERSION) return null
        val head = data.copyOfRange(0, IDX_HEADER)
        val nonce = data.copyOfRange(IDX_HEADER, IDX_HEADER + IV_LEN)
        val ct = data.copyOfRange(IDX_HEADER + IV_LEN, data.size)
        return try {
            String(gcmOpen(dataKey, nonce, head, ct), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /** Открывает индекс паролем (восстановление на другом устройстве): (json, ключ данных) или null. */
    fun openIndexWithPassword(data: ByteArray, password: CharArray): Pair<String, ByteArray>? {
        if (data.size <= IDX_HEADER + IV_LEN) return null
        if (!data.copyOfRange(0, 4).contentEquals(IDX_MAGIC)) return null
        if (data[4] != IDX_VERSION) return null
        val buf = ByteBuffer.wrap(data)
        buf.position(5)
        val mem = buf.int
        val iters = buf.int
        val par = buf.int
        // Параметры KDF берутся из файла — не даём поддельному индексу потребовать
        // гигабайты памяти или миллионы проходов (зависание/OOM при восстановлении).
        if (mem <= 0 || iters <= 0 || par <= 0) return null
        if (mem > MAX_KDF_MEM_KIB || iters > MAX_KDF_ITERS || par > MAX_KDF_PAR) return null
        val salt = ByteArray(SALT_LEN).also { buf.get(it) }
        val wrapped = ByteArray(WRAPPED_LEN).also { buf.get(it) }
        val kek = deriveKek(password, salt, mem, iters, par)
        val key = try {
            unwrapKey(wrapped, kek) ?: return null
        } finally {
            wipe(kek)
        }
        val json = openIndex(data, key) ?: return null
        return json to key
    }

    // Объекты архива (шифрование и расшифровка файлов) — в TransitFile.

    /** Файл — объект архива RXSE1 (по заголовку). */
    fun isObjectFile(file: File): Boolean = TransitFile.isObjectFile(file)

    /** Размер зашифрованного объекта для файла размером [plainSize]. */
    fun objectSize(plainSize: Long): Long = TransitFile.objectSize(plainSize)

    /** Шифрует файл [src] в объект [dst]; возвращает SHA-256 открытого текста (hex). */
    fun encryptFile(
        src: File, dst: File, dataKey: ByteArray, fileId: ByteArray, onProgress: ((Long) -> Unit)? = null
    ): String = TransitFile.encryptFile(src, dst, dataKey, fileId, onProgress)

    /** Расшифровывает объект в [dst]; возвращает SHA-256 открытого текста (hex). */
    fun decryptFile(
        src: File,
        dst: File,
        dataKey: ByteArray,
        expectedSha256: String? = null,
        onProgress: ((Long) -> Unit)? = null
    ): String = TransitFile.decryptFile(src, dst, dataKey, expectedSha256, onProgress)
}
