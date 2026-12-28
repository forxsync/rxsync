package org.rxsync.ui

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.Profile
import org.rxsync.sync.SyncOutcome

/** Уведомления о синхронизации: ход работы и итог (успех, ошибка, остановка). */
object Notifier {

    /** Тихий канал: ход синхронизации и итог при включённом «Без звука». */
    private const val CHANNEL_ID = "rxsync_sync"
    /** Звучный канал: итог при выключенном «Без звука». */
    private const val CHANNEL_SOUND_ID = "rxsync_sync_sound"

    /** Начало номеров уведомлений итога: своя область, не пересекается с номерами хода (чётные). */
    private const val RESULT_ID_BASE = 100000

    /** Каналы создаются при первом показе; важность канала после создания не меняется. */
    private fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, ctx.getString(R.string.notif_channel_sync), NotificationManager.IMPORTANCE_LOW)
            ch.description = ctx.getString(R.string.notif_channel_sync_desc)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        if (nm.getNotificationChannel(CHANNEL_SOUND_ID) == null) {
            val ch = NotificationChannel(CHANNEL_SOUND_ID, ctx.getString(R.string.notif_channel_sound), NotificationManager.IMPORTANCE_DEFAULT)
            ch.description = ctx.getString(R.string.notif_channel_sound_desc)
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
            prefs.edit {
                putInt(key, id)
                putInt("next", id + 1)
            }
            return id
        }
    }

    /** Ход работы: чётный номер уведомления, переход — свой requestCode. */
    private fun ongoingId(ctx: Context, profile: Profile): Int = allocId(ctx, profile.id) * 2

    /**
     * Номер уведомления итога. Каждый итог получает новый номер: Android считает повтор
     * с тем же номером обновлением уже висящей в шторке записи и, если текст не изменился,
     * не подаёт ни звука, ни всплывающего окна («Нет изменений» раз за разом — тишина).
     * Прежний итог этого профиля перед новым убирается: в шторке по-прежнему один итог.
     */
    private fun newResultId(ctx: Context, profile: Profile): Int {
        val prefs = ctx.applicationContext.getSharedPreferences("rxsync_notif", Context.MODE_PRIVATE)
        synchronized(idLock) {
            val last = prefs.getInt("res_" + profile.id, 0)
            val nm = NotificationManagerCompat.from(ctx)
            if (last > 0) nm.cancel(last)
            // Итог, оставшийся от прежних сборок (номер был постоянный, нечётный).
            if (last == 0) nm.cancel(allocId(ctx, profile.id) * 2 + 1)
            var next = prefs.getInt("next_result", RESULT_ID_BASE)
            if (next < RESULT_ID_BASE) next = RESULT_ID_BASE
            // Не заходим на номера постоянных уведомлений (FG_ID и т. п.).
            if (next == 7101 || next == 7102) next++
            prefs.edit {
                putInt("res_" + profile.id, next)
                putInt("next_result", next + 1)
            }
            return next
        }
    }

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

    /** Заголовок уведомления пары: «ведущий → ведомый». */
    fun pairTitle(ctx: Context, leader: Profile, follower: Profile): String =
        leader.name.ifBlank { "Rxsync" } + " → " + follower.name.ifBlank { ctx.getString(R.string.ssh_no_name) }

    /**
     * Идущая синхронизация: тихий канал, обновляется по ходу, не издаёт звук и не мигает.
     * [profile] задаёт уведомление (его id и журнал по тапу), [title] — видимый заголовок:
     * у пары это заголовок с обоими именами, а уведомление одно на всю пару.
     */
    fun progress(ctx: Context, profile: Profile, text: String, title: String = profile.name) {
        // Android 13+: без разрешения POST_NOTIFICATIONS уведомление не покажется.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        try {
            val nm = NotificationManagerCompat.from(ctx)
            if (!AppSettings.notificationsEnabled(ctx)) {
                nm.cancel(ongoingId(ctx, profile))
                return
            }
            ensureChannels(ctx)
            val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_comp_rsync)
                .setContentTitle(title.ifBlank { "Rxsync" })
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

    /** Итог: канал зависит от «Без звука»; тап открывает журнал профиля. */
    fun result(ctx: Context, profile: Profile, outcome: SyncOutcome, title: String = profile.name) {
        showResult(ctx, profile, title, outcomeText(ctx, outcome))
    }

    /**
     * Итог пары одним уведомлением: заголовок «ведущий → ведомый», текст — общий итог.
     * Уведомление занимает место хода ведущего, поэтому у пары в шторке всегда одна строка.
     */
    fun pairResult(
        ctx: Context,
        leader: Profile,
        follower: Profile,
        leaderOutcome: SyncOutcome,
        followerOutcome: SyncOutcome
    ) {
        showResult(ctx, leader, pairTitle(ctx, leader, follower), pairText(ctx, leaderOutcome, followerOutcome))
    }

    /** Уведомление о том, что запуск по расписанию не состоялся (с причиной). */
    fun blocked(ctx: Context, profile: Profile, text: String) {
        showResult(ctx, profile, profile.name, text)
    }

    private fun showResult(ctx: Context, profile: Profile, title: String, text: String) {
        try {
            val nm = NotificationManagerCompat.from(ctx)
            activeOngoing.remove(ongoingId(ctx, profile))
            nm.cancel(ongoingId(ctx, profile))
            if (!AppSettings.notificationsEnabled(ctx)) return
            // Android 13+: без разрешения POST_NOTIFICATIONS уведомление не покажется.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return
            ensureChannels(ctx)
            val silent = AppSettings.notificationsSilent(ctx)
            val n = NotificationCompat.Builder(ctx, if (silent) CHANNEL_ID else CHANNEL_SOUND_ID)
                .setSmallIcon(R.drawable.ic_comp_rsync)
                .setContentTitle(title.ifBlank { "Rxsync" })
                .setContentText(text)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(openLog(ctx, profile))
                .build()
            nm.notify(newResultId(ctx, profile), n)
        } catch (ignored: Exception) {
            // Уведомления могли быть запрещены пользователем.
        }
    }

    private fun outcomeText(ctx: Context, outcome: SyncOutcome): String = when {
        outcome.stopped -> ctx.getString(R.string.card_plate_stopped)
        outcome.ok -> ctx.getString(R.string.notif_no_errors, outcome.message)
        else -> ctx.getString(R.string.notif_error, outcome.message)
    }

    /**
     * Общий итог пары: если обе половины прошли без ошибок, показываются оба сообщения
     * (одинаковые — одно); иначе — итог ведомого, на котором работа и остановилась.
     */
    private fun pairText(ctx: Context, leader: SyncOutcome, follower: SyncOutcome): String {
        val bothOk = leader.ok && !leader.stopped && follower.ok && !follower.stopped
        if (!bothOk) return outcomeText(ctx, follower)
        return if (leader.message == follower.message) outcomeText(ctx, follower)
        else ctx.getString(R.string.notif_no_errors, leader.message + " · " + follower.message)
    }
}
