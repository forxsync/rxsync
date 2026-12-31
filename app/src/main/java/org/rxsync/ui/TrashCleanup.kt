package org.rxsync.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.launch
import org.rxsync.app.R
import org.rxsync.data.Access
import org.rxsync.data.AppSettings
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.ops.OpsDrivers
import org.rxsync.ops.TrashOps
import org.rxsync.ops.TrashSite
import org.rxsync.sync.ProfileData
import org.rxsync.sync.RsyncRunner
import org.rxsync.util.appScope
import org.rxsync.util.Storage

/** Уборка корзины в фоне без фоновой службы: просроченное удаляется при открытии обзора этой
 * стороны, окна «Корзина» и перед новым удалением. */
internal object TrashCleanup {

    /** Убирает просроченное в корзинах стороны [profile] (устройство или сервер). Сбои молча:
     * уборка не должна мешать обзору. */
    fun expireSide(app: Context, profile: Profile, local: Boolean) {
        appScope.launch {
            var ops: org.rxsync.ops.FileOps? = null
            try {
                ops = OpsDrivers.open(app, profile, local)
                val days = AppSettings.trashDays(app)
                val now = System.currentTimeMillis()
                var n = 0
                for (root in TrashSite.rootsOf(app, profile, local, ops)) {
                    n += TrashOps.expire(ops, root, days, now)
                }
                if (n > 0) RsyncRunner.appendNote(app, profile.id, Str.get(R.string.trash_log_expire, n))
            } catch (e: Exception) {
            } finally {
                try {
                    ops?.close()
                } catch (ignored: Exception) {
                }
            }
        }
    }

    /** Запись строки в журнал профиля (до удаления его файлов). */
    fun log(app: Context, profileId: String, text: String) {
        RsyncRunner.appendNote(app, profileId, text)
    }
}

/** Удаление профиля: корзина очищается автоматически (устройство — всегда, сервер — если
 * доступен), после — уведомление; рабочие файлы профиля убираются следом. */
internal object TrashProfileClear {

    fun start(app: Context, profile: Profile) {
        appScope.launch {
            var count = 0
            var bytes = 0L
            var serverFail = false
            try {
                val ops = OpsDrivers.open(app, profile, true)
                try {
                    val root = Storage.topDir(app)
                    bytes += TrashOps.totalSize(TrashOps.list(ops, root))
                    count += TrashOps.clear(ops, root)
                } finally {
                    ops.close()
                }
            } catch (e: Exception) {
            }
            val server = profile.direction != Direction.LOCAL && profile.access != Access.RSYNC
            if (server) {
                var ops: org.rxsync.ops.FileOps? = null
                try {
                    ops = OpsDrivers.open(app, profile, false)
                    for (root in TrashSite.rootsOf(app, profile, false, ops)) {
                        bytes += TrashOps.totalSize(TrashOps.list(ops, root))
                        count += TrashOps.clear(ops, root)
                    }
                } catch (e: Exception) {
                    serverFail = true
                } finally {
                    try {
                        ops?.close()
                    } catch (ignored: Exception) {
                    }
                }
            }
            val text = if (serverFail) {
                TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_clear_fail))
                Str.get(R.string.trash_profile_clear_fail)
            } else {
                Str.get(R.string.trash_profile_cleared, count, BrowserFragment.formatSize(app, bytes))
            }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, text, Toast.LENGTH_LONG).show()
            }
            ProfileData.purge(app, profile.id)
        }
    }
}
