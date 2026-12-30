package org.rxsync.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.net.Ssh
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.sync.LinkedRun
import org.rxsync.sync.NetRule
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.SyncOutcome
import org.rxsync.util.appScope

/**
 * Запуск синхронизации с главного экрана: слушатель хода для карточки и уведомления,
 * ручной запуск профиля и запуск связанного профиля после успешного ведущего.
 */
internal object MainRunUi {

    /**
     * Слушатель хода. [notifyProfile] и [notifyTitle] — для уведомления в шторке:
     * у пары ход ведомого обновляет одно уведомление с заголовком «ведущий → ведомый».
     */
    fun listenerFor(
        a: MainActivity,
        profile: Profile,
        notifyProfile: Profile = profile,
        notifyTitle: String = profile.name
    ) = object : RsyncRunner.Listener {
        override fun onProgress(percent: Int, speed: String, eta: String, bytes: Long) {
            val parts = ArrayList<String>()
            parts.add("$percent%")
            if (speed.isNotEmpty()) parts.add(speed)
            if (bytes >= 0) parts.add("~" + Fmt.bytes(a.applicationContext, bytes))
            if (eta.isNotEmpty()) parts.add("~$eta")
            val line = a.getString(R.string.main_syncing, parts.joinToString(" • "))
            // progress сообщает фоновый поток синхронизации — переносим в главный.
            appScope.launch(Dispatchers.Main) {
                a.state.lines[profile.id] = line
                a.onUi { it.adapter.setProgress(profile.id, line) }
                Notifier.progress(a.applicationContext, notifyProfile, line, notifyTitle)
            }
        }
    }

    /** Ручной запуск профиля с карточки. */
    fun startSync(a: MainActivity, profile: Profile) {
        if (!profile.active) {
            toast(a, R.string.main_activate_first, android.widget.Toast.LENGTH_SHORT)
            return
        }
        NetRule.denyReason(a)?.let { reason ->
            toast(a, reason, android.widget.Toast.LENGTH_LONG)
            return
        }
        if (!a.hasStorage()) {
            a.state.pendingStart = profile.id
            a.requestStorage()
            return
        }
        if (!a.state.running.add(profile.id)) return
        // Профиль мог уже идти по расписанию или в батче — второй запуск не начинаем.
        if (!RsyncRunner.claim(profile.id)) {
            a.state.running.remove(profile.id)
            toast(a, R.string.main_running, android.widget.Toast.LENGTH_SHORT)
            return
        }
        val starting = a.getString(R.string.main_starting)
        a.state.lines[profile.id] = starting
        a.adapter.setRunning(profile.id, true)
        a.adapter.setProgress(profile.id, starting)
        appScope.launch {
            try {
                val prompt = HostKeyPromptUi.create()
                val outcome = RsyncRunner.run(a.applicationContext, profile, listenerFor(a, profile), prompt)
                a.applyOutcome(profile, outcome)
                // После успешного ведущего — связанный профиль.
                val follower = Links.followerOf(profile.id)
                val runFollower = follower != null && LinkedRun.shouldRunAfter(a.applicationContext, outcome, follower) &&
                    RsyncRunner.validate(a.applicationContext, follower) == null && RsyncRunner.claim(follower.id)
                RsyncRunner.release(profile.id)
                // Состояние экрана меняем сразу, а не через обновление вида: во время
                // пересоздания экрана обновление вида пропускается, и карточка осталась бы идущей.
                a.state.running.remove(profile.id)
                a.state.lines.remove(profile.id)
                a.onUi {
                    it.adapter.setRunning(profile.id, false)
                    it.refresh()
                }
                if (runFollower && follower != null) {
                    runFollower(a, profile, follower, outcome, prompt)
                } else {
                    withContext(Dispatchers.Main) {
                        Notifier.result(a.applicationContext, profile, outcome)
                    }
                }
            } catch (e: Exception) {
                RsyncRunner.release(profile.id)
                a.state.running.remove(profile.id)
                a.state.lines.remove(profile.id)
                a.onUi {
                    it.adapter.setRunning(profile.id, false)
                    it.refresh()
                }
            }
        }
    }

    /** Связанный профиль после успешного ведущего (ручной запуск). */
    private suspend fun runFollower(
        a: MainActivity,
        leader: Profile,
        follower: Profile,
        outcome: SyncOutcome,
        prompt: Ssh.HostKeyPrompt?
    ) {
        // Пара показывает в шторке одно уведомление: ход ведущего в нём остаётся,
        // а итог выводится один раз — общий, после ведомого.
        val pairTitle = Notifier.pairTitle(a.applicationContext, leader, follower)
        a.state.running.add(follower.id)
        val starting = a.getString(R.string.main_starting)
        a.state.lines[follower.id] = starting
        a.onUi {
            it.adapter.setRunning(follower.id, true)
            it.adapter.setProgress(follower.id, starting)
        }
        try {
            val fOutcome = RsyncRunner.run(
                a.applicationContext, follower, listenerFor(a, follower, leader, pairTitle), prompt
            )
            a.applyOutcome(follower, fOutcome)
            withContext(Dispatchers.Main) {
                Notifier.pairResult(a.applicationContext, leader, follower, outcome, fOutcome)
            }
            a.onUi { it.refresh() }
        } finally {
            RsyncRunner.release(follower.id)
            a.state.running.remove(follower.id)
            a.state.lines.remove(follower.id)
            a.onUi { it.adapter.setRunning(follower.id, false) }
        }
    }

    private fun toast(a: MainActivity, res: Int, duration: Int) {
        android.widget.Toast.makeText(a, res, duration).show()
    }

    private fun toast(a: MainActivity, text: String, duration: Int) {
        android.widget.Toast.makeText(a, text, duration).show()
    }
}
