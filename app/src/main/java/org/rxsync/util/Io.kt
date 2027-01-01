package org.rxsync.util

import java.io.Closeable

object Io {

    fun close(c: Closeable?) {
        try {
            c?.close()
        } catch (ignored: Exception) {
        }
    }

    /** Для объектов без [Closeable] (свой Session, отключение соединения, снятие блокировки). */
    inline fun close(body: () -> Unit) {
        try {
            body()
        } catch (ignored: Exception) {
        }
    }
}
