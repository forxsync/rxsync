package org.rxsync.data

import android.content.Context
import android.net.Uri
import java.io.InputStream

/**
 * Импорт ключа SSH из файла, выбранного системным окном.
 * Экран только показывает итог: ключ, запрос парольной фразы или сообщение об ошибке.
 */
object KeyFiles {

    /** Наибольший размер файла ключа (байт). */
    const val MAX_SIZE = 64 * 1024

    sealed class Result {
        class Imported(val key: SshKey) : Result()

        /** Ключ зашифрован: нужно спросить парольную фразу и вызвать снова. */
        object NeedPassphrase : Result()

        class Failed(val message: String) : Result()
    }

    /**
     * Читает файл по [uri] (не больше [MAX_SIZE]) и сохраняет ключ в хранилище.
     * Работа с файлом и криптография — вызывать в фоновом потоке.
     */
    fun importFromUri(context: Context, uri: Uri, passphrase: CharArray?): Result {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { readLimited(it) }
                ?: throw SshKeyException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_open))
            val text = String(bytes, Charsets.UTF_8)
            val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_default_name)
            Result.Imported(SshKeys.importKey(context, name, text, passphrase))
        } catch (e: SshKeyException) {
            if (passphrase == null && e.message == SshKeys.PASSPHRASE_REQUIRED) Result.NeedPassphrase
            else Result.Failed(e.message ?: org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_import))
        } catch (e: Exception) {
            Result.Failed(org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_read))
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > MAX_SIZE) throw SshKeyException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_too_big))
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
