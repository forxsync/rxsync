package org.rxsync.crypto

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.spec.SecretKeySpec
import org.rxsync.data.Diag

/**
 * Объекты транзитного архива (формат RXSE1): заголовок, чанки, шифрование и расшифровка
 * файлов. Ключи и параметры формата — в [TransitCrypto].
 */
internal object TransitFile {

/** Длина заголовка объекта — для проверки файла. */
fun isObjectFile(file: File): Boolean {
    if (file.length() < TransitCrypto.OBJ_HEADER_LEN) return false
    return try {
        FileInputStream(file).use { ins ->
            val m = ByteArray(5)
            if (ins.read(m) != 5) return false
            m.contentEquals(TransitCrypto.OBJ_MAGIC)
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
    if (plainSize < 0) return TransitCrypto.OBJ_HEADER_LEN.toLong()
    // Пустой файл — один пустой чанк; полный чанк в конце не дополняется пустым.
    val chunks = maxOf(1, (plainSize + TransitCrypto.CHUNK_SIZE - 1) / TransitCrypto.CHUNK_SIZE)
    return TransitCrypto.OBJ_HEADER_LEN + plainSize + chunks * (TransitCrypto.TAG_BITS / 8 + 4)
}

/**
 * Шифрует файл [src] в объект [dst] (через .part + fsync + переименование).
 * Возвращает SHA-256 открытого текста (TransitCrypto.hex). onProgress — сколько байт обработано.
 */
fun encryptFile(src: File, dst: File, dataKey: ByteArray, fileId: ByteArray, onProgress: ((Long) -> Unit)? = null): String {
    val prefix = TransitCrypto.randomBytes(TransitCrypto.PREFIX_LEN)
    val header = ByteBuffer.allocate(TransitCrypto.OBJ_HEADER_LEN)
        .put(TransitCrypto.OBJ_MAGIC).put(TransitCrypto.OBJ_VERSION).put(fileId).put(prefix)
        .putInt(TransitCrypto.CHUNK_SIZE).put(0.toByte()).array()
    val part = File(dst.parentFile, dst.name + ".part")
    val digest = MessageDigest.getInstance("SHA-256")
    var done = 0L
    try {
        BufferedInputStream(FileInputStream(src)).use { ins ->
            FileOutputStream(part).use { fos ->
                val out = BufferedOutputStream(fos, 64 * 1024)
                out.write(header)
                val cipher = TransitCrypto.newCipher()
                val key = SecretKeySpec(dataKey, "AES")
                // Буферы общие на все чанки файла: по одному на файл вместо аллокации на чанк.
                val buf = ByteArray(TransitCrypto.CHUNK_SIZE)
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
                    while (len < TransitCrypto.CHUNK_SIZE) {
                        val r = ins.read(buf, len, TransitCrypto.CHUNK_SIZE - len)
                        if (r < 0) break
                        len += r
                    }
                    // Чанк последний, если он неполный или за ним нет данных.
                    var last = len < TransitCrypto.CHUNK_SIZE
                    if (!last) {
                        val b = ins.read()
                        if (b < 0) last = true else pending = b
                    }
                    // Полный чанк шифруется прямо из буфера, неполный — короткой копией.
                    val chunk = if (len == TransitCrypto.CHUNK_SIZE) buf else buf.copyOf(len)
                    val ct = TransitCrypto.gcmSeal(cipher, key, nonceFor(prefix, index), chunkAad(header, index, last), chunk)
                    ByteBuffer.wrap(lenField).putInt(ct.size)
                    out.write(lenField)
                    out.write(ct)
                    if (len > 0) digest.update(chunk, 0, len)
                    // Открытый текст чанка в куче больше не нужен — затираем.
                    TransitCrypto.wipe(chunk)
                    if (chunk !== buf) TransitCrypto.wipe(buf)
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
            if (!part.renameTo(dst)) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_rename_obj))
        }
        return TransitCrypto.hex(digest.digest())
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
 * Расшифровывает объект в [dst] и возвращает SHA-256 открытого текста (TransitCrypto.hex).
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
            val header = ByteArray(TransitCrypto.OBJ_HEADER_LEN)
            readFully(ins, header)
            if (!header.copyOfRange(0, 5).contentEquals(TransitCrypto.OBJ_MAGIC)) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_not_object))
            if (header[5] != TransitCrypto.OBJ_VERSION) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_version))
            val prefix = header.copyOfRange(6 + TransitCrypto.ID_LEN, 6 + TransitCrypto.ID_LEN + TransitCrypto.PREFIX_LEN)
            var sawLast = false
            BufferedOutputStream(FileOutputStream(part)).use { out ->
                val cipher = TransitCrypto.newCipher()
                val key = SecretKeySpec(dataKey, "AES")
                var index = 0
                var done = 0L
                while (true) {
                    val lenBuf = ByteArray(4)
                    val r = readUpTo(ins, lenBuf)
                    if (r <= 0) break
                    if (r < 4) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_truncated))
                    val ctLen = ByteBuffer.wrap(lenBuf).int
                    if (ctLen < 16 || ctLen > TransitCrypto.CHUNK_SIZE + 16) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_damaged))
                    val ct = ByteArray(ctLen)
                    readFully(ins, ct)
                    val nonce = nonceFor(prefix, index)
                    // Писатель всегда заполняет чанк до TransitCrypto.CHUNK_SIZE, поэтому неполный чанк может
                    // быть только последним. Полный обычно не последний, но бывает и последним.
                    val full = ctLen == TransitCrypto.CHUNK_SIZE + 16
                    val plain: ByteArray
                    val last: Boolean
                    if (full) {
                        val normal = TransitCrypto.gcmOpenOrNull(cipher, key, nonce, chunkAad(header, index, false), ct)
                        if (normal != null) {
                            plain = normal
                            last = false
                        } else {
                            plain = TransitCrypto.gcmOpenOrNull(cipher, key, nonce, chunkAad(header, index, true), ct)
                                ?: throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_decrypt))
                            last = true
                        }
                    } else {
                        plain = TransitCrypto.gcmOpenOrNull(cipher, key, nonce, chunkAad(header, index, true), ct)
                            ?: throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_decrypt))
                        last = true
                    }
                    out.write(plain)
                    digest.update(plain)
                    done += plain.size.toLong()
                    onProgress?.invoke(done)
                    TransitCrypto.wipe(plain)
                    TransitCrypto.wipe(ct)
                    index++
                    if (last) {
                        sawLast = true
                        break
                    }
                }
                if (!sawLast) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_incomplete))
                if (ins.read() >= 0) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_extra))
            }
        }
        val sha = TransitCrypto.hex(digest.digest())
        if (expectedSha256 != null && !expectedSha256.equals(sha, ignoreCase = true)) {
            throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_sha))
        }
        if (!part.renameTo(dst)) {
            dst.delete()
            if (!part.renameTo(dst)) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_rename_dec))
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
        if (r < 0) throw TransitCrypto.CryptoException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.tc_err_truncated))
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
