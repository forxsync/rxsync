package org.rxsync.sync

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Protocol
import org.rxsync.data.Secrets
import org.rxsync.data.SshConfig
import org.rxsync.net.Ssh

/**
 * Один запуск зашифрованной синхронизации: подготовка рабочей папки и журнала,
 * SSH-транспорт (для rsync через SSH), общие действия запуска (журнал, запуск rsync,
 * остановка, итог) и проход по источникам с итогами.
 */
internal class EncryptTask(
    val context: Context,
    val profile: Profile,
    val listener: RsyncRunner.Listener?,
    private val prompt: Ssh.HostKeyPrompt?,
    val key: ByteArray,
    val password: CharArray
) {
    val toServer = profile.direction == Direction.TO_SERVER
    val isSsh = toServer && profile.protocol == Protocol.SSH
    val sources = Links.sources(profile).map { File(it.trimEnd('/')) }
    val work: File = EncryptLocalIndex.workDir(context, profile.id)
    // Памятка о расшифровке — на языке приложения; у архива, созданного раньше, имя может быть прежним.
    val noteFileName = EncryptRunner.noteName(context)
    val stageBase: File
    val tmpDir: File
    var sshRoot: String = "/"

    lateinit var rsync: File
    var transport: SshTransport? = null
    var helperCmd: String? = null
    var daemonPass: CharArray = CharArray(0)

    var totalFiles = 0
    var totalDeleted = 0
    var totalBytes = 0L
    var plainRemoved = 0

    /** Пароль шифрования менялся после прошлой доставки индекса — пересобрать индекс. */
    var pwdChanged: Boolean = false
    /** Файлы, пропавшие с сервера-источника по данным ведущего пары (удалены пользователем). */
    var goneFromServer: Set<String> = emptySet()

    private var logWriter: Writer? = null
    private var logClosed = false

    init {
        // Раскладка архива менялась (0.8.19: «Имя-Encrypted» вместо «Имя/Encrypted», data вместо o):
        // старую рабочую копию выбрасываем, архив на назначении соберётся заново.
        val layoutFile = File(work, "layout")
        if (work.exists() && layoutFile.readTextOrNull() != LAYOUT_VERSION) {
            File(work, "stage").deleteRecursively()
            File(work, "mk").deleteRecursively()
        }
        stageBase = File(work, "stage").also { it.mkdirs() }
        tmpDir = File(work, "tmp").also { it.mkdirs() }
        try {
            layoutFile.writeText(LAYOUT_VERSION)
        } catch (e: Exception) {
            Diag.warn("EncryptRunner", e)
        }
    }

    fun run(): SyncOutcome {
        rsync = Binaries.rsync(context)
            ?: return SyncOutcome(false, context.getString(R.string.rs_err_no_binary))
        // Признак остановки от прошлого запуска снимаем до подготовки (подключение SSH и т. п.).
        RsyncRunner.stoppedIds.remove(profile.id)
        // Журнал пишется по ходу работы, как у обычного запуска.
        openJournal()
        // SSH-транспорт — один на запуск, как в обычной синхронизации.
        sshRoot = if (isSsh) SshConfig.rsync(profile).root else "/"
        setupTransport()?.let { return it }
        // Пароль rsync-демона — только дочернему процессу через окружение.
        daemonPass =
            if (toServer && !isSsh) Secrets.rsyncPassword(context, profile.id) else CharArray(0)

        // «Остановить» нажали, пока шла подготовка: rsync ещё не запускался.
        if (RsyncRunner.stoppedIds.remove(profile.id)) {
            return succeed(stopped = true)
        }
        pwdChanged = Secrets.encPasswordChanged(context, profile.id)
        // Файлы, пропавшие с сервера-источника по данным ведущего пары (удалены пользователем).
        // Список снимается только после успешного прохода целиком.
        goneFromServer =
            if (profile.deletePlain && profile.linkLeaderId.isNotEmpty())
                LeaderCache.pendingGone(context, profile.linkLeaderId)
            else emptySet()
        try {
            for (src in sources) {
                if (wasStopped()) return succeed(stopped = true)
                if (!src.isDirectory) {
                    writeLog(context.getString(R.string.enc_log_no_source, src.absolutePath))
                    continue
                }
                EncryptSourcePass.run(this, src)?.let { return it }
            }
            if (pwdChanged) Secrets.clearEncPasswordChanged(context, profile.id)
            if (profile.deletePlain && profile.linkLeaderId.isNotEmpty()) {
                LeaderCache.clearGone(context, profile.linkLeaderId)
            }
            return succeed()
        } catch (e: Exception) {
            writeLog(context.getString(R.string.rs_log_failure, e.message ?: e.javaClass.simpleName))
            return fail(context.getString(R.string.enc_err_encrypt, e.message ?: e.javaClass.simpleName))
        }
    }

    /** Открывает журнал профиля; ошибка записи запуск не прерывает. */
    private fun openJournal() {
        val logFile = RsyncRunner.logFile(context, profile.id)
        logWriter = try {
            BufferedWriter(OutputStreamWriter(FileOutputStream(logFile, false), "UTF-8"))
        } catch (e: Exception) {
            null
        }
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

    /** Открывает SSH-транспорт для rsync через SSH; не null — запуск надо закончить этим итогом. */
    private fun setupTransport(): SyncOutcome? {
        if (!isSsh) return null
        if (prompt == null) {
            finishLog(context.getString(R.string.rs_log_ssh_no))
            return SyncOutcome(false, context.getString(R.string.ssh_err))
        }
        val helper = Binaries.sshHelper(context)
        if (helper == null) {
            finishLog(context.getString(R.string.rs_log_helper_fail))
            return SyncOutcome(false, context.getString(R.string.rs_err_no_helper))
        }
        return try {
            val tr = SshTransport(context, profile, prompt, ::writeLog)
            tr.start()
            transport = tr
            RsyncRunner.transports[profile.id] = tr
            helperCmd = tr.helperCommand(helper)
            null
        } catch (e: Exception) {
            val msg = Ssh.trimMsg(e.message ?: context.getString(R.string.ssh_err))
            writeLog(context.getString(R.string.enc_log_ssh, msg))
            finishLog(context.getString(R.string.rs_log_error, "$msg."))
            SyncOutcome(false, context.getString(R.string.rs_err_ssh, msg))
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

    fun succeed(stopped: Boolean = false): SyncOutcome {
        val warn = profile.deletePlain && ArchiveFs.hasPlain(sources)
        // Ведущему пары — сколько незашифрованных файлов удалено на устройстве (для плашки).
        updateLeaderPlainDeleted(if (profile.deletePlain && !stopped) plainRemoved else 0)
        closeTransport()
        KeystoreSecret.wipe(daemonPass)
        if (stopped) finishLog(context.getString(R.string.rs_stopped))
        else {
            val message = when {
                totalFiles == 0 && totalDeleted == 0 -> context.getString(R.string.rs_no_changes)
                totalFiles == 0 -> org.rxsync.ui.Fmt.deletedLower(context, totalDeleted)
                totalDeleted > 0 -> org.rxsync.ui.Fmt.encrypted(context, totalFiles).replaceFirstChar { it.lowercase() } +
                    " · " + org.rxsync.ui.Fmt.deletedLower(context, totalDeleted)
                else -> org.rxsync.ui.Fmt.encrypted(context, totalFiles)
            }
            finishLog(null)
            return SyncOutcome(
                true, message, files = totalFiles, deleted = totalDeleted, bytes = totalBytes, plainWarn = warn
            )
        }
        return SyncOutcome(false, context.getString(R.string.card_plate_stopped), stopped = true, plainWarn = warn)
    }

    companion object {
        /** Архив источника «Имя» лежит рядом с его папкой: «<назначение>/Имя-Encrypted». */
        const val ARCHIVE_SUFFIX = "-Encrypted"
        /** Папка объектов внутри архива. */
        const val DATA_DIR = "data"
        /** Версия раскладки архива в рабочей папке; при смене старая рабочая копия удаляется. */
        const val LAYOUT_VERSION = "2"
        const val SAFE_AGE_MS = 60L * 60 * 1000
        const val NOTE_VERSION = "1"
    }
}

/** Текст файла или null, если файла нет или он не читается. */
internal fun File.readTextOrNull(): String? = try {
    if (exists()) readText() else null
} catch (e: Exception) {
    null
}
