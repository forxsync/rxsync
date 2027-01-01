package org.rxsync.ops

import java.io.InputStream
import java.io.OutputStream

/** Запись каталога: имя, папка ли это, размер файла в байтах (у папки −1) и символическая ли это ссылка. */
class OpsEntry(val name: String, val dir: Boolean, val size: Long, val link: Boolean = false)

class OpsException(message: String) : Exception(message)

interface FileOps {

    fun list(path: String): List<OpsEntry>

    /** Сведения об объекте [path] или null, если его нет. */
    fun stat(path: String): OpsEntry?

    fun mkdir(path: String)

    fun delete(path: String, dir: Boolean)

    /** Переименовывает объект [from] в [to] в пределах своей стороны (папку — с содержимым). */
    fun rename(from: String, to: String)

    fun openRead(path: String): InputStream

    /** Открывает файл [path] на запись, заменяя существующий; закрытие потока завершает передачу. */
    fun openWrite(path: String): OutputStream

    val dualStreams: Boolean get() = true

    fun close() {}
}
