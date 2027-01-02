package org.rxsync.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.ui.Notifier

/** Запуск извне по широковещательному Intent: действие [ExternalRun.ACTION], дополнительное поле
 * profile (код или имя) или batch (все профили). Служба синхронизации работает в фоне. Приёмник
 * открыт, поэтому запросы принимаются только при включённой настройке «Разрешить внешний запуск». */
class RunReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        try {
            when (intent?.action) {
                ExternalRun.ACTION -> if (AppSettings.externalRun(app)) startRequest(app, intent)
                RunAlarm.ACTION ->
                    if (AppSettings.externalRun(app)) startIds(app, intent) else onDenied(app, intent)
            }
        } catch (e: Exception) {
            Diag.warn("RunReceiver", e)
        }
    }

    private fun startRequest(context: Context, intent: Intent) {
        ProfileStore.init(context)
        val extras: Bundle? = intent.extras
        val batch = batchOf(extras)
        val key = extras?.getString(ExternalRun.EXTRA_PROFILE)
        val picked = ExternalRun.pick(ProfileStore.all(), key, batch)
        start(context, picked.map { it.id }, retry = true)
    }

    /** Повтор по будильнику после выключения галки: запрос не теряется молча — причина идёт в журнал. */
    private fun onDenied(context: Context, intent: Intent) {
        val ids = intent.getStringArrayListExtra(RunAlarm.EXTRA_IDS).orEmpty()
        ProfileStore.init(context)
        val text = context.getString(R.string.ext_off_note)
        for (id in ids) RsyncRunner.appendNote(context, id, text)
    }

    private fun startIds(context: Context, intent: Intent) {
        val ids = intent.getStringArrayListExtra(RunAlarm.EXTRA_IDS).orEmpty()
        start(context, ids, retry = false)
    }

    private fun start(context: Context, ids: List<String>, retry: Boolean) {
        ProfileStore.init(context)
        val picked = ids.mapNotNull { ProfileStore.get(it) }
        if (picked.isEmpty()) return
        val list = picked.map { it.id }
        when (SyncService.start(context, list, external = true)) {
            SyncStart.Result.STARTED, SyncStart.Result.EMPTY -> {}
            // Фоновая служба из приёмника запрещена — пробуем через будильник, затем сообщаем.
            SyncStart.Result.BLOCKED ->
                if (retry) RunAlarm.schedule(context, list) else onBlocked(context, picked, R.string.ext_blocked_note)
            SyncStart.Result.FAILED -> onBlocked(context, picked, R.string.ext_failed_note)
        }
    }

    private fun batchOf(extras: Bundle?): Boolean {
        val v = extras?.get(ExternalRun.EXTRA_BATCH) ?: return false
        return when (v) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            else -> ExternalRun.wantBatch(v.toString())
        }
    }

    private fun onBlocked(context: Context, profiles: List<Profile>, note: Int) {
        val text = context.getString(note)
        for (p in profiles) {
            RsyncRunner.appendNote(context, p.id, text)
            Notifier.blocked(context, p, text)
        }
    }
}
