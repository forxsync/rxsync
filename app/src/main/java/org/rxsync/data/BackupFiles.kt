package org.rxsync.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import org.rxsync.crypto.BackupCrypto

/**
 * Файл резервной копии настроек: сборка и запись в выбранную папку, чтение и разбор
 * выбранного файла. Экран только спрашивает пароль и показывает итог.
 */
object BackupFiles {

    /** Наибольший размер файла резервной копии (байт). */
    const val MAX_SIZE = 8 * 1024 * 1024

    /** Прочитанный файл: расшифрованный или требующий пароля. */
    sealed class Opened {
        class Plain(val data: Backup.Data) : Opened()

        /** Файл зашифрован: нужен пароль ([parseEncrypted]). */
        class Encrypted(val bytes: ByteArray) : Opened()
    }

    /**
     * Собирает резервную копию и записывает её файлом [name] в папку [tree]
     * (адрес из системного выбора папки). Пароль передаётся только для шифрования
     * и затирается вызывающим. Работа с файлом — в фоновом потоке.
     */
    fun export(
        context: Context,
        tree: Uri,
        name: String,
        password: CharArray?,
        withPasswords: Boolean,
        withKeys: Boolean,
        allKeys: Boolean
    ) {
        val json = Backup.build(AndroidBackupStore(context), withPasswords, withKeys, allKeys)
        val plain = json.toByteArray(Charsets.UTF_8)
        val bytes: ByteArray = if (password != null) {
            BackupCrypto.encrypt(plain, password).also { java.util.Arrays.fill(plain, 0) }
        } else {
            plain
        }
        writeToTree(context, tree, name, bytes)
    }

    private fun writeToTree(context: Context, tree: Uri, name: String, bytes: ByteArray) {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            tree, DocumentsContract.getTreeDocumentId(tree)
        )
        val mime = if (name.endsWith("." + Backup.EXT_PLAIN)) "application/json" else "application/octet-stream"
        val doc = DocumentsContract.createDocument(resolver, parent, mime, name)
            ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_err_create_file))
        val out = resolver.openOutputStream(doc, "wt")
            ?: throw IOException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_err_open_write))
        out.use { it.write(bytes) }
    }

    /**
     * Читает выбранный файл (не больше [MAX_SIZE]) и разбирает его: незашифрованный —
     * сразу в данные, зашифрованный — возвращается байтами до ввода пароля.
     * Фоновый поток; ошибки — [BackupFormatException] или исключение чтения.
     */
    fun open(context: Context, uri: Uri): Opened {
        val bytes = context.contentResolver.openInputStream(uri)?.use { readLimited(it, MAX_SIZE) }
            ?: throw BackupFormatException(Backup.NOT_BACKUP)
        if (isEncrypted(bytes)) return Opened.Encrypted(bytes)
        return Opened.Plain(Backup.parse(String(bytes, Charsets.UTF_8)))
    }

    /** Разбор зашифрованного файла с паролем; пароль затирается. */
    fun parseEncrypted(bytes: ByteArray, password: CharArray): Backup.Data {
        // decrypt затирает переданный массив пароля.
        val plain = BackupCrypto.decrypt(bytes, password)
        val text = String(plain, Charsets.UTF_8)
        java.util.Arrays.fill(plain, 0)
        return Backup.parse(text)
    }

    /** Файл начинается с метки зашифрованной копии «RXSB». */
    private fun isEncrypted(bytes: ByteArray): Boolean = bytes.size >= 4 &&
        bytes[0] == 'R'.code.toByte() && bytes[1] == 'X'.code.toByte() &&
        bytes[2] == 'S'.code.toByte() && bytes[3] == 'B'.code.toByte()

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > limit) throw BackupFormatException(Backup.NOT_BACKUP)
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
