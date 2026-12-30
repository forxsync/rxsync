package org.rxsync.sync

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.net.Ssh

/**
 * Запуск rsync по профилю: локально, через rsync-демон (порт, логин, пароль) и через
 * rsync SSH. Здесь — общее состояние запусков (занятые профили, процессы, транспорты
 * SSH, отметки остановки) и открытый интерфейс; сам запуск — в [RsyncRun], расчёт по
 * профилю — в [RsyncProfile].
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
    ): List<String> = RsyncProfile.buildArgs(rsyncPath, profile, source, target, extra)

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

    /** Один запуск синхронизации по профилю (см. [RsyncRun.run]). */
    fun run(
        context: Context,
        profile: Profile,
        listener: Listener?,
        prompt: Ssh.HostKeyPrompt? = null
    ): SyncOutcome = RsyncRun.run(context, profile, listener, prompt)
}
