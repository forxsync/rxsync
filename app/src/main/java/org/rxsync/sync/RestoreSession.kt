package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.app.R
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshConfig
import org.rxsync.net.Ssh
import org.rxsync.util.Io

/**
 * Сессия доступа к архиву профиля: индекс `.rxsync-index`, объекты из `data/` и листинг
 * папок — на устройстве (направление «Только на устройстве») или на сервере профиля
 * (rsync-демон или rsync через SSH). Для удалённого назначения держит SSH-транспорт,
 * пока открыта. Потокобезопасностью не занимается: вызывать из одного рабочего потока.
 */
class RestoreSession(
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
                if (prompt == null) throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_ssh_no))
                if (helper == null) throw RestoreRunner.RestoreError(context.getString(R.string.rs_err_no_helper))
                try {
                    val tr = SshTransport(context, profile, prompt, log)
                    tr.start()
                    transport = tr
                    RsyncRunner.transports[profile.id] = tr
                    helperCmd = tr.helperCommand(helper)
                } catch (e: Exception) {
                    throw RestoreRunner.RestoreError(context.getString(R.string.rs_err_ssh, Ssh.trimMsg(e.message ?: context.getString(R.string.rr_err_connect))))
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
        val bin = rsyncBin ?: throw RestoreRunner.RestoreError(context.getString(R.string.rs_err_no_binary))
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
    fun readIndex(archiveDir: String): RestoreRunner.IndexFile? {
        val idxPath = "$archiveDir/${RestoreRunner.INDEX_NAME}"
        if (local) {
            val f = File(idxPath)
            if (!f.isFile || f.length() > ArchiveFs.MAX_INDEX_BYTES) return null
            return try {
                RestoreRunner.IndexFile(f.readBytes(), f.lastModified())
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
                return RestoreRunner.IndexFile(tmp.readBytes(), tmp.lastModified())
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
        val path = "$archiveDir/${RestoreRunner.DATA_DIR}/$obj"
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
        if (local) throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_no_server))
        val dir = destPath.trim().trimEnd('/')
        if (dir.isEmpty()) throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_no_server_dir))
        val destSpec = remoteSpec("$dir/", true)
            ?: throw RestoreRunner.RestoreError(context.getString(R.string.rs_err_path_outside, dir))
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
        if (code != 0) throw RestoreRunner.RestoreError(context.getString(R.string.rr_err_rsync_code, code))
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
