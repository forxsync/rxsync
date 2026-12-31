package org.rxsync.ui

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.data.AppSettings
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
import org.rxsync.ops.TrashOps
import org.rxsync.ops.TrashRules
import org.rxsync.ops.TrashSite

/** Запуск файловых операций в фоне для окна обзора: область окна, окна хода, итог. */
internal object BrowserOpsRun {

    const val KIND_COPY = 0
    const val KIND_MOVE = 1
    const val KIND_DELETE = 2
    const val KIND_RENAME = 3
    const val KIND_TRASH = 4

    /** Что узнали о корзине по ходу задания: размер для предупреждения о 1 ГБ (0 — не надо). */
    class TrashInfo {
        var warnSize: Long = 0L
    }

    /** Запускает задание: [items] — объекты стороны [srcLocal], [destDir] — папка окна. */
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
        w.opsKind = kind
        OpsDialogs.start(titleOf(kind))
        val job = w.scope.launch {
            // Отмена области окна (окно обзора закрыли) останавливает задание: движок
            // проверяет и её, и кнопку «Остановить».
            val scope = this
            val info = TrashInfo()
            val sum = try {
                withContext(Dispatchers.IO) {
                    run(app, srcProfile, dstProfile, kind, srcLocal, dstLocal, items, destDir, newName, info) {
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
            // Объекты, которые не удалось перенести в корзину: окно с предложением удалить их навсегда.
            val failed = if (kind == KIND_TRASH && !sum.stopped) {
                items.filter { it -> BrowserLoader.toServer(srcProfile, srcLocal, it.path).let { sp -> sum.failures.any { it.path == sp } } }
            } else emptyList()
            if (kind == KIND_TRASH && info.warnSize > 0L) w.trashWarn = info.warnSize
            if (failed.isNotEmpty()) {
                w.trashFail = failed
                w.trashReason = sum.failures.firstOrNull()?.message.orEmpty()
            } else {
                w.opsResult = sum
                w.trashReason = ""
            }
            w.reload = true
            w.onUi?.invoke()
        }
        // Корутина отменена до начала работы (окно закрыли сразу) — finally не выполнялся:
        // отметка о задании снимается здесь.
        job.invokeOnCompletion { if (job.isCancelled) OpsDialogs.finish() }
    }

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
        info: TrashInfo,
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
                KIND_TRASH -> trash(app, src, srcProfile, srcLocal, list, info, cancelled)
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

    /** Удаление в корзину: перед новым удалением убираются просроченные папки дат, затем объекты
     * переносятся переименованием; при размере больше 1 ГБ — одно предупреждение на профиль. */
    private fun trash(
        app: Context,
        ops: FileOps,
        profile: Profile,
        local: Boolean,
        list: List<OpsItem>,
        info: TrashInfo,
        cancelled: () -> Boolean
    ): OpsSummary {
        val root = TrashSite.rootOf(app, profile, local, list.first().path)
        val days = AppSettings.trashDays(app)
        val now = System.currentTimeMillis()
        val expired = TrashOps.expire(ops, root, days, now, cancelled)
        if (expired > 0) TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_expire, expired))
        val failures = ArrayList<OpsFailure>()
        val moved = TrashOps.put(
            ops, root, list, now, cancelled,
            { path, e -> failures.add(OpsFailure(path, e.message ?: e.javaClass.simpleName)) },
            { item ->
                val shown = BrowserLoader.toWindow(profile, local, item.path)
                TrashCleanup.log(app, profile.id, Str.get(R.string.trash_log_move, shown))
            }
        )
        if (failures.isEmpty() && !AppSettings.trashSizeWarned(app, profile.id)) {
            val size = TrashOps.totalSize(TrashOps.list(ops, root, cancelled))
            if (size > TrashRules.WARN_SIZE) {
                AppSettings.setTrashSizeWarned(app, profile.id)
                TrashCleanup.log(
                    app, profile.id,
                    Str.get(R.string.trash_log_warn, BrowserFragment.formatSize(app, size))
                )
                info.warnSize = size
            }
        }
        return OpsSummary(moved, 0, failures, cancelled())
    }

    private fun titleOf(kind: Int): Int = when (kind) {
        KIND_COPY -> R.string.ops_run_copy
        KIND_MOVE -> R.string.ops_run_move
        KIND_DELETE -> R.string.ops_run_delete
        KIND_TRASH -> R.string.trash_run_title
        else -> R.string.ops_run_rename
    }
}

/** Итог файловых операций: сколько объектов сделано и пропущено, где были сбои. Показывается окном
 * сообщения; список сбоев — не больше [MAX_LINES] строк. */
internal object BrowserOpsResult {

    private const val RESULT_ID = "browser:ops_result"
    private const val MAX_LINES = 5

    fun show(f: BrowserFragment, sum: OpsSummary, trash: Boolean = false) {
        val act = f.activity ?: return
        val text = StringBuilder()
        text.append(
            when {
                trash && sum.stopped && sum.failures.isNotEmpty() ->
                    act.getString(R.string.trash_summary_stop_fail, sum.done, sum.failures.size)
                trash && sum.stopped -> act.getString(R.string.trash_summary_stop, sum.done)
                trash && sum.failures.isNotEmpty() -> act.getString(R.string.trash_summary_fail, sum.done, sum.failures.size)
                trash -> act.getString(R.string.trash_summary, sum.done)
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
