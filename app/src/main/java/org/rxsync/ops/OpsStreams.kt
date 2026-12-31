package org.rxsync.ops

import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Потоки с общим соединением: ошибка чтения, записи или закрытия сразу закрывает соединение, чтобы
 * следующее действие задания начало с нового канала. */
internal class GuardedInput(private val inner: InputStream, private val onError: () -> Unit) : InputStream() {
    private val failed = AtomicBoolean(false)

    override fun read(): Int = guard { inner.read() }
    override fun read(b: ByteArray): Int = guard { inner.read(b) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = guard { inner.read(b, off, len) }

    override fun close() {
        try {
            inner.close()
        } catch (e: Exception) {
            fail()
            throw e
        }
    }

    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        fail()
        throw e
    }

    private fun fail() {
        if (failed.compareAndSet(false, true)) onError()
    }
}

internal class GuardedOutput(private val inner: OutputStream, private val onError: () -> Unit) : OutputStream() {
    private val failed = AtomicBoolean(false)

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(b: ByteArray) = write(b, 0, b.size)
    override fun write(b: ByteArray, off: Int, len: Int) = guard { inner.write(b, off, len) }
    override fun flush() = guard { inner.flush() }

    override fun close() {
        try {
            inner.close()
        } catch (e: Exception) {
            fail()
            throw e
        }
    }

    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        fail()
        throw e
    }

    private fun fail() {
        if (failed.compareAndSet(false, true)) onError()
    }
}
