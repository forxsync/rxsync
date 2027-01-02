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
import org.rxsync.data.Secrets
import org.rxsync.ops.FileOps
import org.rxsync.ops.OpsDrivers
import org.rxsync.ops.TrashOps
import org.rxsync.ops.TrashSite
import org.rxsync.sync.ProfileData
import org.rxsync.sync.RsyncRunner
import org.rxsync.util.appScope

/** Уборка корзины в фоне без фоновой службы: просроченное удаляется при открытии обзора этой
 * стороны, окна «Корзина» и перед новым удалением. */
internal object TrashCleanup {

    fun expireSide(app: Context, profile: Profile, local: Boolean) {
        if (!local && !MainRules.hasTrash(profile.direction, profile.access)) return
        appScope.launch {
            var ops: FileOps? = null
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

    /** Корзина переехала в другую папку: прежняя очищается (подключение — по прежним настройкам профиля). */
    fun clearOld(app: Context, oldProfile: Profile, oldRoot: String) {
        appScope.launch {
            var ops: FileOps? = null
            try {
                ops = OpsDrivers.open(app, oldProfile, false)
                val n = TrashOps.clear(ops, oldRoot)
                if (n > 0) RsyncRunner.appendNote(app, oldProfile.id, Str.get(R.string.trash_log_old_cleared, n))
            } catch (e: Exception) {
                val reason = (e.message ?: "").trim().ifEmpty { e.javaClass.simpleName }
                RsyncRunner.appendNote(app, oldProfile.id, Str.get(R.string.trash_log_old_fail, reason))
            } finally {
                try {
                    ops?.close()
                } catch (ignored: Exception) {
                }
            }
        }
    }

    fun log(app: Context, profileId: String, text: String) {
        RsyncRunner.appendNote(app, profileId, text)
    }
}

/** Удаление профилей: сначала корзина очищается (пока секреты на месте), затем секреты и рабочие
 * файлы профилей убираются; итог — уведомлением. */
internal object TrashProfileClear {

    fun start(app: Context, profiles: List<Profile>) {
        if (profiles.isEmpty()) return
        appScope.launch {
            var count = 0
            var bytes = 0L
            var deviceFail = false
            var serverFail = false
            for (profile in profiles) {
                var ops: FileOps? = null
                try {
                    ops = OpsDrivers.open(app, profile, true)
                    for (root in TrashSite.rootsOf(app, profile, true, ops)) {
                        bytes += TrashOps.totalSize(TrashOps.list(ops, root))
                        count += TrashOps.clear(ops, root)
                    }
                } catch (e: Exception) {
                    deviceFail = true
                } finally {
                    try {
                        ops?.close()
                    } catch (ignored: Exception) {
                    }
                }
                if (profile.direction != Direction.LOCAL && profile.access != Access.RSYNC) {
                    ops = null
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
            }
            val text = when (MainRules.clearResult(deviceFail, serverFail)) {
                MainRules.ClearResult.OK ->
                    Str.get(R.string.trash_profile_cleared, count, BrowserFragment.formatSize(app, bytes))
                MainRules.ClearResult.DEVICE -> Str.get(R.string.trash_profile_clear_device_fail)
                MainRules.ClearResult.SERVER -> {
                    TrashCleanup.log(app, profiles[0].id, Str.get(R.string.trash_log_clear_fail))
                    Str.get(R.string.trash_profile_clear_fail)
                }
                MainRules.ClearResult.BOTH -> {
                    TrashCleanup.log(app, profiles[0].id, Str.get(R.string.trash_log_clear_fail))
                    Str.get(R.string.trash_profile_clear_fail) + ". " +
                        Str.get(R.string.trash_profile_clear_device_fail)
                }
            }
            for (profile in profiles) {
                Secrets.remove(app, profile.id)
                ProfileData.purge(app, profile.id)
            }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, text, Toast.LENGTH_LONG).show()
            }
        }
    }
}
