package org.rxsync.ui

import android.content.Context
import org.rxsync.data.Profile
import org.rxsync.ops.TrashEntry

/** Групповые действия окна «Корзина»: восстановление и удаление отмеченных объектов, очистка
 * корзин сторон. Вызывается из главного потока, каждый объект выполняется в фоне. */
internal object TrashActions {

    /** Восстановлено [done], сбоев [fail], занятые места [taken] (при отказе от замены). */
    class Restored(val done: Int, val fail: Int, val taken: List<Pair<TrashEntry, Boolean>>)

    suspend fun restoreMany(
        app: Context,
        profile: Profile,
        list: List<Pair<TrashEntry, Boolean>>,
        replace: Boolean,
        onItem: (TrashEntry) -> Unit
    ): Restored {
        var done = 0
        var fail = 0
        val taken = ArrayList<Pair<TrashEntry, Boolean>>()
        for ((e, local) in list) {
            onItem(e)
            when (TrashWork.restore(app, profile, e, local, replace).first) {
                TrashWork.RESTORED -> done++
                TrashWork.BUSY -> taken.add(e to local)
                else -> fail++
            }
        }
        return Restored(done, fail, taken)
    }

    /** Удалено [done], сбоев [fail]. */
    class Removed(val done: Int, val fail: Int)

    suspend fun removeMany(
        app: Context,
        profile: Profile,
        list: List<TrashEntry>,
        sideOf: Map<TrashEntry, Boolean>,
        onItem: (TrashEntry) -> Unit
    ): Removed {
        var done = 0
        var fail = 0
        for (e in list) {
            onItem(e)
            if (TrashWork.remove(app, profile, e, sideOf[e] ?: false)) done++ else fail++
        }
        return Removed(done, fail)
    }

    suspend fun clear(app: Context, profile: Profile, sides: List<Boolean>): TrashWork.Cleared =
        TrashWork.clear(app, profile, sides)
}
