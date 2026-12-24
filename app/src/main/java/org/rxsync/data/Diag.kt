package org.rxsync.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Записи о сбоях, которые приложение перенесло молча: на экране их не видно, но они
 * объясняют, почему что-то не сделалось (не записался журнал, не сохранился кэш,
 * не поставлен будильник). Файл лежит только на устройстве (`filesDir/diag.log`),
 * никуда не отправляется; та же строка дублируется в системный журнал (Log.w).
 *
 * Пишутся только тег, тип исключения и его сообщение: пароли, ключи, имена профилей
 * и пути в вызов не передаются.
 */
object Diag {

    private const val FILE_NAME = "diag.log"
    private const val MAX_BYTES = 128 * 1024
    private const val KEEP_BYTES = 96 * 1024
    private const val MAX_MESSAGE = 200

    private val lock = Any()
    private val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Volatile
    private var appContext: Context? = null

    /** Вызывается из [ProfileStore.init] — через него проходят все входы в приложение. */
    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    /** Запоминает пережитый сбой. */
    fun warn(tag: String, e: Throwable) {
        val message = e.message?.take(MAX_MESSAGE).orEmpty()
        // Диагностика сама не должна ронять работу: на JVM (юнит-тесты) Log недоступен.
        try {
            Log.w("Rxsync/$tag", "$tag: ${e.javaClass.simpleName}: $message")
        } catch (ignored: Exception) {
        }
        val ctx = appContext ?: return
        synchronized(lock) {
            try {
                val file = File(ctx.filesDir, FILE_NAME)
                file.appendText("${time.format(Date())} $tag: ${e.javaClass.simpleName}: $message\n")
                if (file.length() > MAX_BYTES) trim(file)
            } catch (ignored: Exception) {
                // Запись в файл вспомогательная: если и она не удалась, остаётся строка в Log.w.
            }
        }
    }

    /** Срезает старую часть, оставляя хвост с целой строки. */
    private fun trim(file: File) {
        val all = file.readBytes()
        var from = all.size - KEEP_BYTES
        while (from < all.size && all[from] != '\n'.code.toByte()) from++
        if (from < all.size) from++
        file.writeBytes(all.copyOfRange(minOf(from, all.size), all.size))
    }
}
