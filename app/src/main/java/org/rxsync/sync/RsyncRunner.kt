package org.rxsync.sync

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.HostSpec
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
import org.rxsync.app.R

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
        } catch (e: Exception) {
            Diag.warn("RsyncRunner", e)
        }
    }

    /** Собирает команду rsync для одного источника (расчёт — в [RsyncArgs]). */
    fun buildArgs(
        rsyncPath: String,
        profile: Profile,
        source: String,
        target: String,
        extra: List<String> = emptyList()
    ): List<String> = RsyncArgs.buildArgs(rsyncPath, profile, source, target, extra)

    /** Разбивает профиль на отдельные запуски: по одному на каждую папку источника. */
    fun jobs(profile: Profile): List<Job> {
        val remote = profile.direction != Direction.LOCAL
        val fromServer = profile.direction == Direction.FROM_SERVER
        val ssh = remote && profile.protocol == Protocol.SSH
        val root = if (ssh) SshConfig.rsync(profile).root else "/"
        val prefix = RsyncArgs.hostPrefix(profile)
        val out = ArrayList<Job>()
        for (s in Links.sources(profile)) {
            val name = if (ssh) SshPaths.name(s) else ArchivePaths.baseName(s)
            val src = if (fromServer) {
                if (ssh) {
                    remoteSpec(profile, root, s, true) ?: return emptyList()
                } else {
                    prefix + RsyncArgs.modulePath(s).trimEnd('/') + "/"
                }
            } else {
                s.trimEnd('/') + "/"
            }
            val dstPath = SshPaths.child(profile.destination, name)
            val dst = if (remote && !fromServer) {
                if (ssh) {
                    remoteSpec(profile, root, dstPath, true) ?: return emptyList()
                } else {
                    prefix + RsyncArgs.modulePath(dstPath) + "/"
                }
            } else {
                dstPath + "/"
            }
            out.add(Job(src, dst))
        }
        return out
    }

    /**
     * Спецификация удалённого пути для rsync через SSH: «host:/путь» от корня rsync-подключения.
     * IPv6-адрес — в квадратных скобках, иначе rsync обрежет его на первом двоеточии.
     */
    internal fun remoteSpec(profile: Profile, root: String, canonical: String, trailing: Boolean): String? {
        val rel = SshPaths.canonicalToRsync(root, canonical) ?: return null
        val spec = HostSpec.rsync(profile.host) + ":" + rel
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
        val avail = RsyncRules.Availability(
            hasRsyncPassword = Secrets.hasRsyncPassword(context, profile.id),
            hasEncKey = Secrets.hasEncKey(context, profile.id),
            hasEncPassword = Secrets.hasEncPassword(context, profile.id),
            hasSshPassword = SshConfig.hasPassword(context, profile, SshConfig.rsync(profile)),
            hasSshKey = SshConfig.rsync(profile).keyId.let { it.isNotEmpty() && SshKeys.get(context, it) != null }
        )
        val problem = RsyncRules.firstProblem(profile, avail) ?: return null
        return when (problem.error) {
            RsyncRules.Error.FOLLOWER_DEST -> context.getString(R.string.rs_err_follower_dest)
            RsyncRules.Error.NO_SOURCE -> context.getString(R.string.rs_err_no_source)
            RsyncRules.Error.NO_DEST -> context.getString(R.string.rs_err_no_dest)
            RsyncRules.Error.NO_HOST -> context.getString(R.string.rs_err_no_host)
            RsyncRules.Error.NO_RSYNC_PASS -> context.getString(R.string.rs_err_no_rsync_pass)
            RsyncRules.Error.SOURCE_SLASH -> context.getString(R.string.rs_err_source_slash)
            RsyncRules.Error.DEST_SLASH -> context.getString(R.string.rs_err_dest_slash)
            RsyncRules.Error.SOURCE_NAME -> context.getString(R.string.rs_err_source_name)
            RsyncRules.Error.ENCRYPT_DIRECTION -> context.getString(R.string.rs_err_encrypt_direction)
            RsyncRules.Error.NO_ENC_PASS -> context.getString(R.string.rs_err_no_enc_pass)
            RsyncRules.Error.NO_SSH_USER -> context.getString(R.string.rs_err_no_ssh_user)
            RsyncRules.Error.NO_SSH_PASS -> context.getString(R.string.rs_err_no_ssh_pass)
            RsyncRules.Error.NO_KEY -> context.getString(R.string.rs_err_no_key)
            RsyncRules.Error.KEY_MISSING -> context.getString(R.string.rs_err_key_missing)
            RsyncRules.Error.PATH_OUTSIDE -> context.getString(R.string.rs_err_path_outside, problem.arg)
        }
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
            val text = context.getString(R.string.rs_log_not_possible, problem)
            try {
                logFile(context, profile.id).writeText(text + "\n")
            } catch (e: Exception) {
                Diag.warn("RsyncRunner", e)
            }
            return SyncOutcome(false, context.getString(R.string.rs_err_configure, problem))
        }
        // Шифрованный (транзитный) запуск идёт своим путём: данные шифруются на устройстве.
        if (profile.encrypt) {
            return EncryptRunner.run(context, profile, listener, prompt)
        }
        val rsync = Binaries.rsync(context)
            ?: return SyncOutcome(false, context.getString(R.string.rs_err_no_binary))

        // Назначение на устройстве создаём заранее, чтобы rsync положил папки внутрь него.
        if (profile.direction != Direction.TO_SERVER) {
            try {
                File(profile.destination).mkdirs()
            } catch (e: Exception) {
                Diag.warn("RsyncRunner", e)
            }
        }

        val jobs = jobs(profile)
        if (jobs.isEmpty()) return SyncOutcome(false, context.getString(R.string.rs_err_source))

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
        } catch (e: Exception) {
            Diag.warn("RsyncRunner", e)
        }
        fun writeLog(line: String) {
            if (line.isBlank()) return
            try {
                logWriter?.write(line)
                logWriter?.write("\n")
                logWriter?.flush()
            } catch (e: Exception) {
                Diag.warn("RsyncRunner", e)
            }
        }
        fun finishLog(error: String?) {
            try {
                writeLog(
                    when {
                        error == null -> context.getString(R.string.rs_done_ok)
                        else -> error
                    }
                )
                logWriter?.close()
            } catch (e: Exception) {
                Diag.warn("RsyncRunner", e)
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
                writeLog(context.getString(R.string.rs_log_no_prompt))
                finishLog(context.getString(R.string.rs_log_ssh_no))
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
                return SyncOutcome(false, context.getString(R.string.ssh_err))
            }
            val helper = Binaries.sshHelper(context)
            if (helper == null) {
                writeLog(context.getString(R.string.rs_log_no_helper))
                finishLog(context.getString(R.string.rs_log_helper_fail))
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
                return SyncOutcome(false, context.getString(R.string.rs_err_no_helper))
            }
            try {
                val tr = SshTransport(context, profile, p, ::writeLog)
                tr.start()
                transport = tr
                transports[profile.id] = tr
                helperCmd = tr.helperCommand(helper)
            } catch (e: Exception) {
                val msg = Ssh.trimMsg(e.message ?: context.getString(R.string.ssh_err))
                writeLog("SSH: $msg")
                finishLog(context.getString(R.string.rs_log_error, "$msg."))
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
                return SyncOutcome(false, context.getString(R.string.rs_err_ssh, msg))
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
            finishLog(context.getString(R.string.rs_stopped))
            return SyncOutcome(false, context.getString(R.string.card_plate_stopped), stopped = true)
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
                        writeLog(context.getString(R.string.rs_log_list_server, job.sourceArg))
                        val process = RsyncProcess.start(
                            listArgs,
                            context.filesDir,
                            if (pass.isNotEmpty()) toCharsString(pass) else null
                        )
                        running[profile.id] = process
                        val serverFiles = HashMap<String, LeaderCache.Item>()
                        RsyncProcess.readLines(process, { stoppedIds.contains(profile.id) }) { line ->
                            val e = LeaderCache.parseListLine(line)
                            if (e == null) {
                                writeLog(line)
                                return@readLines
                            }
                            if (e.isDir) return@readLines
                            serverFiles[e.path] = LeaderCache.Item(e.size, e.mtimeSec)
                        }
                        val listCode = process.waitFor()
                        running.remove(profile.id)
                        if (stoppedIds.contains(profile.id)) {
                            failed = true
                            break
                        }
                        if (listCode != 0) {
                            writeLog(context.getString(R.string.rs_log_list_failed, listCode))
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
                            writeLog(context.getString(R.string.rs_log_newline_skipped, skippedNewline))
                        }
                        if (delEnabled) {
                            val localDir = File(profile.destination, name)
                            plannedDeleted += RsyncArgs.deleteExtraneous(localDir, "", serverFiles.keys)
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
                writeLog(context.getString(R.string.rs_log_command, args.joinToString(" ").let { if (isSsh && helperCmd != null) it.replace(helperCmd!!, "<helper>") else it }))

                val process = RsyncProcess.start(
                    args,
                    context.filesDir,
                    if (pass.isNotEmpty()) toCharsString(pass) else null
                )
                running[profile.id] = process

                var files = -1
                var deleted = 0
                var bytes = -1L
                // При остановке процесс убивается, и чтение обрывается — это нормально.
                RsyncProcess.readLines(process, { stoppedIds.contains(profile.id) }) { line ->
                    val progress = progressPattern.matchEntire(line)
                    if (progress != null) {
                        val pct = progress.groupValues[2].toIntOrNull() ?: 0
                        val overall = ((index * 100 + pct) / maxOf(planJobs.size, 1)).coerceIn(0, 100)
                        val speed = progress.groupValues[3].replace(" ", "")
                        val eta = progress.groupValues[4]
                        val done = RsyncArgs.parseSize(progress.groupValues[1])
                        listener?.onProgress(overall, speed, eta, done)
                    } else {
                        // Старый rsync-демон (протокол < 31) не сообщает «Number of deleted files»:
                        // тогда считаем удалённые файлы по строкам «deleting …» (папки — со «/»).
                        if (line.startsWith("deleting ") && !line.endsWith("/")) deleted++
                        statFilesPattern.find(line)?.let { files = RsyncArgs.parseNum(it.groupValues[1]).toInt() }
                        statDeletedPattern.find(line)?.let {
                            val n = RsyncArgs.parseNum(it.groupValues[1]).toInt()
                            if (n > deleted) deleted = n
                        }
                        statSizePattern.find(line)?.let { bytes = RsyncArgs.parseNum(it.groupValues[1]) }
                        writeLog(line)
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
                finishLog(context.getString(R.string.rs_stopped))
                return SyncOutcome(false, context.getString(R.string.card_plate_stopped), stopped = true)
            }
            val failure = e.message ?: e.javaClass.simpleName
            writeLog(context.getString(R.string.rs_log_failure, failure))
            finishLog(context.getString(R.string.rs_log_error, "$failure."))
            return SyncOutcome(false, context.getString(R.string.rs_err_start, failure))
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
                finishLog(context.getString(R.string.rs_stopped))
                SyncOutcome(false, context.getString(R.string.card_plate_stopped), stopped = true)
            }
            isSsh && sshFailure != null -> {
                finishLog(context.getString(R.string.rs_err_ssh, "$sshFailure."))
                SyncOutcome(false, context.getString(R.string.rs_err_ssh, sshFailure))
            }
            failedCode >= 0 -> {
                finishLog(context.getString(R.string.rs_log_code, failedCode))
                if (isSsh) {
                    SyncOutcome(false, context.getString(R.string.rs_err_rsync_ssh_code, failedCode))
                } else SyncOutcome(false, context.getString(R.string.rs_err_rsync_code, failedCode))
            }
            else -> {
                val files = if (anyStats) totalFiles else -1
                finishLog(null)
                SyncOutcome(
                    ok = true,
                    message = when {
                        files < 0 -> context.getString(R.string.common_done)
                        files == 0 && totalDeleted > 0 -> org.rxsync.ui.Fmt.deletedLower(context, totalDeleted)
                        files == 0 -> context.getString(R.string.rs_no_changes)
                        totalDeleted > 0 ->
                            org.rxsync.ui.Fmt.transferred(context, files).replaceFirstChar { it.lowercase() } +
                                " · " + org.rxsync.ui.Fmt.deletedLower(context, totalDeleted)
                        else -> org.rxsync.ui.Fmt.transferred(context, files).replaceFirstChar { it.lowercase() }
                    },
                    files = files,
                    deleted = totalDeleted,
                    bytes = totalBytes
                )
            }
        }
    }

    private fun toCharsString(chars: CharArray): String = String(chars)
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
