package org.rxsync.ui

import android.view.View
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityRestoreBinding
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RestoreSessions
import org.rxsync.util.appScope

/**
 * Запуск и ход восстановления на экране архива: проверки перед стартом, файл журнала,
 * вращающаяся метка хода, полоски этапов текущего файла, итог и его строка, кнопки
 * «Остановить» и «Закрыть» и вид экрана после пересоздания.
 */
class RestoreRunUi(
    private val activity: RestoreActivity,
    private val binding: ActivityRestoreBinding,
    private val state: RestoreState,
    private val sessions: RestoreSessions,
    private val profile: Profile,
    private val progress: RestoreProgressUi,
    /** Запомнить выбранную папку назначения для следующего раза. */
    private val saveDest: () -> Unit,
    /** Перерисовать кнопку «Восстановить» по текущим значениям. */
    private val updateStart: () -> Unit,
    /** Показать список архивов заново. */
    private val buildArchiveRows: () -> Unit,
    /** Показать или спрятать блок «Откуда восстановить». */
    private val showSource: (Boolean, String?) -> Unit,
    /** Дописать строку в журнал экрана. */
    private val appendLog: (String) -> Unit
) {

    /** Знаки вращающейся метки хода восстановления. */
    private val spinFrames = arrayOf("|", "/", "—", "\\")

    /** Вращение метки хода: одна задача на запуск восстановления. */
    private var spinJob: Job? = null

    /** Нажатие «Восстановить»: проверки, журнал, работа в фоне, ход и итог. */
    fun startRestore() {
        if (state.running) return
        val f = state.selected ?: return
        val m = f.manifest
        val key = f.dataKey
        when (RestoreRules.startBlock(
            opened = m != null && key != null,
            destLocal = state.destLocal,
            serverPath = state.destServerPath,
            deviceDirSet = state.destDeviceDir != null
        )) {
            RestoreRules.Block.PASS_FIRST -> {
                // Архив выбран, но закрыт паролем: сначала «Открыть архив», потом восстановление.
                Toast.makeText(
                    activity, activity.getString(R.string.restore_enter_pass_first), Toast.LENGTH_LONG
                ).show()
                return
            }
            RestoreRules.Block.SERVER_FOLDER -> {
                Toast.makeText(
                    activity, activity.getString(R.string.restore_pick_server_folder), Toast.LENGTH_SHORT
                ).show()
                return
            }
            RestoreRules.Block.NO_DEVICE_DIR -> return
            RestoreRules.Block.NONE -> Unit
        }
        // Страховка для компилятора: в ветке NONE архив уже открыт.
        if (m == null || key == null) return
        saveDest()
        // После нажатия «Остановить» сессии остаются с отметкой остановки — снимаем её.
        sessions.resetCancel()
        state.running = true
        state.stopping = false
        state.finishStatus = null
        state.finishToast = false
        state.progressShown = false
        state.progressText = ""
        state.progressName = ""
        state.progressDownload = -1
        state.progressDecrypt = 0
        startSpin()
        showRunningUi()
        val skip = binding.restoreSkip.isChecked
        val archiveDir = f.archiveDir
        val destIsLocal = state.destLocal
        val destDir = if (destIsLocal) state.destDeviceDir else null
        val destPath = if (destIsLocal) null else state.destServerPath
        val logFile = File(activity.filesDir, "restore_${profile.id}.txt")
        val logArchive = activity.getString(R.string.restore_log_archive, archiveDir)
        val logDest = if (destIsLocal) {
            activity.getString(R.string.restore_log_dest_local, destDir?.absolutePath ?: "")
        } else {
            activity.getString(R.string.restore_log_dest_server, destPath ?: "")
        }
        val prompt = HostKeyPromptUi.create()
        val listener = object : RestoreRunner.Listener {
            override fun onProgress(p: RestoreRunner.Progress) {
                state.progressPercent = p.percent
                state.progressText = p.text
                state.progressName = p.name
                state.progressDownload = p.download
                state.progressDecrypt = p.decrypt
                state.progressShown = true
                state.host?.let { h -> h.uiScope.launch { if (state.running) progress.render() } }
            }
        }
        appScope.launch {
            var res: RestoreRunner.Result? = null
            var err: String? = null
            try {
                val w = BufferedWriter(OutputStreamWriter(FileOutputStream(logFile, false), "UTF-8"))
                try {
                    val log = { line: String ->
                        appendLog(line)
                        try {
                            w.write(line)
                            w.write("\n")
                            w.flush()
                        } catch (e: Exception) {
                            Diag.warn("RestoreActivity", e)
                        }
                    }
                    log(logArchive)
                    log(logDest)
                    val src = sessions.forSide(f.local, prompt, log)
                    val up = if (destIsLocal) null else sessions.forSide(false, prompt, log)
                    res = RestoreRunner.restore(
                        activity, src, archiveDir, m, key,
                        destIsLocal, destDir, destPath, up, skip, listener, log
                    )
                } finally {
                    try {
                        w.close()
                    } catch (e: Exception) {
                        Diag.warn("RestoreActivity", e)
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            val r = res
            val ee = err
            withContext(Dispatchers.Main) { finishRestore(ee, r) }
        }
    }

    /** Выход с экрана во время восстановления: только после явного подтверждения. */
    fun confirmStopRestore() {
        if (activity.isFinishing || activity.isDestroyed) return
        ConfirmDialog.show(
            activity,
            CONFIRM_STOP_RESTORE,
            title = activity.getString(R.string.restore_stop_confirm_title),
            message = activity.getString(R.string.restore_stop_confirm_text),
            positive = activity.getString(R.string.restore_stop),
            negative = activity.getString(R.string.restore_stop_confirm_keep)
        )
    }

    /** Нажатие «Остановить»: сессии получают отметку остановки, строка состояния меняется. */
    fun stopRestore() {
        if (!state.running) return
        state.stopping = true
        sessions.cancelAll()
        state.progressShown = false
        binding.restoreStatus.text = activity.getString(R.string.restore_stopping)
        binding.restoreStop.isEnabled = false
    }

    /** Строка хода: «| 37% · Файл 29 из 35: имя» — метка вращается, пока идёт работа. */
    fun renderProgress() = progress.render()

    private fun hideStages() = progress.hide()

    private fun finishRestore(err: String?, res: RestoreRunner.Result?) {
        state.running = false
        state.stopping = false
        state.progressShown = false
        state.finishStatus = buildFinishStatus(err, res)
        state.finishToast = err == null && res != null && !res.stopped
        // Экран мог быть пересоздан во время восстановления: итог покажет видимый экран.
        if (state.host === activity) applyFinishedUi()
    }

    /** Итог восстановления строкой: ошибка или счётчики и папка назначения. */
    private fun buildFinishStatus(err: String?, res: RestoreRunner.Result?): String {
        if (err != null) return activity.getString(R.string.restore_error, err)
        val r = res ?: return ""
        val parts = ArrayList<String>()
        if (state.destLocal) {
            parts.add(
                activity.getString(
                    R.string.restore_done_local, Fmt.files(activity, r.restored), Fmt.bytes(activity, r.bytes)
                )
            )
            if (r.skipped > 0) parts.add(activity.getString(R.string.restore_done_skipped, r.skipped))
        } else {
            parts.add(
                activity.getString(
                    R.string.restore_done_server, Fmt.files(activity, r.restored), Fmt.bytes(activity, r.bytes)
                )
            )
            if (!r.stopped) parts.add(activity.getString(R.string.restore_done_sent, r.sent))
        }
        if (r.missing > 0) parts.add(activity.getString(R.string.restore_done_missing, r.missing))
        if (r.failed > 0) parts.add(activity.getString(R.string.restore_done_failed, r.failed))
        if (r.stopped) parts.add(activity.getString(R.string.restore_done_stopped))
        val text = parts.joinToString(", ") + "."
        val where = if (state.destLocal) {
            activity.getString(R.string.restore_done_where_local, state.destDeviceDir?.absolutePath ?: "")
        } else {
            activity.getString(R.string.restore_done_where_server, state.destServerPath ?: "")
        }
        return activity.getString(R.string.restore_status_two_lines, text, where)
    }

    /** Вид экрана после окончания восстановления. */
    fun applyFinishedUi() {
        hideStages()
        binding.restoreStop.visibility = View.GONE
        binding.restoreStop.isEnabled = true
        binding.restoreClose.visibility = View.VISIBLE
        updateStart()
        binding.restoreStatus.text = state.finishStatus ?: ""
        if (state.finishToast) {
            state.finishToast = false
            Toast.makeText(activity, activity.getString(R.string.restore_done_toast), Toast.LENGTH_SHORT).show()
        }
    }

    /** Кнопки и строка состояния, пока восстановление идёт. */
    private fun showRunningUi() {
        binding.restoreStart.isEnabled = false
        binding.restoreStop.visibility = View.VISIBLE
        binding.restoreStop.isEnabled = !state.stopping
        binding.restoreClose.visibility = View.GONE
        binding.restoreStatus.text = if (state.stopping) activity.getString(R.string.restore_stopping)
            else activity.getString(R.string.restore_starting)
    }

    /** Вращение метки хода: одна задача на запуск; по окончании показывает итог. */
    private fun startSpin() {
        spinJob?.cancel()
        spinJob = activity.uiScope.launch {
            while (state.running) {
                if (state.progressShown) renderProgress()
                state.spinFrame = RestoreRules.nextSpin(state.spinFrame, spinFrames.size)
                delay(250)
            }
            // Восстановление закончилось — в том числе на прежнем экране после пересоздания.
            if (state.finishStatus != null && state.host === activity) applyFinishedUi()
        }
    }

    /** Экран пересоздан во время восстановления: список, кнопки и ход из состояния. */
    fun showRunningAfterRecreate() {
        buildArchiveRows()
        showSource(false, null)
        showRunningUi()
        startSpin()
        renderProgress()
    }

    companion object {
        /** Окно подтверждения выхода во время восстановления. */
        const val CONFIRM_STOP_RESTORE = "restore:stop"
    }
}
