package org.rxsync.sync

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshConfig
import org.rxsync.net.Ssh
import org.rxsync.ui.Tr
import org.rxsync.util.Io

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
    /** Предел размера индекса: свой индекс — единицы килобайт; больше — ошибка, а не падение. */
    private const val MAX_INDEX_BYTES = 64L * 1024 * 1024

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

    private fun baseName(path: String): String =
        path.trim().trimEnd('/').substringAfterLast('/').trim()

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
            val n = baseName(s)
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
                    if (prompt == null) throw RestoreError("SSH недоступен")
                    if (helper == null) throw RestoreError("Не найден helper rxssh")
                    try {
                        val tr = SshTransport(context, profile, prompt, log)
                        tr.start()
                        transport = tr
                        RsyncRunner.transports[profile.id] = tr
                        helperCmd = tr.helperCommand(helper)
                    } catch (e: Exception) {
                        throw RestoreError("Ошибка SSH: " + Ssh.trimMsg(e.message ?: "не удалось подключиться"))
                    }
                } else if (profile.rsyncAuth != RsyncAuth.ANONYMOUS) {
                    daemonPass = Secrets.rsyncPassword(context, profile.id)
                }
            }
        }

        private fun remoteSpec(canonical: String, trailing: Boolean): String? =
            if (isSsh) RsyncRunner.remoteSpec(profile, SshConfig.rsync(profile).root, canonical, trailing)
            else RsyncRunner.hostPrefix(profile) + RsyncRunner.modulePath(canonical) + if (trailing) "/" else ""

        private fun exec(args: List<String>, onLine: ((String) -> Unit)? = null): Int {
            val bin = rsyncBin ?: throw RestoreError("Не найден исполняемый файл rsync")
            val full = ArrayList<String>()
            full.add(bin.absolutePath)
            full.addAll(args)
            val hc = helperCmd
            log(Tr.t("Команда: ") + full.joinToString(" ").let {
                if (isSsh && hc != null) it.replace(hc, "<helper>") else it
            })
            val p = RsyncProcess.start(
                full,
                context.filesDir,
                if (daemonPass.isNotEmpty()) String(daemonPass) else null
            )
            current = p
            try {
                BufferedReader(InputStreamReader(p.inputStream)).use { r ->
                    while (true) {
                        val line = try {
                            r.readLine()
                        } catch (e: java.io.IOException) {
                            if (cancelled) null else throw e
                        } ?: break
                        log(line)
                        onLine?.invoke(line)
                    }
                }
                return p.waitFor()
            } catch (e: InterruptedException) {
                p.destroy()
                return -1
            } finally {
                if (current === p) current = null
            }
        }

        /** Опции rsync для чтения архива: без удаления, пробного запуска и проверки по контрольной сумме. */
        private fun baseArgs(): ArrayList<String> {
            val args = ArrayList<String>()
            args.add("-8")
            val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
            for (o in opts) {
                val t = o.trim()
                if (t.isEmpty() || t == "-8" || t == "-n" || t == "--delete" || t == "-c" ||
                    t == "--stats" || t.startsWith("--info=")
                ) continue
                args.add(t)
            }
            if (args.none { it == "-t" || it == "-a" || it == "--times" }) args.add("-t")
            if (!local) {
                if (isSsh) {
                    args.add("-e")
                    args.add(helperCmd ?: "")
                    val rp = profile.sshRsyncPath.trim()
                    if (rp.isNotEmpty() && rp != "rsync") args.add("--rsync-path=$rp")
                } else {
                    args.add("--port=${profile.port}")
                }
            }
            return args
        }

        /** Индекс архива: локальный файл как есть или скачанный с сервера. null — индекса нет. */
        fun readIndex(archiveDir: String): IndexFile? {
            val idxPath = "$archiveDir/$INDEX_NAME"
            if (local) {
                val f = File(idxPath)
                if (!f.isFile || f.length() > MAX_INDEX_BYTES) return null
                return try {
                    IndexFile(f.readBytes(), f.lastModified())
                } catch (e: Exception) {
                    null
                }
            }
            val spec = remoteSpec(idxPath, false) ?: return null
            val tmp = File(context.cacheDir, "restore-index-" + System.nanoTime())
            try {
                val args = baseArgs()
                args.add(spec)
                args.add(tmp.absolutePath)
                val code = exec(args)
                if ((code == 0 || code == 23) && tmp.isFile && tmp.length() > 0 &&
                    tmp.length() <= MAX_INDEX_BYTES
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
                val args = baseArgs()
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
            val args = baseArgs()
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
            if (local) throw RestoreError("Профиль без сервера: отправка невозможна")
            val dir = destPath.trim().trimEnd('/')
            if (dir.isEmpty()) throw RestoreError("Не выбрана папка на сервере")
            val destSpec = remoteSpec("$dir/", true)
                ?: throw RestoreError("Путь вне корня rsync-пользователя: $dir")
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
            if (code != 0) throw RestoreError("rsync завершился с кодом $code")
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
            if (destPath.isNullOrBlank()) throw RestoreError("Не выбрана папка на сервере")
            if (up == null) throw RestoreError("Нет доступа к серверу для отправки")
            stageDir = File(context.cacheDir, "restore-up")
            stageDir.deleteRecursively()
            if (!stageDir.mkdirs() && !stageDir.isDirectory) {
                throw RestoreError("Не удалось создать временную папку")
            }
        } else {
            val dir = destDir ?: throw RestoreError("Не выбрана папка на устройстве")
            dir.mkdirs()
            if (!dir.isDirectory) throw RestoreError("Не удалось создать папку: ${dir.absolutePath}")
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
                    log("Пропущен недопустимый путь из индекса: ${e.path}")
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
            if (badPath > 0) log("Путей вне папки назначения: $badPath (пропущены).")

            val needBytes = pending.sumOf { it.size }
            val spaceDir = if (remote) stageDir!! else destDir!!
            val usable = try {
                spaceDir.usableSpace
            } catch (e: Exception) {
                Long.MAX_VALUE
            }
            if (usable in 1 until needBytes) {
                val what = if (remote) "Недостаточно места на устройстве для расшифровки" else "Недостаточно места"
                throw RestoreError("$what: нужно ~${org.rxsync.ui.Fmt.bytes(needBytes)}, свободно ${org.rxsync.ui.Fmt.bytes(usable)}")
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
                val fileText = "Файл ${i + 1} из $total"
                download = if (src.local) -1 else 0
                decrypt = 0
                report(doneBytes, fileText)
                val out = File(if (remote) stageDir!! else destDir!!, e.path)
                if (root != null && !ArchivePaths.insideRoot(out, root)) {
                    log("Пропущен путь вне папки назначения: ${e.path}")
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
                    log("Ошибка получения объекта ${e.obj}: ${ex.message ?: ex.javaClass.simpleName}")
                    null
                }
                if (obj == null) {
                    missing++
                    log("Нет объекта для файла ${e.path}")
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
                    log(if (remote) "Расшифрован: ${e.path}" else "Восстановлен: ${e.path}")
                } catch (ex: Exception) {
                    failed++
                    log("Не удалось расшифровать ${e.path}: ${ex.message ?: ex.javaClass.simpleName}")
                } finally {
                    if (!src.local) obj.delete()
                }
            }

            var sent = 0
            if (remote && !stopped && restored > 0) {
                // Отправка идёт по файлам целиком, поэтапных полосок для неё нет.
                listener?.onProgress(Progress(100, "Отправка на сервер…", "", -1, -1))
                log("=== Отправка на сервер: $destPath ===")
                sent = up!!.upload(stageDir!!, destPath ?: "", skipExisting)
                log("Передано на сервер файлов: $sent")
            }
            listener?.onProgress(Progress(100, "", "", -1, -1))
            return Result(restored, skipped, missing, failed, doneBytes, stopped, sent)
        } finally {
            tmpDir.deleteRecursively()
            if (stageDir != null) wipeTree(stageDir)
        }
    }

    /** Затирает (best-effort) и удаляет расшифрованные файлы временной папки. */
    private fun wipeTree(dir: File) {
        try {
            val list = dir.listFiles() ?: return
            for (f in list) {
                if (f.isDirectory) {
                    wipeTree(f)
                } else {
                    try {
                        java.io.RandomAccessFile(f, "rw").use { raf ->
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
