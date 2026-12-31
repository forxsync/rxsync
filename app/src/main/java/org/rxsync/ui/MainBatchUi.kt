package org.rxsync.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.net.Ssh
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.sync.LinkedRun
import org.rxsync.sync.NetRule
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.SyncOutcome
import org.rxsync.util.appScope

/** Батч на главном экране: по очереди запускает все настроенные профили и останавливает его. */
internal object MainBatchUi {

    fun startBatch(a: MainActivity) {
        if (!a.hasStorage()) {
            a.state.pendingBatch = true
            a.requestStorage()
            return
        }
        if (a.state.batchActive || a.state.running.isNotEmpty()) {
            toast(a, R.string.main_running, android.widget.Toast.LENGTH_SHORT)
            return
        }
        NetRule.denyReason(a)?.let { reason ->
            toast(a, reason, android.widget.Toast.LENGTH_LONG)
            return
        }
        // Связанные профили в батче отдельно не участвуют: пара запускается как целое.
        val items = ProfileCards.batchItems(ProfileStore.all()) { RsyncRunner.validate(a, it) == null }
        if (items.isEmpty()) {
            toast(a, R.string.main_no_profiles, android.widget.Toast.LENGTH_SHORT)
            return
        }
        a.state.batchActive = true
        a.state.batchCancelled = false
        appScope.launch {
            for (p in items) {
                if (a.state.batchCancelled) break
                val current = ProfileStore.get(p.id) ?: continue
                if (!current.active || RsyncRunner.validate(a.applicationContext, current) != null) continue
                // Профиль уже идёт (например, по расписанию) — пропускаем.
                if (!RsyncRunner.claim(current.id)) continue
                a.state.batchCurrentId = current.id
                a.state.running.add(current.id)
                val starting = a.getString(R.string.main_starting)
                a.state.lines[current.id] = starting
                a.onUi {
                    it.adapter.setRunning(current.id, true)
                    it.adapter.setProgress(current.id, starting)
                }
                try {
                    val prompt = HostKeyPromptUi.create()
                    val outcome = RsyncRunner.run(a.applicationContext, current, MainRunUi.listenerFor(a, current), prompt)
                    a.applyOutcome(current, outcome)
                    val follower = if (!a.state.batchCancelled) Links.followerOf(current.id) else null
                    val runFollower = follower != null && LinkedRun.shouldRunAfter(a.applicationContext, outcome, follower) &&
                        follower.active && RsyncRunner.validate(a.applicationContext, follower) == null &&
                        RsyncRunner.claim(follower.id)
                    RsyncRunner.release(current.id)
                    a.state.running.remove(current.id)
                    a.state.lines.remove(current.id)
                    a.onUi {
                        it.adapter.setRunning(current.id, false)
                        it.refresh()
                    }
                    if (runFollower && follower != null) {
                        runFollower(a, current, follower, outcome, prompt)
                        a.state.batchCurrentId = null
                    } else {
                        withContext(Dispatchers.Main) {
                            Notifier.result(a.applicationContext, current, outcome)
                        }
                    }
                } finally {
                    RsyncRunner.release(current.id)
                    a.state.batchCurrentId = null
                }
            }
            a.state.batchActive = false
            a.state.batchCancelled = false
            a.state.batchCurrentId = null
        }
    }

    /** Ведомый в батче: одно уведомление на пару, итог — после ведомого. */
    private suspend fun runFollower(
        a: MainActivity,
        leader: Profile,
        follower: Profile,
        outcome: SyncOutcome,
        prompt: Ssh.HostKeyPrompt?
    ) {
        // У пары одно уведомление на всю пару: итог выводится после ведомого.
        val pairTitle = Notifier.pairTitle(a.applicationContext, leader, follower)
        a.state.batchCurrentId = follower.id
        a.state.running.add(follower.id)
        val starting = a.getString(R.string.main_starting)
        a.state.lines[follower.id] = starting
        a.onUi {
            it.adapter.setRunning(follower.id, true)
            it.adapter.setProgress(follower.id, starting)
        }
        try {
            val fOutcome = RsyncRunner.run(
                a.applicationContext, follower, MainRunUi.listenerFor(a, follower, leader, pairTitle), prompt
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

    fun stopBatch(a: MainActivity) {
        a.state.batchCancelled = true
        a.state.batchCurrentId?.let { RsyncRunner.stop(it) }
        for (id in a.state.running.toList()) RsyncRunner.stop(id)
    }

    private fun toast(a: MainActivity, res: Int, duration: Int) {
        android.widget.Toast.makeText(a, res, duration).show()
    }

    private fun toast(a: MainActivity, text: String, duration: Int) {
        android.widget.Toast.makeText(a, text, duration).show()
    }
}
