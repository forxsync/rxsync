package org.rxsync.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Шифрование и расшифровка объектов RXSE1: границы чанков, повреждения и ключи. */
class TransitCryptoTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val key = ByteArray(32) { (it * 7 + 3).toByte() }
    private val fileId = ByteArray(16) { 42 }

    private fun data(size: Int): ByteArray = ByteArray(size) { (it % 251).toByte() }

    private fun sha256(b: ByteArray): String =
        TransitCrypto.hex(MessageDigest.getInstance("SHA-256").digest(b))

    /** Шифрует данные и возвращает (объект, sha256 открытого текста). */
    private fun encrypt(bytes: ByteArray): Pair<File, String> {
        val src = tmp.newFile("src-${System.nanoTime()}.bin").apply { writeBytes(bytes) }
        val obj = File(tmp.root, "obj-${System.nanoTime()}.bin")
        val sha = TransitCrypto.encryptFile(src, obj, key, fileId)
        return obj to sha
    }

    private fun decrypt(obj: File, sha: String? = null): ByteArray {
        val out = File(tmp.root, "out-${System.nanoTime()}.bin")
        TransitCrypto.decryptFile(obj, out, key, sha)
        return out.readBytes()
    }

    private fun expectCryptoError(block: () -> Unit) {
        try {
            block()
            fail("Ожидалась ошибка CryptoException")
        } catch (e: TransitCrypto.CryptoException) {
            // так и должно быть
        }
    }

    @Test
    fun emptyFile() {
        val (obj, sha) = encrypt(ByteArray(0))
        assertEquals(sha256(ByteArray(0)), sha)
        assertArrayEquals(ByteArray(0), decrypt(obj, sha))
    }

    @Test
    fun fileShorterThanChunk() {
        val bytes = data(1000)
        val (obj, sha) = encrypt(bytes)
        assertArrayEquals(bytes, decrypt(obj, sha))
    }

    @Test
    fun exactChunkBoundary() {
        val bytes = data(TransitCrypto.CHUNK_SIZE)
        val (obj, sha) = encrypt(bytes)
        assertArrayEquals(bytes, decrypt(obj, sha))
    }

    @Test
    fun chunkPlusOneByte() {
        val bytes = data(TransitCrypto.CHUNK_SIZE + 1)
        val (obj, sha) = encrypt(bytes)
        assertArrayEquals(bytes, decrypt(obj, sha))
    }

    @Test
    fun severalChunks() {
        val bytes = data(TransitCrypto.CHUNK_SIZE * 3 + 12345)
        val (obj, sha) = encrypt(bytes)
        assertArrayEquals(bytes, decrypt(obj, sha))
    }

    @Test
    fun wrongKeyFails() {
        val (obj, _) = encrypt(data(1000))
        val out = tmp.newFile("wrong-key.bin")
        expectCryptoError { TransitCrypto.decryptFile(obj, out, ByteArray(32) { 1 }, null) }
    }

    @Test
    fun wrongSha256Fails() {
        val bytes = data(1000)
        val (obj, _) = encrypt(bytes)
        expectCryptoError { decrypt(obj, "00".repeat(32)) }
    }

    @Test
    fun truncatedFileFails() {
        val bytes = data(TransitCrypto.CHUNK_SIZE * 2 + 100)
        val (obj, _) = encrypt(bytes)
        // Отрезаем последний чанк вместе с полем длины: последнего признака в потоке нет.
        val cut = File(tmp.root, "cut.bin")
        val all = obj.readBytes()
        cut.writeBytes(all.copyOfRange(0, all.size - 5))
        expectCryptoError { decrypt(cut) }
    }

    @Test
    fun trailingBytesFail() {
        val (obj, _) = encrypt(data(1000))
        val extra = File(tmp.root, "extra.bin")
        extra.writeBytes(obj.readBytes() + byteArrayOf(0, 0, 0, 0))
        expectCryptoError { decrypt(extra) }
    }

    @Test
    fun badMagicFails() {
        val (obj, _) = encrypt(data(100))
        val bad = obj.readBytes()
        bad[0] = 'X'.code.toByte()
        val f = File(tmp.root, "bad-magic.bin").apply { writeBytes(bad) }
        expectCryptoError { decrypt(f) }
    }

    @Test
    fun badVersionFails() {
        val (obj, _) = encrypt(data(100))
        val bad = obj.readBytes()
        bad[5] = 2
        val f = File(tmp.root, "bad-version.bin").apply { writeBytes(bad) }
        expectCryptoError { decrypt(f) }
    }

    @Test
    fun progressReportsBytesOfFile() {
        val bytes = data(TransitCrypto.CHUNK_SIZE * 2 + 10)
        val src = tmp.newFile("prog.bin").apply { writeBytes(bytes) }
        val obj = File(tmp.root, "prog-obj.bin")
        val out = File(tmp.root, "prog-out.bin")
        val sha = TransitCrypto.encryptFile(src, obj, key, fileId)

        var last = -1L
        TransitCrypto.decryptFile(obj, out, key, sha) { last = it }
        assertEquals(bytes.size.toLong(), last)
    }

    // ---------- индекс архива ----------

    private val password = "test-password-1".toCharArray()

    private fun sealManifest(json: String): Pair<ByteArray, ByteArray> {
        val key = TransitCrypto.newDataKey()
        return TransitCrypto.sealIndex(json, key, password) to key
    }

    @Test
    fun indexOpensWithKeyAndPassword() {
        val json = "{\"version\":1,\"entries\":[]}"
        val (data, key) = sealManifest(json)
        assertEquals(json, TransitCrypto.openIndex(data, key))
        val byPassword = TransitCrypto.openIndexWithPassword(data, password)
        assertNotNull(byPassword)
        assertEquals(json, byPassword!!.first)
        assertArrayEquals(key, byPassword.second)
    }

    @Test
    fun indexRejectsWrongPassword() {
        val (data, _) = sealManifest("{}")
        assertNull(TransitCrypto.openIndexWithPassword(data, "wrong-password".toCharArray()))
    }

    @Test
    fun indexRejectsTamperedBody() {
        val (data, key) = sealManifest("{\"a\":1}")
        data[data.size - 1] = (data[data.size - 1].toInt() xor 1).toByte()
        assertNull(TransitCrypto.openIndex(data, key))
    }

    @Test
    fun indexRejectsExcessiveKdfCost() {
        val (data, _) = sealManifest("{}")
        // Поднимаем заявленную память Argon2id выше потолка: такой индекс не должен приниматься.
        ByteBuffer.wrap(data).putInt(5, 1024 * 1024)
        assertNull(TransitCrypto.openIndexWithPassword(data, password))
    }

    @Test
    fun binaryIsNotAnObject() {
        val f = tmp.newFile("plain.bin").apply { writeBytes(data(1000)) }
        assertTrue(!TransitCrypto.isObjectFile(f))
        val (obj, _) = encrypt(data(1000))
        assertTrue(TransitCrypto.isObjectFile(obj))
    }

    @Test
    fun objectSizeMatchesEncryptedFile() {
        // Размер объекта, посчитанный по открытому тексту, должен совпасть с файлом
        // на границах чанка: пустой файл, меньше чанка, ровно чанк и чанк с хвостом.
        val sizes = intArrayOf(0, 1, 1000, TransitCrypto.CHUNK_SIZE, TransitCrypto.CHUNK_SIZE + 1)
        for (size in sizes) {
            val (obj, _) = encrypt(data(size))
            assertEquals("размер $size", TransitCrypto.objectSize(size.toLong()), obj.length())
        }
    }
}
