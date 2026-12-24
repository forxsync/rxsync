package org.rxsync.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.sync.SyncOutcome

/** Уведомления о синхронизации: ход работы и итог (успех, ошибка, остановка). */
object Notifier {

    /** Тихий канал: ход синхронизации и итог при включённом «Без звука». */
    private const val CHANNEL_ID = "rxsync_sync"
    /** Звучный канал: итог при выключенном «Без звука». */
    private const val CHANNEL_SOUND_ID = "rxsync_sync_sound"

    /** Каналы создаются при первом показе; важность канала после создания не меняется. */
    private fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "Синхронизация", NotificationManager.IMPORTANCE_LOW)
            ch.description = "Ход и итог синхронизации профилей"
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        if (nm.getNotificationChannel(CHANNEL_SOUND_ID) == null) {
            val ch = NotificationChannel(CHANNEL_SOUND_ID, "Синхронизация (со звуком)", NotificationManager.IMPORTANCE_DEFAULT)
            ch.description = "Итог синхронизации профилей со звуком"
            nm.createNotificationChannel(ch)
        }
    }

    private const val FG_REQUEST = 7102

    /** id показанных сейчас уведомлений о ходе работы — чтобы погасить их при отключении уведомлений. */
    private val activeOngoing = java.util.Collections.synchronizedSet(HashSet<Int>())

    /** Гасит все идущие уведомления (уведомления выключили в настройках). */
    fun cancelAll(ctx: Context) {
        val nm = NotificationManagerCompat.from(ctx)
        synchronized(activeOngoing) {
            for (id in activeOngoing) nm.cancel(id)
            activeOngoing.clear()
        }
    }

    private val idLock = Any()

    /**
     * Постоянный числовой id профиля для уведомлений. Берётся из счётчика и хранится
     * в настройках: у разных профилей id не совпадают (хэш строки мог совпасть),
     * а после перезапуска приложения уведомление профиля остаётся тем же.
     */
    private fun allocId(ctx: Context, profileId: String): Int {
        val prefs = ctx.applicationContext.getSharedPreferences("rxsync_notif", Context.MODE_PRIVATE)
        synchronized(idLock) {
            val key = "id_$profileId"
            val have = prefs.getInt(key, 0)
            if (have > 0) return have
            var next = prefs.getInt("next", 1)
            if (next <= 0) next = 1
            val id = next
            prefs.edit().putInt(key, id).putInt("next", id + 1).apply()
            return id
        }
    }

    /** Ход работы: чётный номер уведомления, итог — следующее нечётное, переход — свой requestCode. */
    private fun ongoingId(ctx: Context, profile: Profile): Int = allocId(ctx, profile.id) * 2

    private fun resultId(ctx: Context, profile: Profile): Int = allocId(ctx, profile.id) * 2 + 1

    private fun openLog(ctx: Context, profile: Profile): PendingIntent {
        val intent = Intent(ctx, LogActivity::class.java)
            .putExtra(LogActivity.EXTRA_ID, profile.id)
            .putExtra(LogActivity.EXTRA_TITLE, profile.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            ctx, allocId(ctx, profile.id) + 0x40000000, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Уведомление фоновой службы синхронизации по расписанию: висит, пока идёт работа.
     * Android требует его для любой фоновой службы, даже если уведомления Rxsync выключены.
     */
    fun foreground(ctx: Context, text: String): Notification {
        ensureChannels(ctx)
        val intent = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            ctx, FG_REQUEST, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_comp_rsync)
            .setContentTitle("Rxsync")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
    }

    /** Идущая синхронизация: тихий канал, обновляется по ходу, не издаёт звук и не мигает. */
    fun progress(ctx: Context, profile: Profile, text: String) {
        try {
            val nm = NotificationManagerCompat.from(ctx)
            if (!AppSettings.notificationsEnabled(ctx)) {
                nm.cancel(ongoingId(ctx, profile))
                return
            }
            ensureChannels(ctx)
            val title = profile.name.ifBlank { "Rxsync" }
            val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_comp_rsync)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(openLog(ctx, profile))
                .build()
            activeOngoing.add(ongoingId(ctx, profile))
            nm.notify(ongoingId(ctx, profile), n)
        } catch (ignored: Exception) {
            // Уведомления могли быть запрещены пользователем.
        }
    }

    /**
     * Итог: канал зависит от «Без звука»; тап открывает журнал профиля.
     * [quiet] — показать итог молча, даже когда звук разрешён: так показывается итог
     * ведущего у пары, чтобы звук прозвучал один раз — на итоге связанного профиля.
     */
    fun result(ctx: Context, profile: Profile, outcome: SyncOutcome, quiet: Boolean = false) {
        try {
            val nm = NotificationManagerCompat.from(ctx)
            activeOngoing.remove(ongoingId(ctx, profile))
            nm.cancel(ongoingId(ctx, profile))
            if (!AppSettings.notificationsEnabled(ctx)) return
            ensureChannels(ctx)
            val silent = quiet || AppSettings.notificationsSilent(ctx)
            val title = profile.name.ifBlank { "Rxsync" }
            val text = when {
                outcome.stopped -> "Остановлено"
                outcome.ok -> "Без ошибок: " + outcome.message
                else -> "Ошибка: " + outcome.message
            }
            val n = NotificationCompat.Builder(ctx, if (silent) CHANNEL_ID else CHANNEL_SOUND_ID)
                .setSmallIcon(R.drawable.ic_comp_rsync)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(openLog(ctx, profile))
                .build()
            nm.notify(resultId(ctx, profile), n)
        } catch (ignored: Exception) {
            // Уведомления могли быть запрещены пользователем.
        }
    }
}
