package org.rxsync.sync

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.net.Ssh

/** Запуск rsync по профилю: локально, через rsync-демон (порт, логин, пароль) и через rsync SSH. */
object RsyncRunner {

    interface Listener {
        fun onProgress(percent: Int, speed: String, eta: String, bytes: Long)
    }

    class Job(val sourceArg: String, val targetArg: String, val destPath: String = "") {
        val label: String get() = "$sourceArg → $targetArg"
    }

    internal val running = ConcurrentHashMap<String, Process>()

    private val busy = ConcurrentHashMap.newKeySet<String>()

    internal val transports = ConcurrentHashMap<String, SshTransport>()

    internal val stoppedIds = java.util.Collections.synchronizedSet(HashSet<String>())

    fun isRunning(profileId: String): Boolean = busy.contains(profileId) || running.containsKey(profileId)

    fun isBusy(profileId: String): Boolean = busy.contains(profileId)

    fun claim(profileId: String): Boolean = busy.add(profileId)

    fun release(profileId: String) {
        busy.remove(profileId)
    }

    fun stop(profileId: String) {
        stoppedIds.add(profileId)
        running.remove(profileId)?.destroy()
        transports[profileId]?.close()
    }

    fun logFile(context: Context, profileId: String) =
        File(context.filesDir, "log_$profileId.txt")

    /** Журнал предпросмотра: не затирает журнал последнего запуска профиля. */
    fun previewLogFile(context: Context, profileId: String) =
        File(context.filesDir, "preview_$profileId.txt")

    /** Короткая запись в конец журнала профиля, не стирая прошлый запуск: так отмечается
     * пропущенный запуск (например, по расписанию не по Wi-Fi). */
    fun appendNote(context: Context, profileId: String, text: String) {
        try {
            logFile(context, profileId).appendText(text + "\n")
        } catch (e: Exception) {
            Diag.warn("RsyncRunner", e)
        }
    }

    fun buildArgs(
        rsyncPath: String,
        profile: Profile,
        source: String,
        target: String,
        extra: List<String> = emptyList(),
        now: Long = System.currentTimeMillis(),
        backupDir: String? = null
    ): List<String> = RsyncProfile.buildArgs(rsyncPath, profile, source, target, extra, now, backupDir)

    /** Разбивает профиль на отдельные запуски: по одному на каждую папку источника. */
    fun jobs(profile: Profile): List<Job> = RsyncProfile.jobs(profile)

    /** Спецификация удалённого пути для rsync через SSH (см. [RsyncProfile.remoteSpec]). */
    internal fun remoteSpec(profile: Profile, root: String, canonical: String, trailing: Boolean): String? =
        RsyncProfile.remoteSpec(profile, root, canonical, trailing)

    /** Настроен ли rsync-демон: при входе по логину нужен сохранённый пароль, анонимный — без него. */
    fun daemonReady(context: Context, profile: Profile): Boolean = RsyncProfile.daemonReady(context, profile)

    /** Настроена ли сетевая синхронизация настолько, чтобы показывать метку протокола на карточке. */
    fun configured(context: Context, profile: Profile): Boolean = RsyncProfile.configured(context, profile)

    /** Проверка заполненности профиля: null — всё готово, иначе причина, почему запуск невозможен. */
    fun validate(context: Context, profile: Profile): String? = RsyncProfile.validate(context, profile)

    fun run(
        context: Context,
        profile: Profile,
        listener: Listener?,
        prompt: Ssh.HostKeyPrompt? = null
    ): SyncOutcome = RsyncRun.run(context, profile, listener, prompt)

    /** Предпросмотр: rsync с пробным запуском (-n) сообщает, что передал бы и удалил. */
    fun preview(
        context: Context,
        profile: Profile,
        prompt: Ssh.HostKeyPrompt? = null
    ): SyncOutcome = RsyncRun.run(context, profile, null, prompt, preview = true)
}
