package org.rxsync.ui

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.data.Profile
import org.rxsync.ops.FileOps
import org.rxsync.ops.OpsChoice
import org.rxsync.ops.OpsClipboard
import org.rxsync.ops.OpsDrivers
import org.rxsync.ops.OpsEngine
import org.rxsync.ops.OpsEvents
import org.rxsync.ops.OpsFailure
import org.rxsync.ops.OpsItem
import org.rxsync.ops.OpsProgress
import org.rxsync.ops.OpsSummary

/**
 * Запуск файловых операций в фоне для окна обзора: задание идёт в области окна
 * ([BrowserWindow.scope]) и не теряется при повороте; ход и вопросы — окнами [OpsDialogs],
 * итог показывается после завершения ([BrowserOpsResult]).
 */
internal object BrowserOpsRun {

    const val KIND_COPY = 0
    const val KIND_MOVE = 1
    const val KIND_DELETE = 2
    const val KIND_RENAME = 3

    /**
     * Запускает задание: [items] — объекты стороны [srcLocal] профиля [srcProfile],
     * [destDir] — папка стороны [dstLocal] профиля окна (для удаления и переименования
     * профиль и сторона совпадают); [clearClip] — очистить буфер после удачного
     * «Вырезать → Вставить»: только если перенесено всё, без сбоев и пропусков.
     */
    fun start(
        f: BrowserFragment,
        kind: Int,
        srcProfile: Profile,
        srcLocal: Boolean,
        dstLocal: Boolean,
        items: List<OpsItem>,
        destDir: String,
        newName: String = "",
        clearClip: Boolean = false
    ) {
        val w = f.win ?: return
        if (items.isEmpty() || OpsDialogs.running) return
        val app = f.requireActivity().applicationContext
        val dstProfile = w.profile
        OpsDialogs.start(titleOf(kind))
        val job = w.scope.launch {
            // Отмена области окна (окно обзора закрыли) останавливает задание: движок
            // проверяет и её, и кнопку «Остановить».
            val scope = this
            val sum = try {
                withContext(Dispatchers.IO) {
                    run(app, srcProfile, dstProfile, kind, srcLocal, dstLocal, items, destDir, newName) {
                        OpsDialogs.cancelled || !scope.isActive
                    }
                }
            } finally {
                // Окно хода закрывается всегда: и после завершения, и при отмене области.
                OpsDialogs.finish()
            }
            if (clearClip && sum.complete) OpsClipboard.clear()
            w.picked.clear()
            w.picking = false
            w.opsResult = sum
            w.reload = true
            w.onUi?.invoke()
        }
        // Корутина отменена до начала работы (окно закрыли сразу) — finally не выполнялся:
        // отметка о задании снимается здесь.
        job.invokeOnCompletion { if (job.isCancelled) OpsDialogs.finish() }
    }

    /** Задание целиком в рабочем потоке: движок на двух сторонах, соединения закрываются. */
    private fun run(
        app: Context,
        srcProfile: Profile,
        dstProfile: Profile,
        kind: Int,
        srcLocal: Boolean,
        dstLocal: Boolean,
        items: List<OpsItem>,
        destDir: String,
        newName: String,
        cancelled: () -> Boolean
    ): OpsSummary {
        // Пути окна и буфера → пути для драйверов сторон: у SFTP добавляется корень профиля.
        // Источник — профиль из буфера, назначение — профиль окна: серверы могут быть разными.
        val list = items.map { item ->
            val p = BrowserLoader.toServer(srcProfile, srcLocal, item.path)
            if (p == item.path) item else OpsItem(p, item.name, item.dir, item.size)
        }
        val destPath = if (destDir.isEmpty()) "" else BrowserLoader.toServer(dstProfile, dstLocal, destDir)
        var src: FileOps? = null
        var dst: FileOps? = null
        return try {
            src = OpsDrivers.open(app, srcProfile, srcLocal)
            // Та же сторона — когда совпали и профиль, и сторона, или настройки
            // подключения (адрес, порты, логины, корень): тогда перемещение идёт
            // переименованием, без копирования.
            val sameSide = srcLocal == dstLocal &&
                (srcProfile.id == dstProfile.id || (srcLocal && dstLocal) ||
                    OpsClipboard.connKey(srcProfile) == OpsClipboard.connKey(dstProfile))
            dst = if (sameSide) src else OpsDrivers.open(app, dstProfile, dstLocal)
            // Один сервер (возможно, с разными корнями путей) — пути сопоставимы:
            // копирование папки внутрь себя видно и при двух соединениях.
            val sameSpace = sameSide ||
                (srcLocal == dstLocal && !srcLocal &&
                    OpsClipboard.serverKey(srcProfile) == OpsClipboard.serverKey(dstProfile))
            val events = object : OpsEvents {
                override fun conflict(
                    dest: String,
                    sourceDir: Boolean,
                    destDir: Boolean,
                    allowMerge: Boolean
                ): OpsChoice = OpsDialogs.chooseConflict(dest, sourceDir, destDir, allowMerge)

                override fun progress(p: OpsProgress) {
                    OpsDialogs.progress(p)
                }
            }
            val engine = OpsEngine(src, dst, events, cancelled, sameSpace, File(app.cacheDir, "ops-tmp"))
            when (kind) {
                KIND_COPY -> engine.copy(list, destPath)
                KIND_MOVE -> engine.move(list, destPath)
                KIND_DELETE -> engine.delete(list)
                else -> engine.rename(list[0], newName)
            }
        } catch (e: Exception) {
            // Сбой в самом начале (например, вход на сервер не удался) — та же форма итога.
            val path = list.firstOrNull()?.path ?: destPath
            OpsSummary(0, 0, listOf(OpsFailure(path, e.message ?: e.javaClass.simpleName)))
        } finally {
            try {
                src?.close()
            } catch (ignored: Exception) {
            }
            if (dst !== src) {
                try {
                    dst?.close()
                } catch (ignored: Exception) {
                }
            }
        }
    }

    private fun titleOf(kind: Int): Int = when (kind) {
        KIND_COPY -> R.string.ops_run_copy
        KIND_MOVE -> R.string.ops_run_move
        KIND_DELETE -> R.string.ops_run_delete
        else -> R.string.ops_run_rename
    }
}

/**
 * Итог файловых операций: сколько объектов сделано и пропущено, где были сбои.
 * Показывается окном сообщения; список сбоев — не больше [MAX_LINES] строк.
 */
internal object BrowserOpsResult {

    private const val RESULT_ID = "browser:ops_result"
    private const val MAX_LINES = 5

    fun show(f: BrowserFragment, sum: OpsSummary) {
        val act = f.activity ?: return
        val text = StringBuilder()
        text.append(
            when {
                sum.stopped && sum.failures.isEmpty() ->
                    act.getString(R.string.ops_summary_stop, sum.done, sum.skipped)
                sum.stopped ->
                    act.getString(R.string.ops_summary_stop_fail, sum.done, sum.skipped, sum.failures.size)
                sum.failures.isEmpty() ->
                    act.getString(R.string.ops_summary, sum.done, sum.skipped)
                else ->
                    act.getString(R.string.ops_summary_fail, sum.done, sum.skipped, sum.failures.size)
            }
        )
        for (fail in sum.failures.take(MAX_LINES)) {
            text.append("\n• ").append(fail.path).append(": ").append(fail.message)
        }
        if (sum.failures.size > MAX_LINES) text.append("\n…")
        ConfirmDialog.show(
            act, RESULT_ID,
            title = act.getString(
                when {
                    sum.stopped -> R.string.ops_done_stop
                    sum.failures.isEmpty() -> R.string.ops_done
                    else -> R.string.ops_done_fail
                }
            ),
            message = text.toString(),
            positive = act.getString(R.string.common_close),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }
}
