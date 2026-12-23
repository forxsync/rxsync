package org.rxsync.sync

import android.content.Context
import org.rxsync.ui.Tr
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshAuth
import org.rxsync.data.SshConfig
import org.rxsync.data.SshKeys
import org.rxsync.data.SshPaths
import org.rxsync.net.Ssh
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap

/** Итог одного запуска синхронизации. */
data class SyncOutcome(
    val ok: Boolean,
    val message: String,
    val files: Int = -1,
    val deleted: Int = 0,
    val bytes: Long = 0,
    val stopped: Boolean = false,
    /** Остались ли на устройстве незашифрованные данные (шифрованный запуск решает сам); null — не задано. */
    val plainWarn: Boolean? = null
)

/**
 * Запуск rsync по профилю: локально и через rsync-демон (порт, логин, пароль).
 *
 * Каждый источник синхронизируется отдельным запуском в свою подпапку назначения
 * (назначение/<имя папки источника>/). Поэтому --delete чистит только эту подпапку
 * и не трогает папки, убранные из списка источников.
 */
object RsyncRunner {

    interface Listener {
        fun onProgress(percent: Int, speed: String, eta: String, bytes: Long)
    }

    /** Один запуск rsync: папка источника → своя подпапка в назначении. */
    class Job(val sourceArg: String, val targetArg: String) {
        val label: String get() = "$sourceArg → $targetArg"
    }

    internal val running = ConcurrentHashMap<String, Process>()

    /**
     * Занятые профили: запуск из приложения, батч или расписание. Занятие берётся до старта
     * работы ([claim]) и снимается после ([release]) — так ручной и фоновый запуск одного
     * профиля не могут пойти одновременно.
     */
    private val busy = ConcurrentHashMap.newKeySet<String>()

    /** Транспорты rsync через SSH по профилям (для остановки и уборки). */
    internal val transports = ConcurrentHashMap<String, SshTransport>()

    /** Профили, которые пользователь остановил вручную: их обрыв чтения — не ошибка. */
    internal val stoppedIds = java.util.Collections.synchronizedSet(HashSet<String>())

    private val progressPattern = Regex(
        "^\\s*(\\S+)\\s+(\\d{1,3})%\\s+(\\S+)\\s+(\\d+:\\d+:\\d+).*$"
    )
    private val statFilesPattern = Regex("^Number of (?:regular )?files transferred:\\s+([\\d.,]+)")
    private val statDeletedPattern = Regex("^Number of deleted files:\\s+([\\d.,]+)")
    private val statSizePattern = Regex("^Total transferred file size:\\s+([\\d.,]+)\\s+bytes")

    fun isRunning(profileId: String): Boolean = busy.contains(profileId) || running.containsKey(profileId)

    /** Профиль занят запуском (в том числе до появления процесса rsync). */
    fun isBusy(profileId: String): Boolean = busy.contains(profileId)

    /** Занимает профиль перед запуском. false — профиль уже занят другим запуском. */
    fun claim(profileId: String): Boolean = busy.add(profileId)

    /** Снимает занятость после окончания запуска. */
    fun release(profileId: String) {
        busy.remove(profileId)
    }

    /** Останавливает идущую синхронизацию профиля. */
    fun stop(profileId: String) {
        stoppedIds.add(profileId)
        running.remove(profileId)?.destroy()
        transports[profileId]?.close()
    }

    fun logFile(context: Context, profileId: String) =
        File(context.filesDir, "log_$profileId.txt")

    /**
     * Короткая запись в конец журнала профиля, не стирая прошлый запуск: так отмечается
     * пропущенный запуск (например, по расписанию не по Wi-Fi).
     */
    fun appendNote(context: Context, profileId: String, text: String) {
        try {
            logFile(context, profileId).appendText(text + "\n")
        } catch (ignored: Exception) {
        }
    }

    /** Собирает команду rsync для одного источника. */
    fun buildArgs(
        rsyncPath: String,
        profile: Profile,
        source: String,
        target: String,
        extra: List<String> = emptyList()
    ): List<String> {
        val args = ArrayList<String>()
        args.add(rsyncPath)
        // Служебные опции: прогресс, итоги и 8-битные имена файлов в журнале.
        args.add("--stats")
        args.add("--info=progress2")
        args.add("-8")
        val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
        for (opt in opts) {
            val t = opt.trim()
            if (t.isNotEmpty() && t != "-8") args.add(t)
        }
        if (profile.direction != Direction.LOCAL && profile.protocol != Protocol.SSH) {
            args.add("--port=${profile.port}")
        }
        args.addAll(extra)
        args.add(source)
        args.add(target)
        return args
    }

    /** Разбивает профиль на отдельные запуски: по одному на каждую папку источника. */
    fun jobs(profile: Profile): List<Job> {
        val remote = profile.direction != Direction.LOCAL
        val fromServer = profile.direction == Direction.FROM_SERVER
        val ssh = remote && profile.protocol == Protocol.SSH
        val root = if (ssh) SshConfig.rsync(profile).root else "/"
        val prefix = hostPrefix(profile)
        val out = ArrayList<Job>()
        for (s in Links.sources(profile)) {
            val name = if (ssh) SshPaths.name(s) else baseName(s)
            val src = if (fromServer) {
                if (ssh) {
                    remoteSpec(profile, root, s, true) ?: return emptyList()
                } else {
                    prefix + modulePath(s).trimEnd('/') + "/"
                }
            } else {
                s.trimEnd('/') + "/"
            }
            val dstPath = SshPaths.child(profile.destination, name)
            val dst = if (remote && !fromServer) {
                if (ssh) {
                    remoteSpec(profile, root, dstPath, true) ?: return emptyList()
                } else {
                    prefix + modulePath(dstPath) + "/"
                }
            } else {
                dstPath + "/"
            }
            out.add(Job(src, dst))
        }
        return out
    }

    /** Спецификация удалённого пути для rsync через SSH: «host:/путь» от корня rsync-подключения. */
    internal fun remoteSpec(profile: Profile, root: String, canonical: String, trailing: Boolean): String? {
        val rel = SshPaths.canonicalToRsync(root, canonical) ?: return null
        val spec = profile.host.trim() + ":" + rel
        return if (trailing && rel != "/") "$spec/" else spec
    }

    /** Настроен ли rsync-демон: при входе по логину нужен сохранённый пароль, анонимный — без него. */
    fun daemonReady(context: Context, profile: Profile): Boolean =
        profile.rsyncAuth == RsyncAuth.ANONYMOUS || Secrets.hasRsyncPassword(context, profile.id)

    /** Настроена ли сетевая синхронизация настолько, чтобы показывать метку протокола на карточке. */
    fun configured(context: Context, profile: Profile): Boolean {
        if (profile.direction == Direction.LOCAL) return true
        return when (profile.protocol) {
            Protocol.SSH -> SshConfig.ready(context, profile, SshConfig.rsync(profile))
            else -> daemonReady(context, profile)
        }
    }

    /** Проверка заполненности профиля: null — всё готово, иначе причина, почему запуск невозможен. */
    fun validate(context: Context, profile: Profile): String? {
        val srcs = Links.sources(profile)
        if (srcs.isEmpty()) {
            if (Links.isFollower(profile)) return "у связанной задачи не указано назначение (источник берётся из неё)"
            return "не указан источник"
        }
        if (profile.destination.isBlank()) return "не указано назначение"
        if (profile.direction != Direction.LOCAL && profile.host.isBlank()) return "не указан сервер"
        if (profile.direction != Direction.LOCAL && profile.protocol == Protocol.DAEMON &&
            profile.rsyncAuth == RsyncAuth.LOGIN && !Secrets.hasRsyncPassword(context, profile.id)
        ) return "не указан пароль rsync"
        // Локальные пути должны быть полными: rsync запускается из папки приложения,
        // и относительный путь вроде "Download/APK" там не найдётся.
        if (profile.direction != Direction.FROM_SERVER) {
            val bad = srcs.firstOrNull { !it.startsWith("/") }
            if (bad != null) return "путь источника должен начинаться с /"
        }
        if (profile.direction != Direction.TO_SERVER) {
            if (!profile.destination.startsWith("/")) return "путь назначения должен начинаться с /"
        }
        if (srcs.any { baseName(it).isEmpty() }) {
            return "не удалось определить имя папки источника"
        }
        if (profile.encrypt) {
            if (profile.direction == Direction.FROM_SERVER) {
                return "шифрование недоступно для направления «С сервера на устройство»"
            }
            if (!Secrets.hasEncKey(context, profile.id) || !Secrets.hasEncPassword(context, profile.id)) {
                return "не задан пароль шифрования"
            }
        }
        if (profile.direction != Direction.LOCAL && profile.protocol == Protocol.SSH) {
            val conn = SshConfig.rsync(profile)
            if (conn.user.isEmpty()) return "не указан логин SSH"
            if (conn.auth == SshAuth.PASSWORD) {
                if (!SshConfig.hasPassword(context, profile, conn)) return "не указан пароль SSH"
            } else {
                if (conn.keyId.isEmpty()) return "не выбран ключ SSH"
                if (SshKeys.get(context, conn.keyId) == null) return "ключ SSH не найден"
            }
            val remotePaths = ArrayList<String>()
            if (profile.direction == Direction.FROM_SERVER) remotePaths.addAll(srcs)
            else remotePaths.add(profile.destination)
            for (p in remotePaths) {
                if (SshPaths.canonicalToRsync(conn.root, p) == null) {
                    return "Путь вне корня rsync-пользователя: $p"
                }
            }
        }
        return null
    }

    fun run(
        context: Context,
        profile: Profile,
        listener: Listener?,
        prompt: Ssh.HostKeyPrompt? = null
    ): SyncOutcome {
        // Снимаем признак остановки от прошлого запуска до всякой подготовки: «Остановить»,
        // нажатое во время подключения, должно остаться в силе, а не стёрться.
        stoppedIds.remove(profile.id)
        val problem = validate(context, profile)
        if (problem != null) {
            val text = "Синхронизация невозможна — сначала настройте профиль: $problem."
            try {
                logFile(context, profile.id).writeText(text + "\n")
            } catch (ignored: Exception) {
            }
            return SyncOutcome(false, "Сначала настройте профиль: $problem")
        }
        // Шифрованный (транзитный) запуск идёт своим путём: данные шифруются на устройстве.
        if (profile.encrypt) {
            return EncryptRunner.run(context, profile, listener, prompt)
        }
        val rsync = Binaries.rsync(context)
            ?: return SyncOutcome(false, "Не найден исполняемый файл rsync")

        // Назначение на устройстве создаём заранее, чтобы rsync положил папки внутрь него.
        if (profile.direction != Direction.TO_SERVER) {
            try {
                File(profile.destination).mkdirs()
            } catch (ignored: Exception) {
            }
        }

        val jobs = jobs(profile)
        if (jobs.isEmpty()) return SyncOutcome(false, "Не указан источник")

        val isSsh = profile.direction != Direction.LOCAL && profile.protocol == Protocol.SSH

        // Пароль демона передаётся только дочернему процессу rsync через его окружение;
        // нашу копию (массив символов) затираем после всех запусков. В режиме SSH его нет.
        val pass: CharArray =
            if (profile.direction != Direction.LOCAL && !isSsh) Secrets.rsyncPassword(context, profile.id)
            else CharArray(0)

        // Журнал пишется на диск по ходу работы, чтобы его можно было смотреть во время синхронизации.
        val logFile = logFile(context, profile.id)
        var logWriter: java.io.Writer? = null
        try {
            logWriter = java.io.BufferedWriter(
                java.io.OutputStreamWriter(java.io.FileOutputStream(logFile, false), "UTF-8")
            )
        } catch (ignored: Exception) {
        }
        fun writeLog(line: String) {
            if (line.isBlank()) return
            try {
                logWriter?.write(Tr.t(line))
                logWriter?.write("\n")
                logWriter?.flush()
            } catch (ignored: Exception) {
            }
        }
        fun finishLog(error: String?) {
            try {
                writeLog(
                    when {
                        error == null -> "Завершено успешно."
                        else -> error
                    }
                )
                logWriter?.close()
            } catch (ignored: Exception) {
            }
            logWriter = null
        }

        var totalFiles = 0
        var anyStats = false
        var totalDeleted = 0
        var totalBytes = 0L
        var failedCode = -1
        var stopped = false

        // SSH-транспорт для rsync через SSH: один на весь запуск (все источники).
        var transport: SshTransport? = null
        var helperCmd: String? = null
        if (isSsh) {
            val p = prompt
            if (p == null) {
                writeLog("SSH: нет доступа к окну подтверждения ключа сервера")
                finishLog("Ошибка: SSH недоступен.")
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
                return SyncOutcome(false, "Ошибка SSH")
            }
            val helper = Binaries.sshHelper(context)
            if (helper == null) {
                writeLog("SSH: не найден helper rxssh")
                finishLog("Ошибка: не найден helper rxssh.")
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
                return SyncOutcome(false, "Не найден helper rxssh")
            }
            try {
                val tr = SshTransport(context, profile, p, ::writeLog)
                tr.start()
                transport = tr
                transports[profile.id] = tr
                helperCmd = tr.helperCommand(helper)
            } catch (e: Exception) {
                val msg = Ssh.trimMsg(e.message ?: "Ошибка SSH")
                writeLog("SSH: $msg")
                finishLog("Ошибка: $msg.")
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
                return SyncOutcome(false, "Ошибка SSH: $msg")
            }
        }
        fun closeTransport() {
            val tr = transport
            transport = null
            if (tr != null) {
                transports.remove(profile.id, tr)
                tr.close()
            }
        }

        // «Остановить» нажали, пока шло подключение SSH: процессы rsync ещё не запускались.
        if (stoppedIds.remove(profile.id)) {
            closeTransport()
            org.rxsync.crypto.KeystoreSecret.wipe(pass)
            finishLog("Остановлено пользователем.")
            return SyncOutcome(false, "Остановлено", stopped = true)
        }
        // Если связанный профиль шифрует и удаляет открытую копию, назначение ведущего пусто:
        // сверяемся со списком файлов на сервере (rsync --list-only) и качаем только изменившееся.
        val cacheActive = LeaderCache.active(context, profile)
        var cachePlanned = false
        var plannedCache: Map<String, LeaderCache.Item>? = null
        var prevCache: Map<String, LeaderCache.Item>? = null
        val listFiles = ArrayList<File>()
        var planJobs: List<Pair<Job, String?>> = jobs.map { it to null }
        var plannedDeleted = 0
        try {
            if (cacheActive) {
                val cache = LeaderCache.load(context, profile.id)
                prevCache = cache
                if (cache != null) {
                    val planned = ArrayList<Pair<Job, String?>>()
                    val newCache = HashMap<String, LeaderCache.Item>()
                    var failed = false
                    val delEnabled = (if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS).contains("--delete")
                    for ((jidx, job) in jobs.withIndex()) {
                        if (stoppedIds.contains(profile.id)) {
                            failed = true
                            break
                        }
                        val name = job.targetArg.trimEnd('/').substringAfterLast('/')
                        val listArgs = ArrayList<String>()
                        listArgs.add(rsync.absolutePath)
                        listArgs.add("--list-only")
                        listArgs.add("-r")
                        listArgs.add("-8")
                        if (isSsh) {
                            listArgs.add("-e")
                            listArgs.add(helperCmd ?: "")
                            val remotePath = profile.sshRsyncPath.trim()
                            if (remotePath.isNotEmpty() && remotePath != "rsync") {
                                listArgs.add("--rsync-path=$remotePath")
                            }
                        } else {
                            listArgs.add("--port=${profile.port}")
                        }
                        listArgs.add(job.sourceArg)
                        writeLog("=== Список файлов на сервере: ${job.sourceArg} ===")
                        val pb = ProcessBuilder(listArgs)
                        pb.directory(context.filesDir)
                        pb.redirectErrorStream(true)
                        pb.environment()["HOME"] = context.filesDir.absolutePath
                        if (pass.isNotEmpty()) pb.environment()["RSYNC_PASSWORD"] = toCharsString(pass)
                        val process = pb.start()
                        if (pass.isNotEmpty()) pb.environment().remove("RSYNC_PASSWORD")
                        running[profile.id] = process
                        val serverFiles = HashMap<String, LeaderCache.Item>()
                        BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                            while (true) {
                                val line = try {
                                    reader.readLine()
                                } catch (e: java.io.IOException) {
                                    if (stoppedIds.contains(profile.id)) null else throw e
                                } ?: break
                                val e = LeaderCache.parseListLine(line)
                                if (e == null) {
                                    writeLog(line)
                                    continue
                                }
                                if (e.isDir) continue
                                serverFiles[e.path] = LeaderCache.Item(e.size, e.mtimeSec)
                            }
                        }
                        val listCode = process.waitFor()
                        running.remove(profile.id)
                        if (stoppedIds.contains(profile.id)) {
                            failed = true
                            break
                        }
                        if (listCode != 0) {
                            writeLog("Не удалось получить список файлов (код $listCode) — обычная синхронизация.")
                            failed = true
                            break
                        }
                        val toGet = ArrayList<String>()
                        var skippedNewline = 0
                        for ((rel, e) in serverFiles) {
                            val key = "$name/$rel"
                            val c = cache[key]
                            if (c == null || c.size != e.size || c.mtimeSec != e.mtimeSec) {
                                // Список файлов для rsync — по одному пути на строку: имя
                                // с переводом строки его сломает, такие пропускаем.
                                if (rel.contains('\n') || rel.contains('\r')) skippedNewline++
                                else toGet.add(rel)
                            }
                            if (!rel.contains('\n') && !rel.contains('\r')) newCache[key] = e
                        }
                        if (skippedNewline > 0) {
                            writeLog("Пропущено файлов с переводом строки в имени: $skippedNewline (кэш ведущего их не качает).")
                        }
                        if (delEnabled) {
                            val localDir = File(profile.destination, name)
                            plannedDeleted += deleteExtraneous(localDir, "", serverFiles.keys)
                        }
                        if (toGet.isEmpty()) continue
                        val lf = File(context.filesDir, "from_${profile.id}_$jidx.txt")
                        toGet.sort()
                        lf.writeText(toGet.joinToString("\n") + "\n")
                        listFiles.add(lf)
                        planned.add(job to lf.absolutePath)
                    }
                    if (!failed) {
                        planJobs = planned
                        cachePlanned = true
                        plannedCache = newCache
                    }
                }
            }
            for ((index, pair) in planJobs.withIndex()) {
                val job = pair.first
                val fromList = pair.second
                if (stoppedIds.contains(profile.id)) {
                    stopped = true
                    break
                }
                val extra = ArrayList<String>()
                if (isSsh) {
                    val hc = helperCmd ?: ""
                    extra.add("-e")
                    extra.add(hc)
                    val remotePath = profile.sshRsyncPath.trim()
                    if (remotePath.isNotEmpty() && remotePath != "rsync") {
                        extra.add("--rsync-path=$remotePath")
                    }
                }
                // При выборке по списку файлов удаление делает сам кэш (--delete не передаём).
                if (fromList != null) extra.add("--files-from=$fromList")
                val runProfile = if (fromList != null) {
                    profile.copy(options = profile.options.filter { it != "--delete" }, optionsSet = true)
                } else profile
                val args = buildArgs(rsync.absolutePath, runProfile, job.sourceArg, job.targetArg, extra)
                writeLog("=== ${index + 1}/${planJobs.size}: ${job.sourceArg} → ${job.targetArg} ===")
                writeLog(Tr.t("Команда: ") + args.joinToString(" ").let { if (isSsh && helperCmd != null) it.replace(helperCmd!!, "<helper>") else it })

                val pb = ProcessBuilder(args)
                pb.directory(context.filesDir)
                pb.redirectErrorStream(true)
                pb.environment()["HOME"] = context.filesDir.absolutePath
                if (pass.isNotEmpty()) pb.environment()["RSYNC_PASSWORD"] = toCharsString(pass)
                val process = pb.start()
                if (pass.isNotEmpty()) pb.environment().remove("RSYNC_PASSWORD")
                running[profile.id] = process

                var files = -1
                var deleted = 0
                var bytes = -1L
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    while (true) {
                        val line = try {
                            reader.readLine()
                        } catch (e: java.io.IOException) {
                            // При остановке процесс убивается, и чтение обрывается — это нормально.
                            if (stoppedIds.contains(profile.id)) null else throw e
                        } ?: break
                        val progress = progressPattern.matchEntire(line)
                        if (progress != null) {
                            val pct = progress.groupValues[2].toIntOrNull() ?: 0
                            val overall = ((index * 100 + pct) / maxOf(planJobs.size, 1)).coerceIn(0, 100)
                            val speed = progress.groupValues[3].replace(" ", "")
                            val eta = progress.groupValues[4]
                            val done = parseSize(progress.groupValues[1])
                            listener?.onProgress(overall, speed, eta, done)
                        } else {
                            statFilesPattern.find(line)?.let { files = parseNum(it.groupValues[1]).toInt() }
                            statDeletedPattern.find(line)?.let { deleted = parseNum(it.groupValues[1]).toInt() }
                            statSizePattern.find(line)?.let { bytes = parseNum(it.groupValues[1]) }
                            writeLog(line)
                        }
                    }
                }
                val code = try {
                    process.waitFor()
                } catch (e: InterruptedException) {
                    process.destroy()
                    -1
                }
                running.remove(profile.id)
                if (stoppedIds.contains(profile.id)) {
                    stopped = true
                    break
                }
                if (code != 0) {
                    failedCode = code
                    break
                }
                if (files >= 0) {
                    anyStats = true
                    totalFiles += files
                }
                totalDeleted += deleted
                totalBytes += maxOf(bytes, 0L)
            }
        } catch (e: Exception) {
            running.remove(profile.id)
            val wasStopped = stoppedIds.remove(profile.id)
            for (lf in listFiles) lf.delete()
            if (cacheActive) LeaderCache.clear(context, profile.id)
            closeTransport()
            org.rxsync.crypto.KeystoreSecret.wipe(pass)
            if (wasStopped) {
                finishLog("Остановлено пользователем.")
                return SyncOutcome(false, "Остановлено", stopped = true)
            }
            val failure = e.message ?: e.javaClass.simpleName
            writeLog("Сбой: $failure")
            finishLog("Ошибка: $failure.")
            return SyncOutcome(false, "Сбой запуска: $failure")
        }

        val sshFailure = transport?.failure
        if (transport != null) {
            transport!!.awaitWorkers(5000)
            closeTransport()
        }
        org.rxsync.crypto.KeystoreSecret.wipe(pass)
        running.remove(profile.id)
        val wasStopped = stopped || stoppedIds.remove(profile.id)
        totalDeleted += plannedDeleted
        if (cachePlanned && !anyStats) {
            anyStats = true
            totalFiles = 0
        }
        for (lf in listFiles) lf.delete()
        if (cacheActive) {
            if (!wasStopped && !stopped && failedCode < 0 && !(isSsh && sshFailure != null)) {
                val pc = plannedCache
                if (cachePlanned && pc != null) {
                    LeaderCache.save(context, profile.id, pc, profile)
                    // Файлы, пропавшие с сервера, — удаление пользователем: сообщаем связанному
                    // профилю, чтобы он убрал их и из шифрованного архива. Смотрим только папки,
                    // которые синхронизируются сейчас: если папку убрали из источников или пути
                    // поменяли, её архив остаётся как есть.
                    val prev = prevCache
                    if (prev != null) {
                        val names = jobs.map { it.targetArg.trimEnd('/').substringAfterLast('/') }
                        val goneKeys = prev.keys.filter { k -> names.any { k.startsWith("$it/") } }.toSet()
                        LeaderCache.recordGone(context, profile.id, goneKeys, pc.keys)
                    }
                } else {
                    val names = jobs.map { it.targetArg.trimEnd('/').substringAfterLast('/') }
                    LeaderCache.saveWalk(context, profile.id, names, profile.destination, profile)
                }
            } else {
                LeaderCache.clear(context, profile.id)
            }
        }
        return when {
            wasStopped -> {
                finishLog("Остановлено пользователем.")
                SyncOutcome(false, "Остановлено", stopped = true)
            }
            isSsh && sshFailure != null -> {
                finishLog("Ошибка SSH: $sshFailure.")
                SyncOutcome(false, "Ошибка SSH: $sshFailure")
            }
            failedCode >= 0 -> {
                finishLog("Ошибка, код $failedCode.")
                if (isSsh) {
                    SyncOutcome(false, "Ошибка rsync через SSH (код $failedCode)")
                } else SyncOutcome(false, "Ошибка rsync (код $failedCode)")
            }
            else -> {
                val files = if (anyStats) totalFiles else -1
                finishLog(null)
                SyncOutcome(
                    ok = true,
                    message = when {
                        files < 0 -> "Готово"
                        files == 0 -> "Нет изменений"
                        else -> org.rxsync.ui.Fmt.transferred(files).replaceFirstChar { it.lowercase() }
                    },
                    files = files,
                    deleted = totalDeleted,
                    bytes = totalBytes
                )
            }
        }
    }

    /** Удаляет из локальной папки файлы, которых нет в списке файлов на сервере. Возвращает число удалённых. */
    private fun deleteExtraneous(dir: File, prefix: String, keep: Set<String>): Int {
        val list = dir.listFiles() ?: return 0
        var n = 0
        for (f in list) {
            val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
            if (f.isDirectory) {
                n += deleteExtraneous(f, rel, keep)
                if (f.listFiles()?.isEmpty() == true) f.delete()
            } else if (f.isFile && !keep.contains(rel)) {
                if (f.delete()) n++
            }
        }
        return n
    }

    /** Путь модуля rsync-демона не может начинаться с «/»: сначала имя модуля (шары), затем папка. */
    internal fun modulePath(path: String): String = path.trim().trimStart('/')

    internal fun hostPrefix(profile: Profile): String {
        val user = profile.rsyncUser.trim()
        val prefix = if (user.isEmpty()) "" else "$user@"
        return prefix + profile.host.trim() + "::"
    }

    private fun joinPath(base: String, name: String): String =
        base.trim().trimEnd('/') + "/" + name

    /** Имя последней папки пути: "/storage/Download" → "Download", "Backup/Test/APK" → "APK". */
    private fun baseName(path: String): String =
        path.trim().trimEnd('/').substringAfterLast('/').trim()

    private fun toCharsString(chars: CharArray): String = String(chars)

    private fun parseNum(s: String): Long =
        s.replace(",", "").replace(" ", "").trim().toLongOrNull() ?: 0L

    /** "1,234,567" → байты; "10.31G" → байты (двоичные множители, как у rsync). */
    private fun parseSize(token: String): Long {
        val t = token.trim()
        if (t.isEmpty()) return -1L
        var i = 0
        while (i < t.length && (t[i].isDigit() || t[i] == '.' || t[i] == ',')) i++
        val num = t.substring(0, i).replace(",", "").toDoubleOrNull() ?: return -1L
        val unit = t.substring(i).trim().trimEnd('B', 'b').trimEnd('i', 'I')
        val mult = when (unit.firstOrNull()?.uppercaseChar()) {
            'K' -> 1024L
            'M' -> 1024L * 1024
            'G' -> 1024L * 1024 * 1024
            'T' -> 1024L * 1024 * 1024 * 1024
            'P' -> 1024L * 1024 * 1024 * 1024 * 1024
            else -> 1L
        }
        return (num * mult).toLong()
    }
}

/** Записывает итог запуска в профиль (общее для обычного запуска из приложения и расписания). */
fun Profile.applyOutcome(outcome: SyncOutcome) {
    val now = System.currentTimeMillis()
    lastRun = now
    lastOk = outcome.ok
    lastStopped = outcome.stopped
    if (outcome.ok) {
        lastOkRun = now
        if (linkLeaderId.isNotEmpty()) lastOkDest = LinkedRun.key(this)
    }
    lastFiles = outcome.files
    lastDeleted = outcome.deleted
    lastBytes = outcome.bytes
    lastStatus = outcome.message
    // Предупреждение о незашифрованных данных: шифрованный запуск сам сообщает, остались ли
    // открытые файлы; обычный запуск его снимает, если профиль не шифрует с удалением.
    val warn = outcome.plainWarn
    if (warn != null) plainWarn = warn
    else if (!encrypt || !deletePlain) plainWarn = false
}

/**
 * Записывает итог запуска в актуальный профиль из хранилища. Сохранять снимок профиля,
 * взятый в начале запуска, нельзя: пока шла синхронизация, профиль могли отредактировать,
 * и такой снимок стёр бы правки.
 */
fun recordOutcome(profileId: String, outcome: SyncOutcome) {
    ProfileStore.update(profileId) { it.applyOutcome(outcome) }
}
