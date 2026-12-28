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
    private const val TAG_BITS = 128
    private const val DATA_KEY_LEN = 32
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val ID_LEN = 16
    private const val PREFIX_LEN = 8
    private const val OBJ_HEADER_LEN = 5 + 1 + ID_LEN + PREFIX_LEN + 4 + 1

    private val OBJ_MAGIC = "RXSE1".toByteArray(Charsets.US_ASCII)
    private val IDX_MAGIC = "RXSI".toByteArray(Charsets.US_ASCII)
    private const val OBJ_VERSION: Byte = 1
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

    private fun newCipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding")

    /**
     * Шифрует или расшифровывает один чанк готовым [cipher]. Вызов init сбрасывает состояние
     * экземпляра, поэтому его можно переиспользовать от чанка к чанку.
     */
    private fun gcmSeal(cipher: Cipher, key: SecretKeySpec, nonce: ByteArray, aad: ByteArray, plain: ByteArray): ByteArray {
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    private fun gcmOpen(cipher: Cipher, key: SecretKeySpec, nonce: ByteArray, aad: ByteArray, ct: ByteArray): ByteArray {
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    private fun gcmSeal(key: ByteArray, nonce: ByteArray, aad: ByteArray, plain: ByteArray): ByteArray =
        gcmSeal(newCipher(), SecretKeySpec(key, "AES"), nonce, aad, plain)

    private fun gcmOpen(key: ByteArray, nonce: ByteArray, aad: ByteArray, ct: ByteArray): ByteArray =
        gcmOpen(newCipher(), SecretKeySpec(key, "AES"), nonce, aad, ct)

    /** Расшифровка чанка без исключения: null — тег не сошёлся. */
    private fun gcmOpenOrNull(cipher: Cipher, key: SecretKeySpec, nonce: ByteArray, aad: ByteArray, ct: ByteArray): ByteArray? =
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

    /** Длина заголовка объекта — для проверки файла. */
    fun isObjectFile(file: File): Boolean {
        if (file.length() < OBJ_HEADER_LEN) return false
        return try {
            FileInputStream(file).use { ins ->
                val m = ByteArray(5)
                if (ins.read(m) != 5) return false
                m.contentEquals(OBJ_MAGIC)
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Размер зашифрованного объекта для файла размером [plainSize]: заголовок, у каждого
     * чанка — поле длины (4 байта) и тег. Нужен, чтобы оценить ход скачивания объекта.
     */
    fun objectSize(plainSize: Long): Long {
        if (plainSize < 0) return OBJ_HEADER_LEN.toLong()
        // Пустой файл — один пустой чанк; полный чанк в конце не дополняется пустым.
        val chunks = maxOf(1, (plainSize + CHUNK_SIZE - 1) / CHUNK_SIZE)
        return OBJ_HEADER_LEN + plainSize + chunks * (TAG_BITS / 8 + 4)
    }

    /**
     * Шифрует файл [src] в объект [dst] (через .part + fsync + переименование).
     * Возвращает SHA-256 открытого текста (hex). onProgress — сколько байт обработано.
     */
    fun encryptFile(src: File, dst: File, dataKey: ByteArray, fileId: ByteArray, onProgress: ((Long) -> Unit)? = null): String {
        val prefix = randomBytes(PREFIX_LEN)
        val header = ByteBuffer.allocate(OBJ_HEADER_LEN)
            .put(OBJ_MAGIC).put(OBJ_VERSION).put(fileId).put(prefix)
            .putInt(CHUNK_SIZE).put(0.toByte()).array()
        val part = File(dst.parentFile, dst.name + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        var done = 0L
        try {
            BufferedInputStream(FileInputStream(src)).use { ins ->
                FileOutputStream(part).use { fos ->
                    val out = BufferedOutputStream(fos, 64 * 1024)
                    out.write(header)
                    val cipher = newCipher()
                    val key = SecretKeySpec(dataKey, "AES")
                    // Буферы общие на все чанки файла: по одному на файл вместо аллокации на чанк.
                    val buf = ByteArray(CHUNK_SIZE)
                    val lenField = ByteArray(4)
                    var index = 0
                    var pending = -1
                    while (true) {
                        var len = 0
                        if (pending >= 0) {
                            buf[0] = pending.toByte()
                            len = 1
                            pending = -1
                        }
                        while (len < CHUNK_SIZE) {
                            val r = ins.read(buf, len, CHUNK_SIZE - len)
                            if (r < 0) break
                            len += r
                        }
                        // Чанк последний, если он неполный или за ним нет данных.
                        var last = len < CHUNK_SIZE
                        if (!last) {
                            val b = ins.read()
                            if (b < 0) last = true else pending = b
                        }
                        // Полный чанк шифруется прямо из буфера, неполный — короткой копией.
                        val chunk = if (len == CHUNK_SIZE) buf else buf.copyOf(len)
                        val ct = gcmSeal(cipher, key, nonceFor(prefix, index), chunkAad(header, index, last), chunk)
                        ByteBuffer.wrap(lenField).putInt(ct.size)
                        out.write(lenField)
                        out.write(ct)
                        if (len > 0) digest.update(chunk, 0, len)
                        // Открытый текст чанка в куче больше не нужен — затираем.
                        wipe(chunk)
                        if (chunk !== buf) wipe(buf)
                        done += len
                        onProgress?.invoke(done)
                        index++
                        if (last) break
                    }
                    out.flush()
                    fos.fd.sync()
                }
            }
            if (!part.renameTo(dst)) {
                dst.delete()
                if (!part.renameTo(dst)) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_rename_obj))
            }
            return hex(digest.digest())
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    private fun nonceFor(prefix: ByteArray, index: Int): ByteArray =
        prefix + ByteBuffer.allocate(4).putInt(index).array()

    private fun chunkAad(header: ByteArray, index: Int, last: Boolean): ByteArray =
        header + ByteBuffer.allocate(5).putInt(index).put(if (last) 1.toByte() else 0.toByte()).array()

    /**
     * Расшифровывает объект в [dst] и возвращает SHA-256 открытого текста (hex).
     * [onProgress] получает, сколько байт открытого текста уже расшифровано.
     * Признак последнего чанка в AAD обязателен: после него не должно быть данных,
     * а до него — обрыва. Если задан [expectedSha256], он сверяется с полученным —
     * отрезанный хвост или подмена объекта обнаруживаются.
     */
    fun decryptFile(
        src: File,
        dst: File,
        dataKey: ByteArray,
        expectedSha256: String? = null,
        onProgress: ((Long) -> Unit)? = null
    ): String {
        val part = File(dst.parentFile, dst.name + ".part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            BufferedInputStream(FileInputStream(src)).use { ins ->
                val header = ByteArray(OBJ_HEADER_LEN)
                readFully(ins, header)
                if (!header.copyOfRange(0, 5).contentEquals(OBJ_MAGIC)) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_not_object))
                if (header[5] != OBJ_VERSION) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_version))
                val prefix = header.copyOfRange(6 + ID_LEN, 6 + ID_LEN + PREFIX_LEN)
                var sawLast = false
                BufferedOutputStream(FileOutputStream(part)).use { out ->
                    val cipher = newCipher()
                    val key = SecretKeySpec(dataKey, "AES")
                    var index = 0
                    var done = 0L
                    while (true) {
                        val lenBuf = ByteArray(4)
                        val r = readUpTo(ins, lenBuf)
                        if (r <= 0) break
                        if (r < 4) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_truncated))
                        val ctLen = ByteBuffer.wrap(lenBuf).int
                        if (ctLen < 16 || ctLen > CHUNK_SIZE + 16) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_damaged))
                        val ct = ByteArray(ctLen)
                        readFully(ins, ct)
                        val nonce = nonceFor(prefix, index)
                        // Писатель всегда заполняет чанк до CHUNK_SIZE, поэтому неполный чанк может
                        // быть только последним. Полный обычно не последний, но бывает и последним.
                        val full = ctLen == CHUNK_SIZE + 16
                        val plain: ByteArray
                        val last: Boolean
                        if (full) {
                            val normal = gcmOpenOrNull(cipher, key, nonce, chunkAad(header, index, false), ct)
                            if (normal != null) {
                                plain = normal
                                last = false
                            } else {
                                plain = gcmOpenOrNull(cipher, key, nonce, chunkAad(header, index, true), ct)
                                    ?: throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_decrypt))
                                last = true
                            }
                        } else {
                            plain = gcmOpenOrNull(cipher, key, nonce, chunkAad(header, index, true), ct)
                                ?: throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_decrypt))
                            last = true
                        }
                        out.write(plain)
                        digest.update(plain)
                        done += plain.size.toLong()
                        onProgress?.invoke(done)
                        wipe(plain)
                        wipe(ct)
                        index++
                        if (last) {
                            sawLast = true
                            break
                        }
                    }
                    if (!sawLast) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_incomplete))
                    if (ins.read() >= 0) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_extra))
                }
            }
            val sha = hex(digest.digest())
            if (expectedSha256 != null && !expectedSha256.equals(sha, ignoreCase = true)) {
                throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_sha))
            }
            if (!part.renameTo(dst)) {
                dst.delete()
                if (!part.renameTo(dst)) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_rename_dec))
            }
            return sha
        } catch (e: Exception) {
            // Частично записанный открытый текст затираем перед удалением: папка назначения
            // может быть в общей памяти устройства.
            wipeFile(part)
            throw e
        }
    }

    /** Затирает файл нулями (по возможности) и удаляет его. */
    private fun wipeFile(f: File) {
        try {
            if (f.exists() && f.isFile) {
                java.io.RandomAccessFile(f, "rw").use { raf ->
                    val len = raf.length()
                    val zero = ByteArray(64 * 1024)
                    var pos = 0L
                    while (pos < len) {
                        val n = minOf(zero.size.toLong(), len - pos).toInt()
                        raf.write(zero, 0, n)
                        pos += n
                    }
                    raf.setLength(0)
                }
            }
        } catch (e: Exception) {
            Diag.warn("TransitCrypto", e)
        }
        f.delete()
    }

    private fun readFully(ins: BufferedInputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val r = ins.read(buf, off, buf.size - off)
            if (r < 0) throw CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_truncated))
            off += r
        }
    }

    private fun readUpTo(ins: BufferedInputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val r = ins.read(buf, off, buf.size - off)
            if (r < 0) break
            off += r
        }
        return off
    }
}
