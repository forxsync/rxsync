package org.rxsync.sync

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Protocol
import org.rxsync.data.Secrets
import org.rxsync.data.SshConfig
import org.rxsync.net.Ssh
import org.rxsync.ui.Fmt
import org.rxsync.ui.Lang
import org.rxsync.app.R
import org.rxsync.ui.Str

/**
 * Зашифрованная синхронизация (транзитное шифрование).
 *
 * Каждая папка-источник шифруется в свою папку рядом с её папкой в назначении:
 * обычная синхронизация кладёт источник «Internet» в «<назначение>/Internet», а шифрованная —
 * в «<назначение>/Internet-Encrypted» (объекты со случайными именами в data/ и зашифрованный
 * индекс .rxsync-index). Поэтому обычная синхронизация с --delete архив не трогает: он лежит
 * не внутри её папки-приёмника. Незашифрованные данные читаются на устройстве, открытый текст
 * на диск не пишется. Неизменённые файлы (размер и время совпали с индексом) не перешифровываются.
 * Новый индекс попадает на назначение раньше, чем удаляются устаревшие объекты.
 */
object EncryptRunner {

    /** Архив источника «Имя» лежит рядом с его папкой: «<назначение>/Имя-Encrypted». */
    private const val ARCHIVE_SUFFIX = "-Encrypted"
    /** Папка объектов внутри архива. */
    private const val DATA_DIR = "data"
    /** Версия раскладки архива в рабочей папке; при смене старая рабочая копия удаляется. */
    private const val LAYOUT_VERSION = "2"
    private const val SAFE_AGE_MS = 60L * 60 * 1000
    /**
     * Памятка в корне архива: как расшифровать, если приложения под рукой нет.
     * Имя файла — на языке приложения (сейчас русский).
     */
    const val NOTE_NAME = "КАК-РАСШИФРОВАТЬ-ENCRYPTED.txt"

    /** Имя файла-памятки в корне архива — на языке приложения в момент создания архива. */
    fun noteName(context: Context): String = when (Lang.active(context)) {
        Lang.EN -> "HOW-TO-DECRYPT-ENCRYPTED.txt"
        Lang.ZH -> "如何解密-ENCRYPTED.txt"
        else -> NOTE_NAME
    }
    private const val NOTE_VERSION = "1"

    fun run(
        context: Context,
        profile: Profile,
        listener: RsyncRunner.Listener?,
        prompt: Ssh.HostKeyPrompt?
    ): SyncOutcome {
        val key = Secrets.encKey(context, profile.id)
        val password = Secrets.encPassword(context, profile.id)
        try {
            if (key.size != 32 || password.isEmpty()) {
                return SyncOutcome(false, context.getString(R.string.enc_err_no_enc_pass))
            }
            return runInner(context, profile, listener, prompt, key, password)
        } finally {
            TransitCrypto.wipe(key)
            KeystoreSecret.wipe(password)
        }
    }

    /** Рабочая папка профиля (stage по источникам). */
    fun workDir(context: Context, profileId: String): File =
        File(context.applicationContext.filesDir, "enc/$profileId")

    /** Есть ли на устройстве рабочий индекс архива хотя бы одного источника. */
    fun hasLocalIndex(context: Context, profileId: String): Boolean {
        val stage = File(workDir(context, profileId), "stage")
        val dirs = stage.listFiles() ?: return false
        return dirs.any { File(it, ".rxsync-index").exists() }
    }

    /**
     * Сколько записей в рабочем индексе архива на устройстве (0 — индекса нет или он пуст).
     * Нужно ведущему: если архив ведомого пуст, кэш списка файлов не годится — качать всё заново.
     */
    fun localIndexEntries(context: Context, profileId: String): Int {
        val key = Secrets.encKey(context, profileId)
        if (key.size != 32) return 0
        try {
            val stage = File(workDir(context, profileId), "stage")
            val dirs = stage.listFiles() ?: return 0
            var n = 0
            for (d in dirs) {
                val f = File(d, ".rxsync-index")
                if (!f.exists()) continue
                val m = ArchiveFs.readIndex(f, key) ?: continue
                n += m.entries.size
            }
            return n
        } catch (e: Exception) {
            return 0
        } finally {
            TransitCrypto.wipe(key)
        }
    }

    /**
     * Файлы из архива на устройстве: путь «папка/путь», размер и время изменения
     * в секундах — как в кэше списка файлов ведущего ([LeaderCache]). Нужно, чтобы после
     * обновления или смены путей ведущий не качал заново то, что уже лежит в архиве.
     *
     * В индексе путь записан от папки-источника шифрованного профиля («имя источника/…»),
     * а кэш ведущего считает пути от его назначения («папка источника на сервере/…»),
     * поэтому имя папки-источника отрезается: источник связанного профиля — это и есть
     * назначение ведущего.
     */
    fun archivedEntries(context: Context, profileId: String): Map<String, LeaderCache.Item> {
        val key = Secrets.encKey(context, profileId)
        if (key.size != 32) return emptyMap()
        try {
            val stage = File(workDir(context, profileId), "stage")
            val dirs = stage.listFiles() ?: return emptyMap()
            val out = HashMap<String, LeaderCache.Item>()
            for (d in dirs) {
                val f = File(d, ".rxsync-index")
                if (!f.exists()) continue
                val m = ArchiveFs.readIndex(f, key) ?: continue
                val prefix = d.name + "/"
                for (e in m.entries) {
                    val rel = if (e.path.startsWith(prefix)) e.path.substring(prefix.length) else e.path
                    out[rel] = LeaderCache.Item(e.size, e.mtime / 1000)
                }
            }
            return out
        } catch (e: Exception) {
            return emptyMap()
        } finally {
            TransitCrypto.wipe(key)
        }
    }

    private fun runInner(
        context: Context,
        profile: Profile,
        listener: RsyncRunner.Listener?,
        prompt: Ssh.HostKeyPrompt?,
        key: ByteArray,
        password: CharArray
    ): SyncOutcome {
        val rsync = Binaries.rsync(context) ?: return SyncOutcome(false, context.getString(R.string.rs_err_no_binary))
        // Признак остановки от прошлого запуска снимаем до подготовки (подключение SSH и т. п.).
        RsyncRunner.stoppedIds.remove(profile.id)
        val toServer = profile.direction == Direction.TO_SERVER
        val isSsh = toServer && profile.protocol == Protocol.SSH
        val sources = Links.sources(profile).map { File(it.trimEnd('/')) }
        val work = workDir(context, profile.id)
        // Памятка о расшифровке — на языке приложения; у архива, созданного раньше, имя может быть прежним.
        val noteFileName = noteName(context)
        // Раскладка архива менялась (0.8.19: «Имя-Encrypted» вместо «Имя/Encrypted», data вместо o):
        // старую рабочую копию выбрасываем, архив на назначении соберётся заново.
        val layoutFile = File(work, "layout")
        if (work.exists() && layoutFile.readTextOrNull() != LAYOUT_VERSION) {
            File(work, "stage").deleteRecursively()
            File(work, "mk").deleteRecursively()
        }
        val stageBase = File(work, "stage").also { it.mkdirs() }
        val tmpDir = File(work, "tmp").also { it.mkdirs() }
        try {
            layoutFile.writeText(LAYOUT_VERSION)
        } catch (e: Exception) {
            Diag.warn("EncryptRunner", e)
        }

        // Журнал пишется по ходу работы, как у обычного запуска.
        val logFile = RsyncRunner.logFile(context, profile.id)
        val logWriter: Writer? = try {
            BufferedWriter(OutputStreamWriter(FileOutputStream(logFile, false), "UTF-8"))
        } catch (e: Exception) {
            null
        }
        fun writeLog(line: String) {
            if (line.isBlank()) return
            try {
                logWriter?.write(line)
                logWriter?.write("\n")
                logWriter?.flush()
            } catch (e: Exception) {
                Diag.warn("EncryptRunner", e)
            }
        }
        var logClosed = false
        fun finishLog(error: String?) {
            if (logClosed) return
            logClosed = true
            try {
                writeLog(if (error == null) context.getString(R.string.rs_done_ok) else error)
                logWriter?.close()
            } catch (e: Exception) {
                Diag.warn("EncryptRunner", e)
            }
        }

        var plainRemoved = 0

        // SSH-транспорт — один на запуск, как в обычной синхронизации.
        var transport: SshTransport? = null
        var helperCmd: String? = null
        val sshRoot = if (isSsh) SshConfig.rsync(profile).root else "/"
        if (isSsh) {
            if (prompt == null) {
                finishLog(context.getString(R.string.rs_log_ssh_no))
                return SyncOutcome(false, context.getString(R.string.ssh_err))
            }
            val helper = Binaries.sshHelper(context)
            if (helper == null) {
                finishLog(context.getString(R.string.rs_log_helper_fail))
                return SyncOutcome(false, context.getString(R.string.rs_err_no_helper))
            }
            try {
                val tr = SshTransport(context, profile, prompt, ::writeLog)
                tr.start()
                transport = tr
                RsyncRunner.transports[profile.id] = tr
                helperCmd = tr.helperCommand(helper)
            } catch (e: Exception) {
                val msg = Ssh.trimMsg(e.message ?: context.getString(R.string.ssh_err))
                writeLog(context.getString(R.string.enc_log_ssh, msg))
                finishLog(context.getString(R.string.rs_log_error, "$msg."))
                return SyncOutcome(false, context.getString(R.string.rs_err_ssh, msg))
            }
        }
        fun closeTransport() {
            val tr = transport
            transport = null
            if (tr != null) {
                RsyncRunner.transports.remove(profile.id, tr)
                tr.close()
            }
        }

        // Пароль rsync-демона — только дочернему процессу через окружение.
        val daemonPass: CharArray =
            if (toServer && !isSsh) Secrets.rsyncPassword(context, profile.id) else CharArray(0)

        fun remoteSpec(canonical: String, trailing: Boolean): String? {
            return if (isSsh) {
                RsyncRunner.remoteSpec(profile, sshRoot, canonical, trailing)
            } else {
                RsyncArgs.hostPrefix(profile) + RsyncArgs.modulePath(canonical) +
                    if (trailing) "/" else ""
            }
        }

        /**
         * Запуск rsync с чтением вывода; возвращает код. onLine — для разбора прогресса.
         * silent = true — вывод не пишется в журнал (например, пробное чтение индекса).
         */
        fun execRsync(args: List<String>, silent: Boolean = false, onLine: ((String) -> Unit)? = null): Int {
            val full = ArrayList<String>()
            full.add(rsync.absolutePath)
            full.addAll(args)
            writeLog(context.getString(R.string.rs_log_command, full.joinToString(" ").let {
                if (isSsh && helperCmd != null) it.replace(helperCmd!!, "<helper>") else it
            }))
            val process = RsyncProcess.start(
                full,
                context.filesDir,
                if (daemonPass.isNotEmpty()) String(daemonPass) else null
            )
            RsyncRunner.running[profile.id] = process
            try {
                RsyncProcess.readLines(process, { RsyncRunner.stoppedIds.contains(profile.id) }) { line ->
                    onLine?.invoke(line)
                    if (!silent && (onLine == null || ArchiveArgs.parseProgress(line) == null)) writeLog(line)
                }
                return process.waitFor()
            } catch (e: InterruptedException) {
                process.destroy()
                return -1
            } finally {
                RsyncRunner.running.remove(profile.id, process)
            }
        }

        fun wasStopped(): Boolean = RsyncRunner.stoppedIds.contains(profile.id)

        /** Записывает ведущему пары число удалённых незашифрованных файлов (для плашки на карточке). */
        fun updateLeaderPlainDeleted(count: Int) {
            val leaderId = profile.linkLeaderId
            if (leaderId.isEmpty()) return
            ProfileStore.update(leaderId) { leader ->
                if (leader.plainDeleted != count) leader.plainDeleted = count
            }
        }

        fun fail(message: String): SyncOutcome {
            val warn = profile.deletePlain && ArchiveFs.hasPlain(sources)
            updateLeaderPlainDeleted(0)
            closeTransport()
            KeystoreSecret.wipe(daemonPass)
            finishLog(message)
            return SyncOutcome(false, message, plainWarn = warn)
        }

        fun succeed(files: Int, deleted: Int, bytes: Long, stopped: Boolean = false): SyncOutcome {
            val warn = profile.deletePlain && ArchiveFs.hasPlain(sources)
            // Ведущему пары — сколько незашифрованных файлов удалено на устройстве (для плашки).
            updateLeaderPlainDeleted(if (profile.deletePlain && !stopped) plainRemoved else 0)
            closeTransport()
            KeystoreSecret.wipe(daemonPass)
            if (stopped) finishLog(context.getString(R.string.rs_stopped))
            else {
                val message = when {
                    files == 0 && deleted == 0 -> context.getString(R.string.rs_no_changes)
                    files == 0 -> Fmt.deletedLower(context, deleted)
                    deleted > 0 -> Fmt.encrypted(context, files).replaceFirstChar { it.lowercase() } +
                        " · " + Fmt.deletedLower(context, deleted)
                    else -> Fmt.encrypted(context, files)
                }
                finishLog(null)
                return SyncOutcome(
                    true, message, files = files, deleted = deleted, bytes = bytes, plainWarn = warn
                )
            }
            return SyncOutcome(false, context.getString(R.string.card_plate_stopped), stopped = true, plainWarn = warn)
        }

        var totalFiles = 0
        var totalDeleted = 0
        var totalBytes = 0L
        val taskId = profile.id
        // «Остановить» нажали, пока шла подготовка: rsync ещё не запускался.
        if (RsyncRunner.stoppedIds.remove(taskId)) {
            return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
        }
        // Пароль шифрования менялся после прошлой доставки индекса — пересобрать индекс.
        val pwdChanged = Secrets.encPasswordChanged(context, profile.id)
        // Файлы, пропавшие с сервера-источника по данным ведущего пары (удалены пользователем).
        // Список снимается только после успешного прохода целиком.
        val goneFromServer: Set<String> =
            if (profile.deletePlain && profile.linkLeaderId.isNotEmpty())
                LeaderCache.pendingGone(context, profile.linkLeaderId)
            else emptySet()
        try {
            for (src in sources) {
                if (wasStopped()) return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
                if (!src.isDirectory) {
                    writeLog(context.getString(R.string.enc_log_no_source, src.absolutePath))
                    continue
                }
                val srcName = src.name
                val stageDir = File(stageBase, srcName)
                val objectsDir = File(stageDir, DATA_DIR)
                objectsDir.mkdirs()
                val indexFile = File(stageDir, ".rxsync-index")
                val archiveRel = srcName + ARCHIVE_SUFFIX
                val archiveCanonical = profile.destination.trimEnd('/') + "/" + archiveRel

                // 0. Папка <назначение>/<имя источника>-Encrypted/data на сервере: rsync-демон не
                // создаёт вложенные папки, поэтому один раз переносим туда пустую структуру.
                if (toServer) {
                    val destSpec = remoteSpec(profile.destination.trimEnd('/') + "/", true)
                    if (destSpec == null) return fail(context.getString(R.string.enc_err_outside_root))
                    val mk = File(work, "mk")
                    mk.deleteRecursively()
                    File(mk, "$archiveRel/$DATA_DIR").mkdirs()
                    writeLog(context.getString(R.string.enc_log_prepare, archiveRel))
                    val mkArgs = ArchiveArgs.encryptBaseArgs(profile, isSsh, helperCmd, false)
                    mkArgs.add(File(mk, archiveRel).absolutePath)
                    mkArgs.add(destSpec)
                    val mkCode = execRsync(mkArgs)
                    if (wasStopped()) return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
                    if (mkCode != 0) {
                        writeLog(context.getString(R.string.enc_log_prepare_warn, archiveRel, mkCode))
                    }
                }

                // 1. Прежний индекс: из рабочей папки (для сверки «что шифровать») и с назначения
                // (чтобы понять, что архив на назначении пропал и его надо собрать заново).
                var stageComplete = false
                var localManifest: ArchiveManifest? = null
                if (indexFile.exists()) {
                    localManifest = ArchiveFs.readIndex(indexFile, key)
                    if (localManifest != null) stageComplete = true
                    else writeLog(context.getString(R.string.enc_log_index_fail))
                }
                var remoteManifest: ArchiveManifest? = null
                if (toServer) {
                    val idxSpec = remoteSpec(archiveCanonical + "/.rxsync-index", false)
                    val tmpIdx = File(tmpDir, "remote-index")
                    tmpIdx.delete()
                    if (idxSpec != null) {
                        val args = ArchiveArgs.encryptBaseArgs(profile, isSsh, helperCmd, false)
                        args.add(idxSpec)
                        args.add(tmpIdx.absolutePath)
                        writeLog(context.getString(R.string.enc_log_get_index))
                        val code = execRsync(args, silent = true)
                        if (code == 0 && tmpIdx.exists()) {
                            val m = ArchiveFs.readIndex(tmpIdx, key)
                            if (m != null) {
                                remoteManifest = m
                                writeLog(context.resources.getQuantityString(R.plurals.enc_log_index_got, m.entries.size, m.entries.size))
                            } else {
                                writeLog(context.getString(R.string.enc_log_index_bad_key))
                            }
                        } else {
                            writeLog(context.getString(R.string.enc_log_no_index))
                        }
                        tmpIdx.delete()
                    }
                } else {
                    val destIndex = File(File(profile.destination, archiveRel), ".rxsync-index")
                    if (destIndex.exists()) remoteManifest = ArchiveFs.readIndex(destIndex, key)
                    if (remoteManifest == null) writeLog(context.getString(R.string.enc_log_no_index))
                }
                val oldManifest = localManifest ?: remoteManifest
                val old = oldManifest ?: ArchiveManifest.empty()
                val oldMap = old.byPath()

                // 2. Обход источника: что изменилось относительно манифеста (размер и время).
                val plan = ArrayList<ArchiveFs.PlanItem>()
                ArchiveFs.walkFiles(src, srcName, plan, oldMap)
                val changed = plan.filter { it.needsWork }
                val newPaths = plan.map { it.path }.toHashSet()
                // При «Удалять незашифрованные данные» источник после успешного запуска пуст:
                // в нём лежит только то, что ведущий скачал заново с прошлого раза, а не весь
                // набор файлов. Поэтому прежние записи индекса, которых сейчас нет в источнике,
                // остаются в архиве: открытую копию удалили мы сами, а не пользователь.
                // Исключение — файлы, которые пропали с сервера-источника (ведущий пары видит
                // это по своей прошлой сверке списка сервера и передаёт сигнал): их удалил
                // пользователь, и из архива они убираются.
                val keepMissing = profile.deletePlain
                // Объект есть в рабочей папке или в архиве на назначении.
                fun objOnDest(name: String): Boolean =
                    remoteManifest?.entries?.any { it.obj == name } == true
                fun objExists(name: String): Boolean = File(objectsDir, name).exists() || objOnDest(name)
                // Ключ записи архива так, как его считает кэш ведущего: без имени папки-источника
                // (источник связанного — это назначение ведущего, «папка на сервере/путь»).
                val entryPrefix = srcName + "/"
                val goneOldAll = old.entries.filter { !newPaths.contains(it.path) }
                val goneByUser = if (keepMissing) goneOldAll.filter { ArchiveArgs.cacheKey(it.path, entryPrefix) in goneFromServer } else emptyList()
                val goneKept = if (keepMissing) goneOldAll.filter { ArchiveArgs.cacheKey(it.path, entryPrefix) !in goneFromServer } else goneOldAll
                // Записи, которые должны остаться в архиве, но их объекта нет ни на устройстве,
                // ни на назначении (например, назначение поменяли и архив там пуст), оставлять
                // нельзя — иначе индекс обещал бы файлы, которых нет.
                val goneOld = if (keepMissing) goneKept.filter { objExists(it.obj) } else goneKept
                if (keepMissing && goneOld.size < goneKept.size) {
                    val goneMissing = goneKept.size - goneOld.size
                    writeLog(context.resources.getQuantityString(R.plurals.enc_log_no_objects, goneMissing, goneMissing))
                }
                val deletedPaths = if (keepMissing) goneByUser else goneOld
                if (keepMissing && goneOld.isNotEmpty()) {
                    writeLog(
                        context.resources.getQuantityString(R.plurals.enc_log_gone_kept, goneOld.size, srcName, goneOld.size)
                    )
                }
                if (goneByUser.isNotEmpty()) {
                    writeLog(
                        context.resources.getQuantityString(R.plurals.enc_log_gone_user, goneByUser.size, srcName, goneByUser.size)
                    )
                }
                writeLog(context.resources.getQuantityString(R.plurals.enc_log_plan, plan.size, srcName, plan.size, changed.size))

                // 3. Место на устройстве для новых объектов.
                val needBytes = changed.sumOf { it.size }
                val usable = try {
                    org.rxsync.util.Storage.freeBytes(work)
                } catch (e: Exception) {
                    Long.MAX_VALUE
                }
                if (usable in 1 until needBytes * 2) {
                    writeLog(context.getString(R.string.enc_log_no_space, Fmt.bytes(context, needBytes * 2), Fmt.bytes(context, usable)))
                    return fail(context.getString(R.string.enc_err_no_space))
                }

                // 4. Шифрование изменившихся файлов в объекты stage/<имя источника>/data.
                val reusableBySha = HashMap<String, String>()
                for (e in old.entries) if (e.sha256.isNotEmpty()) reusableBySha[e.sha256] = e.obj
                var processed = 0L
                val newEntries = ArrayList<ArchiveManifest.Entry>(plan.size)
                var newObjects = 0
                var reused = 0
                for (item in plan) {
                    if (wasStopped()) return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
                    if (!item.needsWork) {
                        val o = item.old!!
                        // Объект мог пропасть: архив на новом назначении ещё пуст, а рабочую
                        // папку чистили. Тогда файл шифруем заново из источника.
                        if (objExists(o.obj)) {
                            newEntries.add(ArchiveManifest.Entry(item.path, item.size, item.mtime, o.sha256, o.obj))
                            continue
                        }
                        writeLog(context.getString(R.string.enc_log_obj_missing, item.path))
                    }
                    val sha = ArchiveFs.sha256(item.file)
                    val candidate = reusableBySha[sha]
                    var objName: String? = null
                    if (candidate != null) {
                        val inStage = File(objectsDir, candidate).exists()
                        val onServer = toServer && objOnDest(candidate)
                        val inLocalArchive = !toServer && old.entries.any { it.obj == candidate } &&
                            File(File(File(profile.destination, archiveRel), DATA_DIR), candidate).exists()
                        if (inStage || onServer || inLocalArchive) {
                            objName = candidate
                            reused++
                        }
                    }
                    if (objName == null) {
                        val objId = TransitCrypto.hex(TransitCrypto.randomBytes(16))
                        val fileId = TransitCrypto.randomBytes(16)
                        val dst = File(objectsDir, objId)
                        val base = processed
                        TransitCrypto.encryptFile(item.file, dst, key, fileId) { done ->
                            val total = if (needBytes <= 0) 1 else needBytes
                            val pct = (30 + ((base + done) * 60 / total)).toInt().coerceIn(0, 90)
                            listener?.onProgress(pct, "", "", base + done)
                        }
                        TransitCrypto.wipe(fileId)
                        objName = objId
                        newObjects++
                        reusableBySha[sha] = objId
                    }
                    processed += item.size
                    newEntries.add(ArchiveManifest.Entry(item.path, item.size, item.mtime, sha, objName))
                }
                if (keepMissing) {
                    for (e in goneOld) {
                        newEntries.add(ArchiveManifest.Entry(e.path, e.size, e.mtime, e.sha256, e.obj))
                    }
                }
                val newManifest = ArchiveManifest(newEntries.sortedBy { it.path })
                // Уборка на назначении (--delete) — только если в рабочей папке лежат все
                // объекты нового набора: иначе она снесла бы на сервере то, чего нет локально.
                val stageHasAll = stageComplete && newEntries.all { File(objectsDir, it.obj).exists() }
                // Пароль шифрования менялся: индекс (обёртка ключа данных паролем) надо
                // пересобрать и доставить заново, даже если ни один файл не изменился.
                val indexForced = pwdChanged
                val indexChanged = indexForced || localManifest == null || oldManifest == null ||
                    old != newManifest || !indexFile.exists()
                // Архив на назначении уже ровно такой же — ничего не отправляем.
                val archiveOnDest = remoteManifest != null && remoteManifest == newManifest && !indexForced
                writeLog(context.getString(R.string.enc_log_objects, newObjects, reused))
                if (archiveOnDest) writeLog(context.getString(R.string.enc_log_archive_same))

                // 5. Уборка рабочей папки объектов: там должны остаться только нужные объекты.
                val referenced = newEntries.map { it.obj }.toHashSet()
                for (f in objectsDir.listFiles() ?: emptyArray()) {
                    if (!referenced.contains(f.name)) f.delete()
                }

                // 6. Памятка «как расшифровать» в корне архива (в индекс не входит).
                val noteFile = File(stageDir, noteFileName)
                try {
                    noteFile.writeText(ArchiveNote.text(archiveRel, Lang.active(context)))
                } catch (e: Exception) {
                    Diag.warn("EncryptRunner", e)
                }
                val noteMarker = File(work, "note_" + srcName)
                val noteStamp = "$NOTE_VERSION:${Lang.active(context)}:$archiveRel"
                val noteDelivered = noteMarker.readTextOrNull() == noteStamp
                val needNote = !archiveOnDest || !noteDelivered

                // 6.1 Новый манифест в рабочую папку.
                if (indexChanged) {
                    val sealed = TransitCrypto.sealIndex(newManifest.toJson(), key, password)
                    val part = File(stageDir, ".rxsync-index.part")
                    FileOutputStream(part).use { out ->
                        out.write(sealed)
                        out.fd.sync()
                    }
                    if (!part.renameTo(indexFile)) {
                        indexFile.delete()
                        if (!part.renameTo(indexFile)) throw Exception(context.getString(R.string.enc_err_write_index))
                    }
                }

                var deletedCount = 0
                // 7. Доставка в <назначение>/<имя источника>-Encrypted.
                if (archiveOnDest) {
                    // Уже на месте. Исключение — памятка о расшифровке: её могли ещё не
                    // доставить (архив создан старой версией), тогда отправляем только её.
                    if (needNote && noteFile.exists()) {
                        if (!toServer) {
                            try {
                                ArchiveFs.copyAtomic(noteFile, File(File(profile.destination, archiveRel), noteFileName))
                            } catch (e: Exception) {
                                Diag.warn("EncryptRunner", e)
                            }
                        } else {
                            val noteSpec = remoteSpec(archiveCanonical + "/" + noteFileName, false)
                            if (noteSpec != null) {
                                val noteArgs = ArchiveArgs.encryptBaseArgs(profile, isSsh, helperCmd, false)
                                noteArgs.add(noteFile.absolutePath)
                                noteArgs.add(noteSpec)
                                val codeNote = execRsync(noteArgs, silent = true)
                                if (codeNote != 0) {
                                    writeLog(context.getString(R.string.enc_log_note_warn, codeNote))
                                }
                            }
                        }
                    }
                } else if (!toServer) {
                    val archiveDir = File(profile.destination, archiveRel)
                    val oDir = File(archiveDir, DATA_DIR)
                    oDir.mkdirs()
                    for (f in objectsDir.listFiles() ?: emptyArray()) {
                        if (!referenced.contains(f.name)) continue
                        val dst = File(oDir, f.name)
                        if (dst.exists() && dst.length() == f.length()) continue
                        ArchiveFs.copyAtomic(f, dst)
                        processed += f.length()
                    }
                    val destIndex = File(archiveDir, ".rxsync-index")
                    if (indexChanged || !destIndex.exists()) ArchiveFs.copyAtomic(indexFile, destIndex)
                    if (needNote && noteFile.exists()) {
                        val destNote = File(archiveDir, noteFileName)
                        if (!destNote.exists() || destNote.length() != noteFile.length() ||
                            destNote.readText() != noteFile.readText()
                        ) {
                            ArchiveFs.copyAtomic(noteFile, destNote)
                        }
                    }
                    if (ArchiveArgs.allowDelete(profile)) {
                        val now = System.currentTimeMillis()
                        for (f in oDir.listFiles() ?: emptyArray()) {
                            if (referenced.contains(f.name)) continue
                            if (now - f.lastModified() < SAFE_AGE_MS) continue
                            if (f.delete()) {
                                deletedCount++
                                writeLog(context.getString(R.string.enc_log_old_obj, f.name))
                            }
                        }
                    }
                } else {
                    val oSpec = remoteSpec(archiveCanonical + "/" + DATA_DIR, true)
                    val idxSpec = remoteSpec(archiveCanonical + "/.rxsync-index", false)
                    if (oSpec == null || idxSpec == null) return fail(context.getString(R.string.enc_err_outside_root))
                    // 7.1 Новые объекты (без удаления на сервере).
                    writeLog(context.getString(R.string.enc_log_send_objects, srcName))
                    val uploadArgs = ArchiveArgs.encryptBaseArgs(profile, isSsh, helperCmd, false)
                    uploadArgs.add(objectsDir.absolutePath + "/")
                    uploadArgs.add(oSpec)
                    val code1 = execRsync(uploadArgs, onLine = { line ->
                        val p = ArchiveArgs.parseProgress(line)
                        if (p != null) {
                            val pct = 30 + p.percent * 50 / 100
                            listener?.onProgress(pct, p.speed, p.eta, -1)
                        }
                    })
                    if (wasStopped()) return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
                    if (code1 != 0) return fail(context.getString(R.string.enc_err_send_objects, code1))
                    // 7.2 Индекс (раньше удаления старых объектов).
                    writeLog(context.getString(R.string.enc_log_send_index, srcName))
                    val idxArgs = ArchiveArgs.encryptBaseArgs(profile, isSsh, helperCmd, false)
                    idxArgs.add(indexFile.absolutePath)
                    idxArgs.add(idxSpec)
                    val code2 = execRsync(idxArgs)
                    if (wasStopped()) return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
                    if (code2 != 0) return fail(context.getString(R.string.enc_err_send_index, code2))
                    if (needNote && noteFile.exists()) {
                        val noteSpec = remoteSpec(archiveCanonical + "/" + noteFileName, false)
                        if (noteSpec != null) {
                            val noteArgs = ArchiveArgs.encryptBaseArgs(profile, isSsh, helperCmd, false)
                            noteArgs.add(noteFile.absolutePath)
                            noteArgs.add(noteSpec)
                            val codeNote = execRsync(noteArgs, silent = true)
                            if (codeNote != 0) {
                                writeLog(context.getString(R.string.enc_log_note_warn, codeNote))
                            }
                        }
                    }
                    // 7.3 Уборка устаревших объектов на сервере — только если рабочий набор полный.
                    if (ArchiveArgs.allowDelete(profile) && stageComplete && stageHasAll) {
                        writeLog(context.getString(R.string.enc_log_cleanup, srcName))
                        // Как и на устройстве, свежие объекты (моложе SAFE_AGE_MS) не удаляем:
                        // их мог только что записать другой профиль или устройство с тем же архивом.
                        val onServer = ArrayList<LeaderCache.ListEntry>()
                        val listArgs = ArchiveArgs.encryptBaseArgs(profile, isSsh, helperCmd, false)
                        listArgs.add("--list-only")
                        listArgs.add(oSpec)
                        val listCode = try {
                            execRsync(listArgs, silent = true) { line ->
                                LeaderCache.parseListLine(line)?.let { onServer.add(it) }
                            }
                        } catch (e: Exception) {
                            -1
                        }
                        if (listCode != 0 && onServer.isEmpty()) {
                            writeLog(context.getString(R.string.enc_log_cleanup_deferred))
                        } else {
                            val now = System.currentTimeMillis()
                            val localNames = (objectsDir.listFiles() ?: emptyArray()).map { it.name }.toSet()
                            val fresh = onServer.filter {
                                !it.isDir && it.path !in localNames &&
                                    now - it.mtimeSec * 1000 < SAFE_AGE_MS
                            }.map { it.path.substringAfterLast('/') }
                            if (fresh.isNotEmpty()) {
                                writeLog(context.getString(R.string.enc_log_fresh, fresh.size))
                            }
                            val delArgs = ArchiveArgs.encryptBaseArgs(profile, isSsh, helperCmd, true)
                            delArgs.add("--delete")
                            // «P» — защита от удаления (на передачу не влияет).
                            for (name in fresh) delArgs.add("--filter=P $name")
                            delArgs.add(objectsDir.absolutePath + "/")
                            delArgs.add(oSpec)
                            val code3 = execRsync(delArgs)
                            if (code3 == 0) {
                                deletedCount += (deletedPaths.size - fresh.size).coerceAtLeast(0)
                            } else {
                                writeLog(context.getString(R.string.enc_log_cleanup_warn, code3))
                            }
                        }
                    } else if (deletedPaths.isNotEmpty()) {
                        writeLog(context.getString(R.string.enc_log_cleanup_skip))
                    }
                }

                listener?.onProgress(95, "", "", needBytes)

                // 8. Удаление незашифрованных данных источника на устройстве — после успеха.
                if (profile.deletePlain) {
                    var removed = 0
                    for (item in plan) {
                        if (item.file.exists() && item.file.delete()) removed++
                    }
                    ArchiveFs.removeEmptyInside(src)
                    plainRemoved += removed
                    writeLog(context.getString(R.string.enc_log_plain_removed, srcName, removed))
                }

                val filesOut = when {
                    changed.isNotEmpty() -> changed.size
                    !archiveOnDest -> newEntries.size
                    else -> 0
                }
                totalFiles += filesOut
                totalDeleted += deletedCount
                totalBytes += needBytes
                try {
                    noteMarker.parentFile?.mkdirs()
                    noteMarker.writeText(noteStamp)
                } catch (e: Exception) {
                    Diag.warn("EncryptRunner", e)
                }
            }
            if (pwdChanged) Secrets.clearEncPasswordChanged(context, profile.id)
            if (profile.deletePlain && profile.linkLeaderId.isNotEmpty()) {
                LeaderCache.clearGone(context, profile.linkLeaderId)
            }
            return succeed(totalFiles, totalDeleted, totalBytes)
        } catch (e: Exception) {
            writeLog(context.getString(R.string.rs_log_failure, e.message ?: e.javaClass.simpleName))
            return fail(context.getString(R.string.enc_err_encrypt, e.message ?: e.javaClass.simpleName))
        }
    }

    private fun File.readTextOrNull(): String? = try {
        if (exists()) readText() else null
    } catch (e: Exception) {
        null
    }

}
