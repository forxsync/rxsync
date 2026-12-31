package org.rxsync.ops

import java.io.InputStream
import java.io.OutputStream

/** Запись каталога: имя, папка ли это, размер файла в байтах (у папки −1) и символическая ли это
 * ссылка. Ссылка не раскрывается: [dir] у неё false, даже если она ведёт на папку. */
class OpsEntry(val name: String, val dir: Boolean, val size: Long, val link: Boolean = false)

/** Отказ файловой операции с готовым для пользователя текстом. */
class OpsException(message: String) : Exception(message)

/** Файловые операции одной стороны: устройства, FTP/FTPS или SFTP. */
interface FileOps {

    /** Содержимое каталога [path]. Символические ссылки не раскрываются: у них [OpsEntry.link]
     * равно true, а [OpsEntry.dir] — false. */
    fun list(path: String): List<OpsEntry>

    /** Сведения об объекте [path] или null, если его нет. По символической ссылке не переходит: у
     * ссылки [OpsEntry.link] равно true, а [OpsEntry.dir] — false. */
    fun stat(path: String): OpsEntry?

    fun mkdir(path: String)

    /** Удаляет файл ([dir] = false) или пустую папку ([dir] = true). */
    fun delete(path: String, dir: Boolean)

    /** Переименовывает объект [from] в [to] в пределах своей стороны (папку — с содержимым). */
    fun rename(from: String, to: String)

    /** Открывает файл [path] на чтение; закрытие потока завершает передачу. */
    fun openRead(path: String): InputStream

    /** Открывает файл [path] на запись, заменяя существующий; закрытие потока завершает передачу. */
    fun openWrite(path: String): OutputStream

    val dualStreams: Boolean get() = true

    fun close() {}
}
