package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.app.R
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.data.Secrets
import org.rxsync.net.Ssh
import org.rxsync.ops.TrashSite

/** Один запуск синхронизации по профилю: проверка, журнал, запуск rsync по источникам и итог [SyncOutcome]. */
internal object RsyncRun {

    fun run(
        context: Context,
        profile: Profile,
        listener: RsyncRunner.Listener?,
        prompt: Ssh.HostKeyPrompt?,
        preview: Boolean = false
    ): SyncOutcome {
        // Снимаем признак остановки от прошлого запуска до всякой подготовки: «Остановить»,
        // нажатое во время подключения, должно остаться в силе, а не стёрться.
        RsyncRunner.stoppedIds.remove(profile.id)
        val problem = RsyncRunner.validate(context, profile)
        if (problem != null) {
            val text = context.getString(R.string.rs_log_not_possible, problem)
            try {
                RsyncRunner.logFile(context, profile.id).writeText(text + "\n")
            } catch (e: Exception) {
                Diag.warn("RsyncRunner", e)
            }
            return SyncOutcome(false, context.getString(R.string.rs_err_configure, problem))
        }
        // Шифрованный (транзитный) запуск идёт своим путём: данные шифруются на устройстве.
        if (profile.encrypt) {
            if (preview) return SyncOutcome(false, context.getString(R.string.preview_enc_unavailable))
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

        val jobs = RsyncRunner.jobs(profile)
        if (jobs.isEmpty()) return SyncOutcome(false, context.getString(R.string.rs_err_source))

        val isSsh = profile.direction != Direction.LOCAL && profile.protocol == Protocol.SSH

        // Пароль демона передаётся только дочернему процессу rsync через его окружение;
        // нашу копию (массив символов) затираем после всех запусков. В режиме SSH его нет.
        val pass: CharArray =
            if (profile.direction != Direction.LOCAL && !isSsh) Secrets.rsyncPassword(context, profile.id)
            else CharArray(0)

        // Журнал пишется на диск по ходу работы, чтобы его можно было смотреть во время синхронизации.
        // Предпросмотр пишет свой журнал: журнал последнего запуска профиля остаётся цел.
        val journal = RsyncJournal(
            context,
            if (preview) RsyncRunner.previewLogFile(context, profile.id) else RsyncRunner.logFile(context, profile.id)
        )

        var totalFiles = 0
        var anyStats = false
        var totalDeleted = 0
        var totalBytes = 0L
        var failedCode = -1
        var mkdirMissing = false
        var stopped = false

        // SSH-транспорт для rsync через SSH: один на весь запуск (все источники).
        var transport: SshTransport? = null
        var helperCmd: String? = null
        if (isSsh) {
            val p = prompt
            if (p == null) {
                journal.write(context.getString(R.string.rs_log_no_prompt))
                journal.finish(context.getString(R.string.rs_log_ssh_no))
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
                return SyncOutcome(false, context.getString(R.string.ssh_err))
            }
            val helper = Binaries.sshHelper(context)
            if (helper == null) {
                journal.write(context.getString(R.string.rs_log_no_helper))
                journal.finish(context.getString(R.string.rs_log_helper_fail))
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
                return SyncOutcome(false, context.getString(R.string.rs_err_no_helper))
            }
            try {
                val tr = SshTransport(context, profile, p, journal::write)
                tr.start()
                transport = tr
                RsyncRunner.transports[profile.id] = tr
                helperCmd = tr.helperCommand(helper)
            } catch (e: Exception) {
                val msg = Ssh.trimMsg(e.message ?: context.getString(R.string.ssh_err))
                journal.write("SSH: $msg")
                journal.finish(context.getString(R.string.rs_log_error, "$msg."))
                org.rxsync.crypto.KeystoreSecret.wipe(pass)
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

        // «Остановить» нажали, пока шло подключение SSH: процессы rsync ещё не запускались.
        if (RsyncRunner.stoppedIds.remove(profile.id)) {
            closeTransport()
            org.rxsync.crypto.KeystoreSecret.wipe(pass)
            journal.finish(context.getString(R.string.rs_stopped))
            return SyncOutcome(false, context.getString(R.string.card_plate_stopped), stopped = true)
        }

        // План выборки по списку файлов у связанного профиля (см. RsyncCachePlan).
        val cachePlan = RsyncCachePlan.Plan(jobs)
        try {
            if (!preview) RsyncCachePlan.fill(cachePlan, context, profile, rsync, jobs, isSsh, helperCmd, pass, journal)
            for ((index, pair) in cachePlan.jobs.withIndex()) {
                val job = pair.first
                val fromList = pair.second
                if (RsyncRunner.stoppedIds.contains(profile.id)) {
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
                // Предпросмотр: rsync только сообщает, что сделал бы, данные не меняются.
                if (preview) extra.add("-n")
                val runProfile = if (fromList != null) {
                    profile.copy(options = profile.options.filter { it != "--delete" }, optionsSet = true)
                } else profile
                val now = System.currentTimeMillis()
                val args = RsyncProfile.buildArgs(
                    rsync.absolutePath, runProfile, job.sourceArg, job.targetArg, extra, now,
                    TrashSite.backupDir(context, runProfile, job.destPath, now)
                )
                journal.write("=== ${index + 1}/${cachePlan.jobs.size}: ${job.sourceArg} → ${job.targetArg} ===")
                journal.write(context.getString(R.string.rs_log_command, args.joinToString(" ").let { if (isSsh && helperCmd != null) it.replace(helperCmd!!, "<helper>") else it }))

                val process = RsyncProcess.start(
                    args,
                    context.filesDir,
                    if (pass.isNotEmpty()) String(pass) else null
                )
                RsyncRunner.running[profile.id] = process

                var files = -1
                var deleted = 0
                var bytes = -1L
                // При остановке процесс убивается, и чтение обрывается — это нормально.
                RsyncProcess.readLines(process, { RsyncRunner.stoppedIds.contains(profile.id) }) { line ->
                    val progress = RsyncProgress.parse(line)
                    if (progress != null) {
                        val overall = ((index * 100 + progress.percent) / maxOf(cachePlan.jobs.size, 1)).coerceIn(0, 100)
                        listener?.onProgress(overall, progress.speed, progress.eta, progress.done)
                    } else {
                        // Старый rsync-демон (протокол < 31) не сообщает «Number of deleted files»:
                        // тогда считаем удалённые файлы по строкам «deleting …» (папки — со «/»).
                        if (line.startsWith("deleting ") && !line.endsWith("/")) deleted++
                        RsyncProgress.statFiles(line)?.let { files = it }
                        RsyncProgress.statDeleted(line)?.let {
                            if (it > deleted) deleted = it
                        }
                        RsyncProgress.statSize(line)?.let { bytes = it }
                        if (RsyncArgs.mkdirMissing(line)) mkdirMissing = true
                        journal.write(line)
                    }
                }
                val code = try {
                    process.waitFor()
                } catch (e: InterruptedException) {
                    process.destroy()
                    -1
                }
                RsyncRunner.running.remove(profile.id)
                if (RsyncRunner.stoppedIds.contains(profile.id)) {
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
            RsyncRunner.running.remove(profile.id)
            val wasStopped = RsyncRunner.stoppedIds.remove(profile.id)
            for (lf in cachePlan.listFiles) lf.delete()
            if (cachePlan.active) LeaderCache.clear(context, profile.id)
            closeTransport()
            org.rxsync.crypto.KeystoreSecret.wipe(pass)
            if (wasStopped) {
                journal.finish(context.getString(R.string.rs_stopped))
                return SyncOutcome(false, context.getString(R.string.card_plate_stopped), stopped = true)
            }
            val failure = e.message ?: e.javaClass.simpleName
            journal.write(context.getString(R.string.rs_log_failure, failure))
            journal.finish(context.getString(R.string.rs_log_error, "$failure."))
            return SyncOutcome(false, context.getString(R.string.rs_err_start, failure))
        }

        val sshFailure = transport?.failure
        if (transport != null) {
            transport!!.awaitWorkers(5000)
            closeTransport()
        }
        org.rxsync.crypto.KeystoreSecret.wipe(pass)
        RsyncRunner.running.remove(profile.id)
        val wasStopped = stopped || RsyncRunner.stoppedIds.remove(profile.id)
        totalDeleted += cachePlan.deleted
        if (cachePlan.planned && !anyStats) {
            anyStats = true
            totalFiles = 0
        }
        for (lf in cachePlan.listFiles) lf.delete()
        if (!preview) {
            RsyncCachePlan.save(
                cachePlan, context, profile, jobs, wasStopped, stopped, failedCode, isSsh, sshFailure
            )
        }
        if (preview && !wasStopped && failedCode < 0 && !(isSsh && sshFailure != null)) {
            journal.finish(null)
            return SyncOutcome(
                ok = true,
                message = context.getString(R.string.preview_done),
                files = if (anyStats) totalFiles else -1,
                deleted = totalDeleted,
                bytes = totalBytes
            )
        }
        return when {
            wasStopped -> {
                journal.finish(context.getString(R.string.rs_stopped))
                SyncOutcome(false, context.getString(R.string.card_plate_stopped), stopped = true)
            }
            isSsh && sshFailure != null -> {
                journal.finish(context.getString(R.string.rs_err_ssh, "$sshFailure."))
                SyncOutcome(false, context.getString(R.string.rs_err_ssh, sshFailure))
            }
            failedCode >= 0 -> {
                // Код 11 (ошибка ввода-вывода) и жалоба rsync на mkdir: вложенной папки
                // назначения на сервере нет. rsync создаёт только последнюю папку, поэтому
                // вместо непонятного кода показываем, что нужно сделать.
                val noParent = mkdirMissing && failedCode == 11
                if (noParent) journal.write(context.getString(R.string.rs_err_rsync_mkdir))
                journal.finish(context.getString(R.string.rs_log_code, failedCode))
                if (noParent) {
                    SyncOutcome(false, context.getString(R.string.rs_err_rsync_mkdir))
                } else if (isSsh) {
                    SyncOutcome(false, context.getString(R.string.rs_err_rsync_ssh_code, failedCode))
                } else SyncOutcome(false, context.getString(R.string.rs_err_rsync_code, failedCode))
            }
            else -> {
                val files = if (anyStats) totalFiles else -1
                journal.finish(null)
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
}
