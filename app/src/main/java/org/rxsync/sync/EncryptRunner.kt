package org.rxsync.sync

import android.content.Context
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
import java.security.MessageDigest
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
import org.rxsync.ui.Tr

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
    private const val REPO_URL = "https://github.com/forxsync/rxsync"
    private val progressPattern = Regex(
        "^\\s*(\\S+)\\s+(\\d{1,3})%\\s+(\\S+)\\s+(\\d+:\\d+:\\d+).*$"
    )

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
                return SyncOutcome(false, "Не задан пароль шифрования")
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
                val m = readIndex(f, key) ?: continue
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
                val m = readIndex(f, key) ?: continue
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
        val rsync = Binaries.rsync(context) ?: return SyncOutcome(false, "Не найден исполняемый файл rsync")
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
                logWriter?.write(Tr.t(line))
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
                writeLog(if (error == null) "Завершено успешно." else error)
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
                finishLog("Ошибка: SSH недоступен.")
                return SyncOutcome(false, "Ошибка SSH")
            }
            val helper = Binaries.sshHelper(context)
            if (helper == null) {
                finishLog("Ошибка: не найден helper rxssh.")
                return SyncOutcome(false, "Не найден helper rxssh")
            }
            try {
                val tr = SshTransport(context, profile, prompt, ::writeLog)
                tr.start()
                transport = tr
                RsyncRunner.transports[profile.id] = tr
                helperCmd = tr.helperCommand(helper)
            } catch (e: Exception) {
                val msg = Ssh.trimMsg(e.message ?: "Ошибка SSH")
                writeLog("SSH: $msg")
                finishLog("Ошибка: $msg.")
                return SyncOutcome(false, "Ошибка SSH: $msg")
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
                RsyncRunner.hostPrefix(profile) + RsyncRunner.modulePath(canonical) +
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
            writeLog(Tr.t("Команда: ") + full.joinToString(" ").let {
                if (isSsh && helperCmd != null) it.replace(helperCmd!!, "<helper>") else it
            })
            val process = RsyncProcess.start(
                full,
                context.filesDir,
                if (daemonPass.isNotEmpty()) String(daemonPass) else null
            )
            RsyncRunner.running[profile.id] = process
            try {
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    while (true) {
                        val line = try {
                            reader.readLine()
                        } catch (e: java.io.IOException) {
                            if (RsyncRunner.stoppedIds.contains(profile.id)) null else throw e
                        } ?: break
                        onLine?.invoke(line)
                        if (!silent && (onLine == null || progressPattern.matchEntire(line) == null)) writeLog(line)
                    }
                }
                return process.waitFor()
            } catch (e: InterruptedException) {
                process.destroy()
                return -1
            } finally {
                RsyncRunner.running.remove(profile.id, process)
            }
        }

        fun baseArgs(keepDelete: Boolean): ArrayList<String> {
            val opts = (if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS)
                .filter { it.isNotBlank() && it != "-8" && it != "-n" && (keepDelete || it != "--delete") }
            val args = ArrayList<String>()
            args.add("--stats")
            args.add("--info=progress2")
            args.add("-8")
            for (o in opts) if (keepDelete || o != "--delete") args.add(o)
            if (args.none { it == "-r" || it == "-a" || it == "--recursive" }) args.add("-r")
            if (args.none { it == "-t" || it == "-a" || it == "--times" }) args.add("-t")
            if (isSsh) {
                val hc = helperCmd ?: ""
                args.add("-e")
                args.add(hc)
                val remotePath = profile.sshRsyncPath.trim()
                if (remotePath.isNotEmpty() && remotePath != "rsync") args.add("--rsync-path=$remotePath")
            } else if (toServer) {
                args.add("--port=${profile.port}")
            }
            return args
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
            val warn = profile.deletePlain && hasPlain(sources)
            updateLeaderPlainDeleted(0)
            closeTransport()
            KeystoreSecret.wipe(daemonPass)
            finishLog(message)
            return SyncOutcome(false, message, plainWarn = warn)
        }

        fun succeed(files: Int, deleted: Int, bytes: Long, stopped: Boolean = false): SyncOutcome {
            val warn = profile.deletePlain && hasPlain(sources)
            // Ведущему пары — сколько незашифрованных файлов удалено на устройстве (для плашки).
            updateLeaderPlainDeleted(if (profile.deletePlain && !stopped) plainRemoved else 0)
            closeTransport()
            KeystoreSecret.wipe(daemonPass)
            if (stopped) finishLog("Остановлено пользователем.")
            else {
                val message = when {
                    files == 0 && deleted == 0 -> "Нет изменений"
                    else -> Fmt.encrypted(files)
                }
                finishLog(null)
                return SyncOutcome(
                    true, message, files = files, deleted = deleted, bytes = bytes, plainWarn = warn
                )
            }
            return SyncOutcome(false, "Остановлено", stopped = true, plainWarn = warn)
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
                    writeLog("Источник не найден: ${src.absolutePath}")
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
                    if (destSpec == null) return fail("Путь вне корня rsync-пользователя")
                    val mk = File(work, "mk")
                    mk.deleteRecursively()
                    File(mk, "$archiveRel/$DATA_DIR").mkdirs()
                    writeLog("=== Подготовка папки $archiveRel на назначении ===")
                    val mkArgs = baseArgs(false)
                    mkArgs.add(File(mk, archiveRel).absolutePath)
                    mkArgs.add(destSpec)
                    val mkCode = execRsync(mkArgs)
                    if (wasStopped()) return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
                    if (mkCode != 0) {
                        writeLog("Предупреждение: подготовка папки $archiveRel на назначении (код $mkCode).")
                    }
                }

                // 1. Прежний индекс: из рабочей папки (для сверки «что шифровать») и с назначения
                // (чтобы понять, что архив на назначении пропал и его надо собрать заново).
                var stageComplete = false
                var localManifest: ArchiveManifest? = null
                if (indexFile.exists()) {
                    localManifest = readIndex(indexFile, key)
                    if (localManifest != null) stageComplete = true
                    else writeLog("Индекс на устройстве не открылся — начнём заново.")
                }
                var remoteManifest: ArchiveManifest? = null
                if (toServer) {
                    val idxSpec = remoteSpec(archiveCanonical + "/.rxsync-index", false)
                    val tmpIdx = File(tmpDir, "remote-index")
                    tmpIdx.delete()
                    if (idxSpec != null) {
                        val args = baseArgs(false)
                        args.add(idxSpec)
                        args.add(tmpIdx.absolutePath)
                        writeLog("=== Получение индекса с назначения ===")
                        val code = execRsync(args, silent = true)
                        if (code == 0 && tmpIdx.exists()) {
                            val m = readIndex(tmpIdx, key)
                            if (m != null) {
                                remoteManifest = m
                                writeLog("Индекс с назначения получен: файлов ${m.entries.size}.")
                            } else {
                                writeLog("Индекс с назначения не открылся этим ключом.")
                            }
                        } else {
                            writeLog("Индекса на назначении нет — архив будет собран заново.")
                        }
                        tmpIdx.delete()
                    }
                } else {
                    val destIndex = File(File(profile.destination, archiveRel), ".rxsync-index")
                    if (destIndex.exists()) remoteManifest = readIndex(destIndex, key)
                    if (remoteManifest == null) writeLog("Индекса на назначении нет — архив будет собран заново.")
                }
                val oldManifest = localManifest ?: remoteManifest
                val old = oldManifest ?: ArchiveManifest.empty()
                val oldMap = old.byPath()

                // 2. Обход источника: что изменилось относительно манифеста (размер и время).
                val plan = ArrayList<PlanItem>()
                walkFiles(src, srcName, plan, oldMap)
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
                fun cacheKey(path: String): String =
                    if (path.startsWith(entryPrefix)) path.substring(entryPrefix.length) else path
                val goneOldAll = old.entries.filter { !newPaths.contains(it.path) }
                val goneByUser = if (keepMissing) goneOldAll.filter { cacheKey(it.path) in goneFromServer } else emptyList()
                val goneKept = if (keepMissing) goneOldAll.filter { cacheKey(it.path) !in goneFromServer } else goneOldAll
                // Записи, которые должны остаться в архиве, но их объекта нет ни на устройстве,
                // ни на назначении (например, назначение поменяли и архив там пуст), оставлять
                // нельзя — иначе индекс обещал бы файлы, которых нет.
                val goneOld = if (keepMissing) goneKept.filter { objExists(it.obj) } else goneKept
                if (keepMissing && goneOld.size < goneKept.size) {
                    writeLog("В архиве нет объектов для ${goneKept.size - goneOld.size} файлов — записей не будет.")
                }
                val deletedPaths = if (keepMissing) goneByUser else goneOld
                if (keepMissing && goneOld.isNotEmpty()) {
                    writeLog(
                        "Источник $srcName: удалённых нами ранее файлов ${goneOld.size} — остаются в архиве."
                    )
                }
                if (goneByUser.isNotEmpty()) {
                    writeLog(
                        "Источник $srcName: файлов, удалённых на сервере-источнике (${goneByUser.size}), " +
                            "больше нет — убираются из архива."
                    )
                }
                writeLog("Источник $srcName: файлов ${plan.size}, изменилось ${changed.size}.")

                // 3. Место на устройстве для новых объектов.
                val needBytes = changed.sumOf { it.size }
                val usable = try {
                    work.usableSpace
                } catch (e: Exception) {
                    Long.MAX_VALUE
                }
                if (usable in 1 until needBytes * 2) {
                    writeLog("Недостаточно места: нужно ~${Fmt.bytes(needBytes * 2)}, свободно ${Fmt.bytes(usable)}.")
                    return fail("Недостаточно места на устройстве для шифрования")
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
                        writeLog("Объект файла ${item.path} не найден — шифрую заново.")
                    }
                    val sha = sha256(item.file)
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
                writeLog("Новых объектов: $newObjects, повторно использовано: $reused.")
                if (archiveOnDest) writeLog("Архив на назначении совпадает с новым — отправка не нужна.")

                // 5. Уборка рабочей папки объектов: там должны остаться только нужные объекты.
                val referenced = newEntries.map { it.obj }.toHashSet()
                for (f in objectsDir.listFiles() ?: emptyArray()) {
                    if (!referenced.contains(f.name)) f.delete()
                }

                // 6. Памятка «как расшифровать» в корне архива (в индекс не входит).
                val noteFile = File(stageDir, noteFileName)
                try {
                    noteFile.writeText(noteText(archiveRel, Lang.active(context)))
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
                        if (!part.renameTo(indexFile)) throw Exception("не удалось записать индекс")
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
                                copyAtomic(noteFile, File(File(profile.destination, archiveRel), noteFileName))
                            } catch (e: Exception) {
                                Diag.warn("EncryptRunner", e)
                            }
                        } else {
                            val noteSpec = remoteSpec(archiveCanonical + "/" + noteFileName, false)
                            if (noteSpec != null) {
                                val noteArgs = baseArgs(false)
                                noteArgs.add(noteFile.absolutePath)
                                noteArgs.add(noteSpec)
                                val codeNote = execRsync(noteArgs, silent = true)
                                if (codeNote != 0) {
                                    writeLog("Предупреждение: памятка о расшифровке не отправлена (код $codeNote).")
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
                        copyAtomic(f, dst)
                        processed += f.length()
                    }
                    val destIndex = File(archiveDir, ".rxsync-index")
                    if (indexChanged || !destIndex.exists()) copyAtomic(indexFile, destIndex)
                    if (needNote && noteFile.exists()) {
                        val destNote = File(archiveDir, noteFileName)
                        if (!destNote.exists() || destNote.length() != noteFile.length() ||
                            destNote.readText() != noteFile.readText()
                        ) {
                            copyAtomic(noteFile, destNote)
                        }
                    }
                    if (allowDeleteFromOptions(profile)) {
                        val now = System.currentTimeMillis()
                        for (f in oDir.listFiles() ?: emptyArray()) {
                            if (referenced.contains(f.name)) continue
                            if (now - f.lastModified() < SAFE_AGE_MS) continue
                            if (f.delete()) {
                                deletedCount++
                                writeLog("Удалён устаревший объект ${f.name}")
                            }
                        }
                    }
                } else {
                    val oSpec = remoteSpec(archiveCanonical + "/" + DATA_DIR, true)
                    val idxSpec = remoteSpec(archiveCanonical + "/.rxsync-index", false)
                    if (oSpec == null || idxSpec == null) return fail("Путь вне корня rsync-пользователя")
                    // 7.1 Новые объекты (без удаления на сервере).
                    writeLog("=== Отправка зашифрованных объектов ($srcName) ===")
                    val uploadArgs = baseArgs(false)
                    uploadArgs.add(objectsDir.absolutePath + "/")
                    uploadArgs.add(oSpec)
                    val code1 = execRsync(uploadArgs, onLine = { line ->
                        val m = progressPattern.matchEntire(line)
                        if (m != null) {
                            val pct = 30 + (m.groupValues[2].toIntOrNull() ?: 0) * 50 / 100
                            listener?.onProgress(pct, m.groupValues[3], m.groupValues[4], -1)
                        }
                    })
                    if (wasStopped()) return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
                    if (code1 != 0) return fail("Ошибка rsync при отправке зашифрованных данных (код $code1)")
                    // 7.2 Индекс (раньше удаления старых объектов).
                    writeLog("=== Отправка индекса архива ($srcName) ===")
                    val idxArgs = baseArgs(false)
                    idxArgs.add(indexFile.absolutePath)
                    idxArgs.add(idxSpec)
                    val code2 = execRsync(idxArgs)
                    if (wasStopped()) return succeed(totalFiles, totalDeleted, totalBytes, stopped = true)
                    if (code2 != 0) return fail("Ошибка rsync при отправке индекса архива (код $code2)")
                    if (needNote && noteFile.exists()) {
                        val noteSpec = remoteSpec(archiveCanonical + "/" + noteFileName, false)
                        if (noteSpec != null) {
                            val noteArgs = baseArgs(false)
                            noteArgs.add(noteFile.absolutePath)
                            noteArgs.add(noteSpec)
                            val codeNote = execRsync(noteArgs, silent = true)
                            if (codeNote != 0) {
                                writeLog("Предупреждение: памятка о расшифровке не отправлена (код $codeNote).")
                            }
                        }
                    }
                    // 7.3 Уборка устаревших объектов на сервере — только если рабочий набор полный.
                    if (allowDeleteFromOptions(profile) && stageComplete && stageHasAll) {
                        writeLog("=== Уборка устаревших объектов на сервере ($srcName) ===")
                        // Как и на устройстве, свежие объекты (моложе SAFE_AGE_MS) не удаляем:
                        // их мог только что записать другой профиль или устройство с тем же архивом.
                        val onServer = ArrayList<LeaderCache.ListEntry>()
                        val listArgs = baseArgs(false)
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
                            writeLog("Уборка на сервере отложена: не удалось получить список объектов (возраст не проверить).")
                        } else {
                            val now = System.currentTimeMillis()
                            val localNames = (objectsDir.listFiles() ?: emptyArray()).map { it.name }.toSet()
                            val fresh = onServer.filter {
                                !it.isDir && it.path !in localNames &&
                                    now - it.mtimeSec * 1000 < SAFE_AGE_MS
                            }.map { it.path.substringAfterLast('/') }
                            if (fresh.isNotEmpty()) {
                                writeLog("Свежие объекты на сервере не удаляются (моложе 1 ч): ${fresh.size}")
                            }
                            val delArgs = baseArgs(true)
                            delArgs.add("--delete")
                            // «P» — защита от удаления (на передачу не влияет).
                            for (name in fresh) delArgs.add("--filter=P $name")
                            delArgs.add(objectsDir.absolutePath + "/")
                            delArgs.add(oSpec)
                            val code3 = execRsync(delArgs)
                            if (code3 == 0) {
                                deletedCount += (deletedPaths.size - fresh.size).coerceAtLeast(0)
                            } else {
                                writeLog("Предупреждение: не удалось убрать устаревшие объекты (код $code3).")
                            }
                        }
                    } else if (deletedPaths.isNotEmpty()) {
                        writeLog("Устаревшие объекты на сервере не удалены: нет полной рабочей копии архива или выключено --delete.")
                    }
                }

                listener?.onProgress(95, "", "", needBytes)

                // 8. Удаление незашифрованных данных источника на устройстве — после успеха.
                if (profile.deletePlain) {
                    var removed = 0
                    for (item in plan) {
                        if (item.file.exists() && item.file.delete()) removed++
                    }
                    removeEmptyInside(src)
                    plainRemoved += removed
                    writeLog("Удалено незашифрованных файлов на устройстве ($srcName): $removed.")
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
            writeLog("Сбой: ${e.message ?: e.javaClass.simpleName}")
            return fail("Ошибка шифрования: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Текст памятки в корне архива: как расшифровать архив без приложения Rxsync. */
    private fun noteText(archiveName: String, lang: String): String = when (lang) {
        Lang.EN -> noteTextEn(archiveName)
        Lang.ZH -> noteTextZh(archiveName)
        else -> noteTextRu(archiveName)
    }

    private fun noteTextEn(archiveName: String): String =
        "HOW TO DECRYPT AN RXSYNC ARCHIVE\n" +
            "\n" +
            "Next to this file is the encrypted archive of the Rxsync app ($archiveName):\n" +
            "the .rxsync-index index and the data folder with encrypted files.\n" +
            "\n" +
            "There are two ways to decrypt.\n" +
            "\n" +
            "1. With the Rxsync app for Android. In Rxsync: «Restore from archive…» in the profile\n" +
            "   menu or «Settings» → «Restore encrypted data».\n" +
            "   Download: $REPO_URL\n" +
            "   The archive password is needed (if the archive was created not on this phone).\n" +
            "\n" +
            "2. With a script on a computer (Python 3): rxsync-decrypt.py from the Releases section\n" +
            "   of the same repository. Copy the archive (folder $archiveName) to the computer\n" +
            "   entirely and run:\n" +
            "\n" +
            "       python3 rxsync-decrypt.py $archiveName <destination>\n" +
            "\n" +
            "   The script will ask for the archive password. Requires the libraries cryptography and argon2-cffi:\n" +
            "       pip install cryptography argon2-cffi\n" +
            "\n" +
            "The archive is not changed during decryption: files are only read.\n"

    private fun noteTextZh(archiveName: String): String =
        "如何解密 RXSYNC 归档\n" +
            "\n" +
            "此文件旁边是 Rxsync 程序的加密归档（$archiveName）：\n" +
            "索引 .rxsync-index 和存放加密文件的 data 文件夹。\n" +
            "\n" +
            "有两种解密方式。\n" +
            "\n" +
            "1. 使用 Android 版 Rxsync。在 Rxsync 中：配置文件菜单里的「从归档恢复…」\n" +
            "   或「设置」→「恢复加密数据」。\n" +
            "   下载：$REPO_URL\n" +
            "   需要归档密码（如果归档不是在此手机上创建的）。\n" +
            "\n" +
            "2. 在电脑上用脚本（Python 3）：同一仓库 Releases 部分的 rxsync-decrypt.py。\n" +
            "   将归档（文件夹 $archiveName）完整复制到电脑并执行：\n" +
            "\n" +
            "       python3 rxsync-decrypt.py $archiveName <恢复到>\n" +
            "\n" +
            "   脚本会询问归档密码。需要 cryptography 和 argon2-cffi 库：\n" +
            "       pip install cryptography argon2-cffi\n" +
            "\n" +
            "解密时归档不会被修改：文件只被读取。\n"

    private fun noteTextRu(archiveName: String): String =
        "КАК РАСШИФРОВАТЬ АРХИВ RXSYNC\n" +
            "\n" +
            "Рядом с этим файлом лежит шифрованный архив программы Rxsync ($archiveName):\n" +
            "индекс .rxsync-index и папка data с зашифрованными файлами.\n" +
            "\n" +
            "Расшифровать можно двумя способами.\n" +
            "\n" +
            "1. Программой Rxsync для Android. В Rxsync: «Восстановить из архива…» в меню\n" +
            "   профиля или «Настройки» → «Восстановление зашифрованных данных».\n" +
            "   Скачать: $REPO_URL\n" +
            "   Нужен пароль архива (если архив создан не на этом телефоне).\n" +
            "\n" +
            "2. Скриптом на компьютере (Python 3): rxsync-decrypt.py из раздела Releases\n" +
            "   того же репозитория. Скопируйте архив (папку $archiveName) на компьютер\n" +
            "   целиком и выполните:\n" +
            "\n" +
            "       python3 rxsync-decrypt.py $archiveName КудаВосстановить\n" +
            "\n" +
            "   Скрипт спросит пароль архива. Нужны библиотеки cryptography и argon2-cffi:\n" +
            "       pip install cryptography argon2-cffi\n" +
            "\n" +
            "Архив при расшифровке не изменяется: файлы только читаются.\n"

    private fun File.readTextOrNull(): String? = try {
        if (exists()) readText() else null
    } catch (e: Exception) {
        null
    }

    private fun allowDeleteFromOptions(profile: Profile): Boolean {
        val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
        return opts.contains("--delete")
    }

    private class PlanItem(
        val path: String,
        val file: File,
        val size: Long,
        val mtime: Long,
        val old: ArchiveManifest.Entry?
    ) {
        val needsWork: Boolean
            get() = old == null || old.size != size || old.mtime != mtime
    }

    private fun walkFiles(
        dir: File,
        prefix: String,
        out: MutableList<PlanItem>,
        oldMap: Map<String, ArchiveManifest.Entry>
    ) {
        val list = dir.listFiles() ?: return
        val sorted = list.sortedBy { it.name }
        for (f in sorted) {
            if (f.isDirectory) {
                walkFiles(f, prefix + "/" + f.name, out, oldMap)
            } else if (f.isFile) {
                val rel = prefix + "/" + f.name
                out.add(PlanItem(rel, f, f.length(), f.lastModified(), oldMap[rel]))
            }
        }
    }

    private fun readIndex(file: File, key: ByteArray): ArchiveManifest? {
        return try {
            val text = TransitCrypto.openIndex(file.readBytes(), key) ?: return null
            ArchiveManifest.fromJson(text)
        } catch (e: Exception) {
            null
        }
    }

    private fun sha256(file: File): String {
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
    private fun copyAtomic(src: File, dst: File) {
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
                if (!part.renameTo(dst)) throw Exception("не удалось записать ${dst.absolutePath}")
            }
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    private fun hasPlain(sources: List<File>): Boolean {
        for (s in sources) {
            if (!s.isDirectory) continue
            if (containsFile(s)) return true
        }
        return false
    }

    private fun containsFile(dir: File): Boolean {
        val list = dir.listFiles() ?: return false
        for (f in list) {
            if (f.isDirectory) {
                if (containsFile(f)) return true
            } else if (f.isFile) return true
        }
        return false
    }

    /** Удаляет пустые вложенные папки, но саму папку-источник (назначение ведущего) оставляет. */
    private fun removeEmptyInside(dir: File) {
        val list = dir.listFiles() ?: return
        for (f in list) {
            if (!f.isDirectory) continue
            removeSubdirs(f)
            val left = f.listFiles()
            if (left != null && left.isEmpty()) f.delete()
        }
    }

    private fun removeSubdirs(dir: File) {
        val list = dir.listFiles() ?: return
        for (f in list) if (f.isDirectory) removeSubdirs(f)
        val left = dir.listFiles()
        if (left != null && left.isEmpty()) dir.delete()
    }
}
