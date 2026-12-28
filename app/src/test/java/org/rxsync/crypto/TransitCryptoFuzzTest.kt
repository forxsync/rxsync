package org.rxsync.crypto

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Детерминированный фаззинг объектов RXSE1: случайный мусор, обрезки валидного
 * объекта, перебор одиночных байтов. Инварианты:
 *  - любой повреждённый/случайный ввод даёт CryptoException, а не иное исключение
 *    и не зависание;
 *  - валидный объект с изменённым любым байтом не расшифровывается
 *    (заголовок или тег GCM не сходятся).
 */
class TransitCryptoFuzzTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val key = ByteArray(32) { (it * 11 + 5).toByte() }
    private val fileId = ByteArray(16) { 7 }

    private fun data(size: Int): ByteArray = ByteArray(size) { (it % 251).toByte() }

    private fun encrypt(bytes: ByteArray): File {
        val src = File(tmp.root, "s-${System.nanoTime()}.bin").apply { writeBytes(bytes) }
        val obj = File(tmp.root, "o-${System.nanoTime()}.bin")
        TransitCrypto.encryptFile(src, obj, key, fileId)
        return obj
    }

    /** Расшифровка с ключом без ожидаемого SHA: успех возможен, всё остальное — CryptoException. */
    private fun decryptExpectingEitherErrorOrSuccess(obj: File): Boolean {
        val out = File(tmp.root, "out-${System.nanoTime()}.bin")
        return try {
            TransitCrypto.decryptFile(obj, out, key, null)
            true
        } catch (e: TransitCrypto.CryptoException) {
            false
        }
    }

    @Test
    fun randomGarbageThrowsCryptoOrDecryptsNeverHangs() {
        val rnd = java.util.Random(20261227)
        repeat(300) { i ->
            val len = rnd.nextInt(900)
            val bytes = ByteArray(len).also { rnd.nextBytes(it) }
            val f = File(tmp.root, "g$i.bin").apply { writeBytes(bytes) }
            decryptExpectingEitherErrorOrSuccess(f)
        }
    }

    @Test
    fun everyTruncationOfValidObjectFailsCleanly() {
        val obj = encrypt(data(1000)) // один чанк
        val all = obj.readBytes()
        for (cut in 0 until all.size) {
            val f = File(tmp.root, "t$cut.bin")
            f.writeBytes(all.copyOf(cut))
            val ok = decryptExpectingEitherErrorOrSuccess(f)
            assertTrue("обрезка $cut из ${all.size} не должна расшифровываться", !ok)
        }
    }

    @Test
    fun everySingleBitFlipFails() {
        val obj = encrypt(data(700))
        val all = obj.readBytes()
        for (pos in all.indices) {
            val f = File(tmp.root, "b$pos.bin")
            val mutated = all.copyOf()
            mutated[pos] = (mutated[pos].toInt() xor 1).toByte()
            f.writeBytes(mutated)
            val ok = decryptExpectingEitherErrorOrSuccess(f)
            assertTrue("изменение байта $pos из ${all.size} не должно расшифровываться", !ok)
        }
    }

    @Test
    fun multiChunkTruncationsAtBoundariesFail() {
        val obj = encrypt(data(TransitCrypto.CHUNK_SIZE * 2 + 123)) // три чанка
        val all = obj.readBytes()
        val step = TransitCrypto.CHUNK_SIZE + 16
        for (cut in listOf(35, 39, 39 + step, 39 + step * 2, all.size - 1)) {
            val f = File(tmp.root, "m$cut.bin")
            f.writeBytes(all.copyOf(cut))
            val ok = decryptExpectingEitherErrorOrSuccess(f)
            assertTrue("обрезка $cut не должна расшифровываться", !ok)
        }
    }

    @Test
    fun objectSizeMatchesForManySizes() {
        val sizes = (0..20).toList() + listOf(
            100, 4095, 4096, 65_535, 65_536,
            TransitCrypto.CHUNK_SIZE - 1, TransitCrypto.CHUNK_SIZE, TransitCrypto.CHUNK_SIZE + 1,
            TransitCrypto.CHUNK_SIZE * 2 - 1, TransitCrypto.CHUNK_SIZE * 2,
            TransitCrypto.CHUNK_SIZE * 2 + 1
        )
        for (size in sizes) {
            val obj = encrypt(data(size))
            assertEquals("размер $size", TransitCrypto.objectSize(size.toLong()), obj.length())
        }
    }

    @Test
    fun shortRandomIndexesReturnNullFast() {
        // Индексы короче заголовка+nonce возвращают null до вывода ключа (без Argon2id).
        val rnd = java.util.Random(777)
        repeat(100) { i ->
            val len = rnd.nextInt(105)
            val bytes = ByteArray(len).also { rnd.nextBytes(it) }
            assertEquals("openIndex короткий мусор $i", null, TransitCrypto.openIndex(bytes, key))
            assertEquals(
                "openIndexWithPassword короткий мусор $i",
                null,
                TransitCrypto.openIndexWithPassword(bytes, "pw".toCharArray())
            )
        }
    }
}
