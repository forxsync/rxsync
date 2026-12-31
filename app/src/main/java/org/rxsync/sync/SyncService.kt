package org.rxsync.sync

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import org.rxsync.data.AppSettings
import org.rxsync.data.Diag
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.net.Ssh
import org.rxsync.ui.Notifier
import org.rxsync.app.R

/**
 * Фоновая синхронизация по расписанию: запускает профили по очереди без открытого
 * приложения. Пока идёт работа, в шторке висит уведомление (этого требует Android
 * для фоновой службы); итог каждого профиля приходит обычным уведомлением и пишется
 * в его журнал.
 */
class SyncService : Service() {

    /** Очередь профилей и номер последнего запуска: что запускать и когда останавливаться. */
    private val queue = SyncQueue()

    /** Профиль, который сейчас выполняется в очереди (для остановки по [onTimeout]). */
    @Volatile
    private var currentId: String? = null

    /** Ведущий пары, чей ведомый сейчас в очереди, и его итог — для общего уведомления. */
    private var pairLeader: Profile? = null
    private var pairLeaderOutcome: SyncOutcome? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ids = intent?.getStringArrayListExtra(EXTRA_IDS).orEmpty()
        val firedAt = intent?.getLongExtra(EXTRA_FIRED_AT, 0L) ?: 0L
        // Добавление в очередь и запуск потока — под одной блокировкой с workLoop
        // (внутри SyncQueue): иначе профиль, добавленный в момент остановки, мог потеряться.
        val startWorker = queue.start(ids, startId)
        val foreground = try {
            startForeground(FG_ID, Notifier.foreground(this, getString(R.string.profile_schedule_title)))
            true
        } catch (e: Exception) {
            Diag.warn("SyncService", e)
            false
        }
        if (foreground && firedAt > 0) {
            // Запуск по расписанию состоялся: время срабатывания отмечает служба — только
            // она знает, что передний план действительно включился.
            AppSettings.setScheduleLastFire(this, firedAt)
            AppSettings.setScheduleRetryCount(this, 0)
        }
        if (!foreground && startWorker) {
            // Без уведомления фоновая служба не имеет права работать: система
            // останавливает её и завершает приложение. Синхронизацию не запускаем,
            // снимаем отметку о работе, пишем причину в журнал профилей и останавливаемся.
            queue.clearWorking()
            onForegroundFailed(ids)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (startWorker) {
            Thread { work() }.start()
        } else if (queue.isEmpty()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    /**
     * Передний план не включился: причина — в журнал каждого профиля и уведомлением,
     * повтор — как при отказе запуска из фона (время запуска не отмечалось).
     */
    private fun onForegroundFailed(ids: List<String>) {
        val text = getString(R.string.schedule_fg_failed_note)
        for (id in ids) {
            RsyncRunner.appendNote(this, id, text)
            ProfileStore.get(id)?.let { Notifier.blocked(this, it, text) }
        }
        val attempts = AppSettings.scheduleRetryCount(this) + 1
        AppSettings.setScheduleRetryCount(this, attempts)
        if (SyncStart.shouldRetry(attempts)) {
            ScheduleAlarm.scheduleRetry(this, System.currentTimeMillis() + SyncStart.RETRY_DELAY_MS)
        }
    }

    private fun work() {
        // Пока идёт работа, не даём процессору засыпать: иначе в спящем режиме
        // длинная синхронизация идёт медленно или упирается в таймауты.
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wake = try {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rxsync:schedule")
        } catch (e: Exception) {
            null
        }
        try {
            try {
                wake?.acquire(WAKE_TIMEOUT_MS)
            } catch (ignored: Exception) {
                // Блокировка не получена — работаем без неё.
            }
            workLoop()
        } finally {
            try {
                if (wake != null && wake.isHeld) wake.release()
            } catch (ignored: Exception) {
                // Снятие блокировки: она могла быть уже снята.
            }
        }
    }

    private fun workLoop() {
        while (true) {
            val id = queue.poll()
            if (id == null) {
                val stopId = queue.finishIfEmpty() ?: continue
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } catch (ignored: Exception) {
                    // Служба уже остановлена системой.
                }
                // stopSelf с номером последнего запуска: если в это время пришёл новый
                // onStartCommand, служба не останавливается и новый профиль не теряется.
                stopSelf(stopId)
                return
            }
            ProfileStore.init(this)
            val profile = ProfileStore.get(id) ?: continue
            // Профиль мог уже идти вручную или в батче — тогда пропускаем.
            if (!RsyncRunner.claim(id)) {
                // Пропущенный ведомый: пара осталась без общего итога — возвращаем итог ведущего.
                if (profile.linkLeaderId.isNotEmpty() && profile.linkLeaderId == pairLeader?.id) {
                    val leader = pairLeader
                    val leaderOutcome = pairLeaderOutcome
                    pairLeader = null
                    pairLeaderOutcome = null
                    if (leader != null && leaderOutcome != null) Notifier.result(this, leader, leaderOutcome)
                }
                continue
            }
            try {
                currentId = id
                runOne(profile)
            } finally {
                currentId = null
                RsyncRunner.release(id)
                RunBus.clear(id)
            }
        }
    }

    /**
     * Android 15 и новее: у службы типа dataSync есть предел — 6 часов работы за 24 часа.
     * Когда предел исчерпан, система даёт несколько секунд, чтобы остановить службу, иначе
     * приложение завершается системой с ошибкой. Останавливаем очередь и текущий запуск:
     * итог профиля придёт обычным уведомлением, как при нажатии «Остановить».
     */
    override fun onTimeout(startId: Int) {
        stopOnDataSyncTimeout()
    }

    /**
     * Android 15 (API 35) и новее: для службы с типом dataSync система вызывает эту
     * перегрузку (startId, fgsType); перегрузка с одним startId относится к коротким
     * службам и здесь не срабатывает. Обработчик общий.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopOnDataSyncTimeout()
    }

    private fun stopOnDataSyncTimeout() {
        Diag.warn("SyncService", IllegalStateException("onTimeout: предел времени службы dataSync"))
        queue.clear()
        val id = currentId
        if (id != null) {
            RsyncRunner.appendNote(this, id, getString(R.string.sync_timeout_note))
            RsyncRunner.stop(id)
            return
        }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (ignored: Exception) {
            // Служба уже остановлена системой.
        }
        stopSelf()
    }

    private fun runOne(profile: Profile) {
        if (!profile.active) return
        if (RsyncRunner.validate(this, profile) != null) return
        // Ограничение по сети из общих настроек: не по Wi-Fi или сеть не в списке — пропускаем.
        NetRule.denyReason(this)?.let { reason ->
            RsyncRunner.appendNote(this, profile.id, getString(R.string.sync_skipped, reason))
            return
        }
        // Ведомый пары продолжает уведомление ведущего: одно уведомление на всю пару.
        val leader = pairLeader?.takeIf { profile.linkLeaderId == it.id }
        val leaderOutcome = if (leader != null) pairLeaderOutcome else null
        val notifyProfile = leader ?: profile
        val notifyTitle = if (leader != null) Notifier.pairTitle(this, leader, profile) else profile.name
        val listener = object : RsyncRunner.Listener {
            override fun onProgress(percent: Int, speed: String, eta: String, bytes: Long) {
                val parts = ArrayList<String>()
                parts.add("$percent%")
                if (speed.isNotEmpty()) parts.add(speed)
                if (bytes >= 0) parts.add("~" + org.rxsync.ui.Fmt.bytes(this@SyncService, bytes))
                if (eta.isNotEmpty()) parts.add("~$eta")
                val line = getString(R.string.main_syncing, parts.joinToString(" • "))
                // Карточка на главном экране, пока он открыт, показывает ту же строку.
                RunBus.update(profile.id, line)
                Notifier.progress(this@SyncService, notifyProfile, line, notifyTitle)
            }
        }
        RunBus.update(profile.id, getString(R.string.main_starting))
        val outcome = RsyncRunner.run(this, profile, listener, NoPrompt)
        recordOutcome(profile.id, outcome)
        if (leader != null && leaderOutcome != null) {
            pairLeader = null
            pairLeaderOutcome = null
            Notifier.pairResult(this, leader, profile, leaderOutcome, outcome)
            return
        }
        // Связанный профиль запускается после успешного ведущего.
        val follower = Links.followerOf(profile.id)
        val runFollower = follower != null && LinkedRun.shouldRunAfter(this, outcome, follower) &&
            follower.active && RsyncRunner.validate(this, follower) == null &&
            !RsyncRunner.isBusy(follower.id)
        if (runFollower && follower != null) {
            // Итог пары выводится один раз — после ведомого; уведомление ведущего остаётся ходом.
            pairLeader = profile
            pairLeaderOutcome = outcome
            queue.add(follower.id)
            return
        }
        Notifier.result(this, ProfileStore.get(profile.id) ?: profile, outcome)
        // Очередь обработается в этом же потоке: следующий poll() возьмёт ведомого.
    }

    /** В фоне спросить пользователя о новом ключе сервера нельзя: подключение отклоняется. */
    private object NoPrompt : Ssh.HostKeyPrompt {
        override fun confirmNew(host: String, port: Int, keyType: String, fingerprint: String): Boolean = false
        override fun silent(): Boolean = true
    }

    companion object {
        private const val EXTRA_IDS = "ids"
        private const val EXTRA_FIRED_AT = "firedAt"
        private const val FG_ID = 7101
        /** Предел удержания: страховка на случай, если служба завершится не штатно. */
        private const val WAKE_TIMEOUT_MS = 6L * 60 * 60 * 1000

        /**
         * Запускает службу. [firedAt] — время срабатывания расписания (0 — не по
         * расписанию): его отмечает сама служба после выхода на передний план.
         * [SyncStart.Result.BLOCKED] — система не разрешила фоновую службу.
         */
        fun start(context: Context, profileIds: List<String>, firedAt: Long = 0L): SyncStart.Result {
            if (profileIds.isEmpty()) return SyncStart.Result.EMPTY
            val i = Intent(context.applicationContext, SyncService::class.java)
                .putStringArrayListExtra(EXTRA_IDS, ArrayList(profileIds))
                .putExtra(EXTRA_FIRED_AT, firedAt)
            try {
                ContextCompat.startForegroundService(context.applicationContext, i)
            } catch (e: Exception) {
                Diag.warn("SyncService", e)
                return if (SyncStart.reasonOf(e) == SyncStart.Reason.BACKGROUND_NOT_ALLOWED) {
                    SyncStart.Result.BLOCKED
                } else {
                    SyncStart.Result.FAILED
                }
            }
            return SyncStart.Result.STARTED
        }
    }
}
