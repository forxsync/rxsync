package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.app.R
import org.rxsync.crypto.TransitCrypto

/**
 * Расшифровка файлов архива профиля в выбранную папку на устройстве или на сервере.
 * Объекты архива читает [RestoreSession] (с устройства или с сервера), ход сообщается
 * слушателю [RestoreRunner.Listener]; файлы пишутся через `.part` с проверкой SHA-256
 * из индекса.
 */
internal object RestoreDecrypt {

    /**
     * Расшифровывает файлы архива. Пути из индекса сохраняются (папка источника внутри
     * выбранной папки). [src] читает архив (с устройства или с сервера).
     *
     * На устройство ([destLocal] = true): файлы пишутся в [destDir]; существующие файлы
     * того же размера и времени при [skipExisting] пропускаются.
     *
     * На сервер ([destLocal] = false): файлы расшифровываются во временную папку и
     * отправляются через rsync в папку [destPath] сессией [up]; при [skipExisting] уже
     * лежащие там файлы не перезаписываются, ничего не удаляется. Временная папка
     * затирается (best-effort) и удаляется.
     *
     * [dataKey] затирает вызывающий.
     */
    fun run(
        context: Context,
        src: RestoreSession,
        archiveDir: String,
        manifest: ArchiveManifest,
        dataKey: ByteArray,
        destLocal: Boolean,
        destDir: File?,
        destPath: String?,
        up: RestoreSession?,
        skipExisting: Boolean,
        listener: RestoreRunner.Listener?,
        log: (String) -> Unit
    ): RestoreRunner.Result {
        val remote = !destLocal
        var root: File? = null
        var stageDir: File? = null
        if (remote) {
            if (destPath.isNullOrBlank()) throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_no_server_dir))
            if (up == null) throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_no_upload_access))
            stageDir = File(context.cacheDir, "restore-up")
            stageDir.deleteRecursively()
            if (!stageDir.mkdirs() && !stageDir.isDirectory) {
                throw RestoreRunner.RestoreError(context.getString(R.string.restore_err_tmp_dir))
            }
        } else {
            val dir = destDir ?: throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_no_local_dir))
            dir.mkdirs()
            if (!dir.isDirectory) throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_mkdir, dir.absolutePath))
            root = try {
                dir.canonicalFile
            } catch (e: Exception) {
                dir.absoluteFile
            }
        }
        val tmpDir = File(context.cacheDir, "restore-obj")
        tmpDir.deleteRecursively()
        tmpDir.mkdirs()

        try {
            val pending = ArrayList<ArchiveManifest.Entry>()
            var skipped = 0
            var badPath = 0
            for (e in manifest.entries) {
                if (!ArchivePaths.safeRelative(e.path)) {
                    badPath++
                    log(context.getString(R.string.rr_log_bad_path, e.path))
                    continue
                }
                if (!remote && skipExisting) {
                    val out = File(destDir!!, e.path)
                    if (out.isFile && out.length() == e.size &&
                        Math.abs(out.lastModified() / 1000 - e.mtime / 1000) <= 1
                    ) {
                        skipped++
                        continue
                    }
                }
                pending.add(e)
            }
            if (badPath > 0) log(context.getString(R.string.rr_log_outside_count, badPath))

            val needBytes = pending.sumOf { it.size }
            // При восстановлении на сервер расшифрованные файлы копятся во временной папке
            // (кэш), и рядом лежит скачиваемый объект — самый большой из них.
            val objExtra = if (remote) pending.maxOfOrNull { TransitCrypto.objectSize(it.size) } ?: 0L else 0L
            // Запас на временные файлы rsync и служебные записи: 1% или 1 МиБ, что больше.
            val reserve = maxOf(1L shl 20, needBytes / 100)
            val required = needBytes + objExtra + reserve
            val spaceDir = if (remote) stageDir!! else destDir!!
            val usable = try {
                org.rxsync.util.Storage.freeBytes(spaceDir)
            } catch (e: Exception) {
                Long.MAX_VALUE
            }
            if (usable < required) {
                val what = if (remote) context.getString(R.string.rr_err_no_space_decrypt) else context.getString(R.string.rr_err_no_space)
                throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_space_detail, what, org.rxsync.ui.Fmt.bytes(context, required), org.rxsync.ui.Fmt.bytes(context, usable)))
            }

            var restored = 0
            var missing = 0
            var failed = 0
            var doneBytes = 0L
            var stopped = false
            val total = pending.size
            var shownPercent = -1
            var shownText = ""
            var shownName = ""
            var shownDownload = -2
            var shownDecrypt = -2
            // Ход текущего файла по этапам: скачивание объекта (только с сервера) и расшифровка.
            var download = if (src.local) -1 else 0
            var decrypt = 0
            // Имя файла передаётся отдельно от строки: экран ставит его второй строкой.
            var name = ""
            // Обновление прогресса при каждой смене процента, строки, имени или этапов — без лишней рассылки.
            fun report(bytes: Long, text: String) {
                val pct = if (needBytes <= 0) 100 else (bytes * 100 / needBytes).toInt().coerceIn(0, 99)
                if (pct == shownPercent && text == shownText && name == shownName &&
                    download == shownDownload && decrypt == shownDecrypt
                ) return
                shownPercent = pct
                shownText = text
                shownName = name
                shownDownload = download
                shownDecrypt = decrypt
                listener?.onProgress(RestoreRunner.Progress(pct, text, name, download, decrypt))
            }
            for ((i, e) in pending.withIndex()) {
                if (src.cancelled) {
                    stopped = true
                    break
                }
                name = e.path.substringAfterLast('/')
                val fileText = context.getString(R.string.rr_log_progress_file, i + 1, total)
                download = if (src.local) -1 else 0
                decrypt = 0
                report(doneBytes, fileText)
                val out = File(if (remote) stageDir!! else destDir!!, e.path)
                if (root != null && !ArchivePaths.insideRoot(out, root)) {
                    log(context.getString(R.string.rr_log_outside_path, e.path))
                    failed++
                    continue
                }
                // Скачивание объекта с сервера и расшифровка занимают в общем проценте
                // по половине места файла; их раздельный ход показывают две полоски.
                val objectBytes = TransitCrypto.objectSize(e.size)
                val obj = try {
                    src.objectFile(archiveDir, e.obj, tmpDir, objectBytes) { got ->
                        if (download < 100) {
                            download = (got * 100 / objectBytes).toInt().coerceIn(0, 100)
                            val part = got.coerceAtMost(objectBytes) * e.size / objectBytes / 2
                            report(doneBytes + part, fileText)
                        }
                    }
                } catch (ex: Exception) {
                    log(context.getString(R.string.rr_log_obj_error, e.obj, ex.message ?: ex.javaClass.simpleName))
                    null
                }
                if (obj == null) {
                    missing++
                    log(context.getString(R.string.rr_log_no_object, e.path))
                    continue
                }
                val fromServer = !src.local
                if (fromServer) download = 100
                report(doneBytes + if (fromServer) e.size / 2 else 0L, fileText)
                try {
                    out.parentFile?.mkdirs()
                    TransitCrypto.decryptFile(obj, out, dataKey, e.sha256) { fileDone ->
                        decrypt = if (e.size <= 0) 100
                        else (fileDone * 100 / e.size).toInt().coerceIn(0, 100)
                        val read = fileDone.coerceAtMost(e.size)
                        val part = if (fromServer) e.size / 2 + read / 2 else read
                        report(doneBytes + part, fileText)
                    }
                    try {
                        out.setLastModified(e.mtime)
                    } catch (ignored: Exception) {
                        // Время изменения — по возможности: на части хранилищ не ставится.
                    }
                    restored++
                    doneBytes += e.size
                    log(if (remote) context.getString(R.string.rr_log_decrypted, e.path) else context.getString(R.string.rr_log_restored, e.path))
                } catch (ex: Exception) {
                    failed++
                    log(context.getString(R.string.rr_err_decrypt, e.path, ex.message ?: ex.javaClass.simpleName))
                } finally {
                    if (!src.local) obj.delete()
                }
            }

            var sent = 0
            if (remote && !stopped && restored > 0) {
                // Отправка идёт по файлам целиком, поэтапных полосок для неё нет.
                listener?.onProgress(RestoreRunner.Progress(100, context.getString(R.string.rr_uploading), "", -1, -1))
                log(context.getString(R.string.rr_log_upload, destPath))
                sent = up!!.upload(stageDir!!, destPath ?: "", skipExisting)
                log(context.getString(R.string.rr_log_upload_count, sent))
            }
            listener?.onProgress(RestoreRunner.Progress(100, "", "", -1, -1))
            return RestoreRunner.Result(restored, skipped, missing, failed, doneBytes, stopped, sent)
        } finally {
            tmpDir.deleteRecursively()
            if (stageDir != null) ArchiveFs.wipeTree(stageDir)
        }
    }
}
