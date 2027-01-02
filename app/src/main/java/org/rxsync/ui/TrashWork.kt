package org.rxsync.ui

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.Profile
import org.rxsync.ops.FileOps
import org.rxsync.ops.OpsDrivers
import org.rxsync.ops.TrashEntry
import org.rxsync.ops.TrashOps
import org.rxsync.ops.TrashRules
import org.rxsync.ops.TrashSite

/** Работа окна «Корзина» в фоне: список объектов сторон, восстановление, удаление и очистка. */
internal object TrashWork {

    const val RESTORED = 0
    const val BUSY = 1
    const val FAILED = 2

    class Loaded(val items: List<Pair<TrashEntry, Boolean>>, val failed: List<Boolean>)

    /** Объекты сторон [sides] по дате, новые сверху; просроченное убирается, счёт уборки идёт в журнал. */
    suspend fun load(app: Context, profile: Profile, sides: List<Boolean>): Loaded = withContext(Dispatchers.IO) {
        val days = AppSettings.trashDays(app)
        val now = System.currentTimeMillis()
        val failed = ArrayList<Boolean>()
        val out = ArrayList<Pair<TrashEntry, Boolean>>()
        for (local in sides) {
            var ops: FileOps? = null
            try {
                ops = OpsDrivers.open(app, profile, local)
                var expired = 0
                for (root in TrashSite.rootsOf(app, profile, local, ops)) {
                    expired += TrashOps.expire(ops, root, days, now)
                    for (e in TrashOps.list(ops, root)) out.add(e to local)
                }
                if (expired > 0) TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_expire, expired))
            } catch (e: Exception) {
                failed.add(local)
            } finally {
                close(ops)
            }
        }
        out.sortByDescending { TrashRules.dateMillis(it.first.date) ?: 0L }
        Loaded(out, failed)
    }

    /** Восстановление одного объекта: код итога и текст ошибки. */
    suspend fun restore(
        app: Context,
        profile: Profile,
        e: TrashEntry,
        local: Boolean,
        replace: Boolean
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        var ops: FileOps? = null
        try {
            ops = OpsDrivers.open(app, profile, local)
            if (!TrashOps.restore(ops, e, replace)) return@withContext BUSY to ""
            TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_restore, e.original))
            RESTORED to ""
        } catch (ex: Exception) {
            FAILED to (ex.message ?: "").trim().ifEmpty { ex.javaClass.simpleName }
        } finally {
            close(ops)
        }
    }

    /** Удаление одного объекта из корзины: true — без сбоя. */
    suspend fun remove(app: Context, profile: Profile, e: TrashEntry, local: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            var ops: FileOps? = null
            try {
                ops = OpsDrivers.open(app, profile, local)
                TrashOps.remove(ops, e)
                true
            } catch (ex: Exception) {
                false
            } finally {
                close(ops)
            }
        }

    /** Итог очистки корзин: сколько объектов убрано и какие стороны не удалось очистить. */
    class Cleared(val count: Int, val failed: List<Boolean>)

    /** Очистка корзин сторон [sides]; сбой стороны пишется в журнал профиля, а не теряется. */
    suspend fun clear(app: Context, profile: Profile, sides: List<Boolean>): Cleared = withContext(Dispatchers.IO) {
        var count = 0
        val failed = ArrayList<Boolean>()
        for (local in sides) {
            var ops: FileOps? = null
            try {
                ops = OpsDrivers.open(app, profile, local)
                for (root in TrashSite.rootsOf(app, profile, local, ops)) {
                    count += TrashOps.clear(ops, root)
                }
            } catch (e: Exception) {
                failed.add(local)
                val reason = (e.message ?: "").trim().ifEmpty { e.javaClass.simpleName }
                TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_clear_error, reason))
            } finally {
                close(ops)
            }
        }
        Cleared(count, failed)
    }

    private fun close(ops: FileOps?) {
        try {
            ops?.close()
        } catch (ignored: Exception) {
        }
    }
}
