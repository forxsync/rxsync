package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshConfig
import org.rxsync.net.Ssh
import org.rxsync.util.Io
import org.rxsync.app.R

/**
 * Восстановление шифрованного архива профиля (`<назначение>/<имя>-Encrypted`):
 * показать, что в архиве, и расшифровать файлы в выбранную папку.
 *
 * Архив читается по тем же правилам, что и при шифровании: индекс `.rxsync-index`
 * и объекты из `data/` лежат на устройстве (направление «Только на устройстве») или на
 * сервере профиля (rsync-демон или rsync через SSH). Объекты с сервера скачиваются по
 * одному во временную папку и сразу удаляются после расшифровки; файлы пишутся через
 * `.part` с проверкой SHA-256 из индекса.
 */
object RestoreRunner {

    private const val ARCHIVE_SUFFIX = "-Encrypted"
    private const val DATA_DIR = "data"
    private const val INDEX_NAME = ".rxsync-index"

    /** Возможный архив профиля: папка `<назначение>/<имя>-Encrypted`. */
    class Candidate(val archiveDir: String, val name: String, val local: Boolean)

    /** Содержимое индекса и время его изменения (мс). */
    class IndexFile(val bytes: ByteArray, val time: Long)

    /**
     * Ход восстановления: [percent] — общий (0–100), [text] — строка о текущем шаге
     * («Файл 21 из 35», «Отправка на сервер…»), [name] — имя текущего файла (может быть пустым),
     * [download] — скачивание объекта с сервера (0–100, −1 — архив на устройстве или этапа нет),
     * [decrypt] — расшифровка (0–100, −1 — этапа нет).
     */
    class Progress(
        val percent: Int,
        val text: String,
        val name: String,
        val download: Int,
        val decrypt: Int
    )

    interface Listener {
        fun onProgress(p: Progress)
    }

    class RestoreError(message: String) : Exception(message)

    /** Итог восстановления. */
    data class Result(
        val restored: Int,
        val skipped: Int,
        val missing: Int,
        val failed: Int,
        val bytes: Long,
        val stopped: Boolean,
        /** Сколько файлов реально передано на сервер (при восстановлении на сервер). */
        val sent: Int = 0
    )

    /**
     * Где у профиля может лежать архив: рядом с папкой каждого источника в назначении.
     * У связанного профиля источник — назначение ведущего. Шифрование при этом может быть
     * уже выключено: архив мог остаться с прошлых запусков.
     */
    fun candidates(profile: Profile): List<Candidate> {
        val dest = profile.destination.trim().trimEnd('/')
        if (dest.isEmpty()) return emptyList()
        val local = profile.direction != Direction.TO_SERVER
        val names = LinkedHashSet<String>()
        val srcs = if (profile.linkLeaderId.isNotEmpty()) Links.sources(profile) else profile.sources
        for (s in srcs) {
            val n = ArchivePaths.baseName(s)
            if (n.isNotEmpty()) names.add(n)
        }
        return names.map { n -> Candidate("$dest/$n$ARCHIVE_SUFFIX", n, local) }
    }

    /**
     * Сессия доступа к архиву профиля. Для удалённого назначения держит SSH-транспорт,
     * пока открыта. Потокобезопасностью не занимается: вызывать из одного рабочего потока.
     */
    class Session(
        private val context: Context,
        val profile: Profile,
        prompt: Ssh.HostKeyPrompt?,
        private val log: (String) -> Unit,
        /** true — архив и папка на устройстве, false — на сервере профиля (rsync-демон или SSH). */
        val local: Boolean = profile.direction != Direction.TO_SERVER
    ) : java.io.Closeable {
        private val isSsh = !local && profile.protocol == Protocol.SSH
        private val rsyncBin = Binaries.rsync(context)
        private var transport: SshTransport? = null
        private var helperCmd: String? = null
        private var daemonPass: CharArray = CharArray(0)
        @Volatile
        private var current: Process? = null
        @Volatile
        var cancelled: Boolean = false

        init {
            if (!local) {
                if (isSsh) {
                    val helper = Binaries.sshHelper(context)
                    if (prompt == null) throw RestoreError(context.getString(R.string.rr_err_ssh_no))
                    if (helper == null) throw RestoreError(context.getString(R.string.rs_err_no_helper))
                    try {
                        val tr = SshTransport(context, profile, prompt, log)
                        tr.start()
                        transport = tr
                        RsyncRunner.transports[profile.id] = tr
                        helperCmd = tr.helperCommand(helper)
                    } catch (e: Exception) {
                        throw RestoreError(context.getString(R.string.rs_err_ssh, Ssh.trimMsg(e.message ?: context.getString(R.string.rr_err_connect))))
                    }
                } else if (profile.rsyncAuth != RsyncAuth.ANONYMOUS) {
                    daemonPass = Secrets.rsyncPassword(context, profile.id)
                }
            }
        }

        private fun remoteSpec(canonical: String, trailing: Boolean): String? =
            if (isSsh) RsyncRunner.remoteSpec(profile, SshConfig.rsync(profile).root, canonical, trailing)
            else RsyncArgs.hostPrefix(profile) + RsyncArgs.modulePath(canonical) + if (trailing) "/" else ""

        private fun exec(args: List<String>, onLine: ((String) -> Unit)? = null): Int {
            val bin = rsyncBin ?: throw RestoreError(context.getString(R.string.rs_err_no_binary))
            val full = ArrayList<String>()
            full.add(bin.absolutePath)
            full.addAll(args)
            val hc = helperCmd
            log(context.getString(R.string.rs_log_command, full.joinToString(" ").let {
                if (isSsh && hc != null) it.replace(hc, "<helper>") else it
            }))
            val p = RsyncProcess.start(
                full,
                context.filesDir,
                if (daemonPass.isNotEmpty()) String(daemonPass) else null
            )
            current = p
            try {
                RsyncProcess.readLines(p, { cancelled }) { line ->
                    log(line)
                    onLine?.invoke(line)
                }
                return p.waitFor()
            } catch (e: InterruptedException) {
                p.destroy()
                return -1
            } finally {
                if (current === p) current = null
            }
        }

        /** Индекс архива: локальный файл как есть или скачанный с сервера. null — индекса нет. */
        fun readIndex(archiveDir: String): IndexFile? {
            val idxPath = "$archiveDir/$INDEX_NAME"
            if (local) {
                val f = File(idxPath)
                if (!f.isFile || f.length() > ArchiveFs.MAX_INDEX_BYTES) return null
                return try {
                    IndexFile(f.readBytes(), f.lastModified())
                } catch (e: Exception) {
                    null
                }
            }
            val spec = remoteSpec(idxPath, false) ?: return null
            val tmp = File(context.cacheDir, "restore-index-" + System.nanoTime())
            try {
                val args = ArchiveArgs.restoreBaseArgs(profile, local, isSsh, helperCmd)
                args.add(spec)
                args.add(tmp.absolutePath)
                val code = exec(args)
                if ((code == 0 || code == 23) && tmp.isFile && tmp.length() > 0 &&
                    tmp.length() <= ArchiveFs.MAX_INDEX_BYTES
                ) {
                    return IndexFile(tmp.readBytes(), tmp.lastModified())
                }
                return null
            } finally {
                tmp.delete()
            }
        }

        /**
         * Объект архива на устройстве: локальный файл как есть или копия во временной папке
         * [tmpDir] (её удаляет вызывающий). null — объекта нет.
         * [onProgress] получает, сколько байт объекта уже скачано с сервера (опрос размера
         * временного файла: rsync при обычном выводе о ходе не сообщает).
         */
        fun objectFile(
            archiveDir: String,
            obj: String,
            tmpDir: File,
            /** Ожидаемый размер объекта; нужен, чтобы отличить полный файл от оборванного. */
            expectedBytes: Long = -1,
            onProgress: ((Long) -> Unit)? = null
        ): File? {
            // Имя объекта берётся из индекса и должно быть простым именем файла.
            if (!ArchivePaths.safeObjectName(obj)) return null
            val path = "$archiveDir/$DATA_DIR/$obj"
            if (local) {
                val f = File(path)
                return if (f.isFile) f else null
            }
            val spec = remoteSpec(path, false) ?: return null
            val tmp = File(tmpDir, obj)
            tmp.delete()
            var finished = false
            val watcher = if (onProgress == null) null else Thread {
                var last = -1L
                while (!finished) {
                    val len = tmp.length()
                    if (len != last) {
                        last = len
                        onProgress(len)
                    }
                    try {
                        Thread.sleep(250)
                    } catch (e: InterruptedException) {
                        break
                    }
                }
            }.also {
                it.isDaemon = true
                it.start()
            }
            try {
                val args = ArchiveArgs.restoreBaseArgs(profile, local, isSsh, helperCmd)
                // Без --inplace rsync пишет во временный файл .имя.XXXXXX и переименовывает его
                // только в конце: размер временного файла всё скачивание остаётся нулевым.
                args.add("--inplace")
                args.add(spec)
                args.add(tmp.absolutePath)
                val code = exec(args)
                // При --inplace файл заполняется на месте, поэтому при коде 23 в нём может
                // остаться обрывок: такой файл принимаем, только если размер полный.
                val complete = tmp.isFile && tmp.length() > 0 &&
                    (code == 0 || (code == 23 && tmp.length() == expectedBytes))
                if (complete) return tmp
                tmp.delete()
                return null
            } catch (e: Exception) {
                tmp.delete()
                return null
            } finally {
                finished = true
                watcher?.interrupt()
                watcher?.join(500)
            }
        }

        /**
         * Содержимое папки: (имя, это папка). null — папки нет или нет доступа.
         * На сервере список берётся через `rsync --list-only`.
         */
        fun listEntries(dir: String): List<Pair<String, Boolean>>? {
            if (local) {
                val list = File(dir).listFiles() ?: return null
                return list.map { it.name to it.isDirectory }
            }
            val spec = remoteSpec(dir, true) ?: return null
            val args = ArchiveArgs.restoreBaseArgs(profile, local, isSsh, helperCmd)
            args.add("--list-only")
            args.add(spec)
            val out = ArrayList<Pair<String, Boolean>>()
            val code = try {
                exec(args) { line ->
                    val e = LeaderCache.parseListLine(line)
                    if (e != null) out.add(e.path to e.isDir)
                }
            } catch (e: Exception) {
                return null
            }
            if (code != 0 && out.isEmpty()) return null
            return out
        }

        /**
         * Отправляет расшифрованные файлы из [stageDir] на сервер в папку [destPath]
         * (путь в пространстве профиля, как назначение). Ничего не удаляется; при
         * [skipExisting] уже лежащие на сервере файлы не перезаписываются.
         * Возвращает число переданных файлов.
         */
        fun upload(stageDir: File, destPath: String, skipExisting: Boolean): Int {
            if (local) throw RestoreError(context.getString(R.string.rr_err_no_server))
            val dir = destPath.trim().trimEnd('/')
            if (dir.isEmpty()) throw RestoreError(context.getString(R.string.rr_err_no_server_dir))
            val destSpec = remoteSpec("$dir/", true)
                ?: throw RestoreError(context.getString(R.string.rs_err_path_outside, dir))
            val args = ArrayList<String>()
            // Опции профиля здесь не берём: среди них может быть --delete, а затирать
            // на сервере при восстановлении нельзя.
            args.add("-8")
            args.add("-r")
            args.add("-t")
            if (skipExisting) args.add("--ignore-existing")
            if (isSsh) {
                args.add("-e")
                args.add(helperCmd ?: "")
                val rp = profile.sshRsyncPath.trim()
                if (rp.isNotEmpty() && rp != "rsync") args.add("--rsync-path=$rp")
            } else {
                args.add("--port=${profile.port}")
            }
            args.add("--stats")
            args.add(stageDir.absolutePath + "/")
            args.add(destSpec)
            var sent = 0
            val filesRe = Regex("^Number of (?:regular )?files transferred:\\s+([\\d.,]+)")
            val code = exec(args) { line ->
                val m = filesRe.find(line.trim())
                if (m != null) {
                    sent = m.groupValues[1].replace(",", "").replace(".", "").toIntOrNull() ?: sent
                }
            }
            if (code != 0) throw RestoreError(context.getString(R.string.rr_err_rsync_code, code))
            return sent
        }

        /** Прерывает текущую команду rsync (кнопка «Остановить»). */
        fun cancel() {
            cancelled = true
            try {
                current?.destroy()
            } catch (ignored: Exception) {
                // Остановка процесса: он мог уже завершиться.
            }
        }

        /** Снимает отметку остановки: следующий запуск на этой же сессии идёт до конца. */
        fun resetCancel() {
            cancelled = false
        }

        override fun close() {
            val tr = transport
            transport = null
            if (tr != null) {
                RsyncRunner.transports.remove(profile.id, tr)
                Io.close { tr.close() }
            }
            org.rxsync.crypto.KeystoreSecret.wipe(daemonPass)
        }
    }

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
    fun restore(
        context: Context,
        src: Session,
        archiveDir: String,
        manifest: ArchiveManifest,
        dataKey: ByteArray,
        destLocal: Boolean,
        destDir: File?,
        destPath: String?,
        up: Session?,
        skipExisting: Boolean,
        listener: Listener?,
        log: (String) -> Unit
    ): Result {
        val remote = !destLocal
        var root: File? = null
        var stageDir: File? = null
        if (remote) {
            if (destPath.isNullOrBlank()) throw RestoreError(context.getString(R.string.rr_err_no_server_dir))
            if (up == null) throw RestoreError(context.getString(R.string.rr_err_no_upload_access))
            stageDir = File(context.cacheDir, "restore-up")
            stageDir.deleteRecursively()
            if (!stageDir.mkdirs() && !stageDir.isDirectory) {
                throw RestoreError(context.getString(R.string.restore_err_tmp_dir))
            }
        } else {
            val dir = destDir ?: throw RestoreError(context.getString(R.string.rr_err_no_local_dir))
            dir.mkdirs()
            if (!dir.isDirectory) throw RestoreError(context.getString(R.string.rr_err_mkdir, dir.absolutePath))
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
                throw RestoreError(context.getString(R.string.rr_err_space_detail, what, org.rxsync.ui.Fmt.bytes(context, required), org.rxsync.ui.Fmt.bytes(context, usable)))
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
                listener?.onProgress(Progress(pct, text, name, download, decrypt))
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
                listener?.onProgress(Progress(100, context.getString(R.string.rr_uploading), "", -1, -1))
                log(context.getString(R.string.rr_log_upload, destPath))
                sent = up!!.upload(stageDir!!, destPath ?: "", skipExisting)
                log(context.getString(R.string.rr_log_upload_count, sent))
            }
            listener?.onProgress(Progress(100, "", "", -1, -1))
            return Result(restored, skipped, missing, failed, doneBytes, stopped, sent)
        } finally {
            tmpDir.deleteRecursively()
            if (stageDir != null) ArchiveFs.wipeTree(stageDir)
        }
    }

}
