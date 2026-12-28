package org.rxsync.sync

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Diag
import org.rxsync.ui.Str
import org.rxsync.app.R

/**
 * Файловые операции шифрованного архива и восстановления: обход источника, контрольная
 * сумма, атомарная копия, чтение индекса, уборка. Без Android — проверяется JVM-тестами.
 */
internal object ArchiveFs {

    /** Предел размера индекса: свой индекс — единицы килобайт; больше — ошибка, а не падение. */
    const val MAX_INDEX_BYTES = 64L * 1024 * 1024

    /** Файл источника в плане шифрования. */
    class PlanItem(
        val path: String,
        val file: File,
        val size: Long,
        val mtime: Long,
        val old: ArchiveManifest.Entry?
    ) {
        /** Файл новый или изменился (размер либо время относительно индекса). */
        val needsWork: Boolean
            get() = old == null || old.size != size || old.mtime != mtime
    }

    /** Обход папки источника по именам: файлы попадают в [out] с путём «префикс/имя». */
    fun walkFiles(
        dir: File,
        prefix: String,
        out: MutableList<PlanItem>,
        oldMap: Map<String, ArchiveManifest.Entry>
    ) {
        val list = dir.listFiles() ?: return
        val sorted = list.sortedBy { it.name }
        for (f in sorted) {
            // Ссылка каталога не раскрывается: rsync такие ссылки не разворачивает,
            // и в архив не должны попадать файлы вне выбранной папки.
            val link = java.nio.file.Files.isSymbolicLink(f.toPath())
            if (f.isDirectory && !link) {
                walkFiles(f, prefix + "/" + f.name, out, oldMap)
            } else if (f.isFile) {
                val rel = prefix + "/" + f.name
                out.add(PlanItem(rel, f, f.length(), f.lastModified(), oldMap[rel]))
            }
        }
    }

    /** Контрольная сумма SHA-256 файла (hex). */
    fun sha256(file: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = ins.read(buf)
                if (r < 0) break
                d.update(buf, 0, r)
            }
        }
        return TransitCrypto.hex(d.digest())
    }

    /** Копия через .part + fsync + переименование. */
    fun copyAtomic(src: File, dst: File) {
        val part = File(dst.parentFile, dst.name + ".part")
        try {
            FileInputStream(src).use { ins ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = ins.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                    }
                    out.flush()
                    out.fd.sync()
                }
            }
            if (!part.renameTo(dst)) {
                dst.delete()
                if (!part.renameTo(dst)) throw Exception(Str.get(R.string.enc_err_write_file, dst.absolutePath))
            }
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    /** Индекс архива: зашифрованный файл, открытый ключом данных. null — нет, битый или чужой ключ. */
    fun readIndex(file: File, key: ByteArray): ArchiveManifest? {
        return try {
            if (!file.isFile || file.length() > MAX_INDEX_BYTES) return null
            val text = TransitCrypto.openIndex(file.readBytes(), key) ?: return null
            ArchiveManifest.fromJson(text)
        } catch (e: Exception) {
            null
        }
    }

    /** Есть ли в папках-источниках хоть один незашифрованный файл. */
    fun hasPlain(sources: List<File>): Boolean {
        for (s in sources) {
            if (!s.isDirectory) continue
            if (containsFile(s)) return true
        }
        return false
    }

    /** Есть ли файлы в папке (рекурсивно). */
    fun containsFile(dir: File): Boolean {
        val list = dir.listFiles() ?: return false
        for (f in list) {
            if (f.isDirectory) {
                if (containsFile(f)) return true
            } else if (f.isFile) return true
        }
        return false
    }

    /** Удаляет пустые вложенные папки, но саму папку-источник (назначение ведущего) оставляет. */
    fun removeEmptyInside(dir: File) {
        val list = dir.listFiles() ?: return
        for (f in list) {
            if (!f.isDirectory) continue
            removeSubdirs(f)
            val left = f.listFiles()
            if (left != null && left.isEmpty()) f.delete()
        }
    }

    /** Удаляет пустые папки внутри [dir] и саму [dir], если она опустела. */
    fun removeSubdirs(dir: File) {
        val list = dir.listFiles() ?: return
        for (f in list) if (f.isDirectory) removeSubdirs(f)
        val left = dir.listFiles()
        if (left != null && left.isEmpty()) dir.delete()
    }

    /** Затирает (best-effort) и удаляет расшифрованные файлы временной папки. */
    fun wipeTree(dir: File) {
        try {
            val list = dir.listFiles() ?: return
            for (f in list) {
                if (f.isDirectory) {
                    wipeTree(f)
                } else {
                    try {
                        RandomAccessFile(f, "rw").use { raf ->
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
                    } catch (e: Exception) {
                        Diag.warn("RestoreRunner", e)
                    }
                    f.delete()
                }
            }
            dir.delete()
        } catch (e: Exception) {
            Diag.warn("RestoreRunner", e)
        }
    }
}
