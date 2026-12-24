package org.rxsync.sync

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentLinkedQueue
import org.rxsync.data.Diag
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.net.Ssh
import org.rxsync.ui.Notifier

/**
 * Фоновая синхронизация по расписанию: запускает профили по очереди без открытого
 * приложения. Пока идёт работа, в шторке висит уведомление (этого требует Android
 * для фоновой службы); итог каждого профиля приходит обычным уведомлением и пишется
 * в его журнал.
 */
class SyncService : Service() {

    private val queue = ConcurrentLinkedQueue<String>()
    @Volatile
    private var working = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ids = intent?.getStringArrayListExtra(EXTRA_IDS).orEmpty()
        if (ids.isNotEmpty()) queue.addAll(ids)
        try {
            startForeground(FG_ID, Notifier.foreground(this, "Синхронизация по расписанию"))
        } catch (e: Exception) {
            Diag.warn("SyncService", e)
        }
        if (queue.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        synchronized(this) {
            if (!working) {
                working = true
                Thread { work() }.start()
            }
        }
        return START_NOT_STICKY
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
                synchronized(this) {
                    if (queue.isEmpty()) {
                        working = false
                        try {
                            stopForeground(true)
                        } catch (ignored: Exception) {
                            // Служба уже остановлена системой.
                        }
                        stopSelf()
                        return
                    }
                }
                continue
            }
            ProfileStore.init(this)
            val profile = ProfileStore.get(id) ?: continue
            // Профиль мог уже идти вручную или в батче — тогда пропускаем.
            if (!RsyncRunner.claim(id)) continue
            try {
                runOne(profile)
            } finally {
                RsyncRunner.release(id)
            }
        }
    }

    private fun runOne(profile: Profile) {
        if (!profile.active) return
        if (RsyncRunner.validate(this, profile) != null) return
        // Ограничение по сети из общих настроек: не по Wi-Fi или сеть не в списке — пропускаем.
        NetRule.denyReason(this)?.let { reason ->
            RsyncRunner.appendNote(this, profile.id, "Пропущено. $reason")
            return
        }
        val listener = object : RsyncRunner.Listener {
            override fun onProgress(percent: Int, speed: String, eta: String, bytes: Long) {
                val parts = ArrayList<String>()
                parts.add("$percent%")
                if (speed.isNotEmpty()) parts.add(speed)
                if (bytes >= 0) parts.add("~" + org.rxsync.ui.Fmt.bytes(bytes))
                if (eta.isNotEmpty()) parts.add("~$eta")
                val line = "Синхронизация… " + parts.joinToString(" • ")
                Notifier.progress(this@SyncService, profile, line)
            }
        }
        val outcome = RsyncRunner.run(this, profile, listener, NoPrompt)
        recordOutcome(profile.id, outcome)
        // Связанный профиль запускается после успешного ведущего.
        val follower = Links.followerOf(profile.id)
        val runFollower = follower != null && LinkedRun.shouldRunAfter(this, outcome, follower) &&
            follower.active && RsyncRunner.validate(this, follower) == null &&
            !RsyncRunner.isBusy(follower.id)
        // У пары звук один: итог ведущего показывается молча, звучит итог ведомого.
        Notifier.result(this, ProfileStore.get(profile.id) ?: profile, outcome, quiet = runFollower)
        if (!runFollower || follower == null) return
        queue.add(follower.id)
        // Очередь обработается в этом же потоке: следующий poll() возьмёт ведомого.
    }

    /** В фоне спросить пользователя о новом ключе сервера нельзя: подключение отклоняется. */
    private object NoPrompt : Ssh.HostKeyPrompt {
        override fun confirmNew(host: String, port: Int, keyType: String, fingerprint: String): Boolean = false
        override fun silent(): Boolean = true
    }

    companion object {
        private const val EXTRA_IDS = "ids"
        private const val FG_ID = 7101
        /** Предел удержания: страховка на случай, если служба завершится не штатно. */
        private const val WAKE_TIMEOUT_MS = 6L * 60 * 60 * 1000

        /** Запускает службу; false — система не дала запустить (тогда запуск не состоялся). */
        fun start(context: Context, profileIds: List<String>): Boolean {
            if (profileIds.isEmpty()) return false
            val i = Intent(context.applicationContext, SyncService::class.java)
                .putStringArrayListExtra(EXTRA_IDS, ArrayList(profileIds))
            try {
                ContextCompat.startForegroundService(context.applicationContext, i)
            } catch (e: Exception) {
                Diag.warn("SyncService", e)
                return false
            }
            return true
        }
    }
}
