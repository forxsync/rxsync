package org.rxsync.ui

import android.app.Activity
import android.graphics.Paint
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityRestoreBinding

/**
 * Ход восстановления: строка состояния (процент, «Файл N из M», имя файла) и полоски
 * этапов текущего файла — скачивание и расшифровка. Значения — из [RestoreState].
 */
class RestoreProgressUi(
    private val activity: Activity,
    private val binding: ActivityRestoreBinding,
    private val state: RestoreState
) {

    /** Последнее подрезанное имя и ширина, для которой оно подрезано. */
    private var fittedName = ""
    private var fittedText = ""
    private var fittedFor = -1f

    /** Перерисовывает строку состояния и полоски этапов по состоянию экрана. */
    fun render() {
        val mark = RestoreRules.spinMark(state.spinFrame)
        val head = StatusText.head(mark, state.progressPercent, state.progressText)
        binding.restoreStatus.text = if (state.progressName.isEmpty()) head
            else StatusText.full(head, state.progressName, fitStatusName(state.progressName))
        // Две полоски хода текущего файла: скачивание объекта с сервера и расшифровка.
        val dl = state.progressDownload.coerceIn(-1, 100)
        showStage(binding.restoreDlLabel, binding.restoreDlBar, dl >= 0,
            activity.getString(R.string.restore_stage_download), dl)
        val dec = state.progressDecrypt.coerceIn(-1, 100)
        showStage(binding.restoreDecLabel, binding.restoreDecBar, dec >= 0,
            activity.getString(R.string.restore_stage_decrypt), dec)
    }

    /** Скрывает полоски этапов (до начала и после окончания восстановления). */
    fun hide() {
        val gone = View.GONE
        if (binding.restoreDlLabel.visibility != gone) binding.restoreDlLabel.visibility = gone
        if (binding.restoreDlBar.visibility != gone) binding.restoreDlBar.visibility = gone
        if (binding.restoreDecLabel.visibility != gone) binding.restoreDecLabel.visibility = gone
        if (binding.restoreDecBar.visibility != gone) binding.restoreDecBar.visibility = gone
    }

    /** Имя файла по ширине строки статуса; длинное подрезается посередине «...». */
    private fun fitStatusName(name: String): String {
        val max = binding.restoreStatus.width - binding.restoreStatus.totalPaddingLeft -
            binding.restoreStatus.totalPaddingRight
        if (max <= 0 || name.isEmpty()) return name
        val width = max.toFloat()
        if (name == fittedName && width == fittedFor) return fittedText
        val paint = binding.restoreStatus.paint
        var out = name
        if (paint.measureText(name) > width) {
            val dots = "..."
            val room = width - paint.measureText(dots)
            // Ищем, сколько знаков имени помещается: половина с начала, половина с конца.
            var lo = 0
            var hi = name.length
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (keptWidth(paint, name, mid) <= room) lo = mid else hi = mid - 1
            }
            val head = (lo + 1) / 2
            val tail = lo / 2
            out = name.substring(0, head) + dots + name.substring(name.length - tail)
        }
        fittedName = name
        fittedFor = width
        fittedText = out
        return out
    }

    /** Ширина имени [text], если оставить [kept] знаков: поровну с начала и с конца. */
    private fun keptWidth(paint: Paint, text: String, kept: Int): Float {
        val head = (kept + 1) / 2
        val tail = kept / 2
        return paint.measureText(text, 0, head) + paint.measureText(text, text.length - tail, text.length)
    }

    /** Подпись с процентом и полоска этапа; при [show] = false оба вида скрыты. */
    private fun showStage(label: TextView, bar: ProgressBar, show: Boolean, title: String, percent: Int) {
        if (!show) {
            if (label.visibility != View.GONE) label.visibility = View.GONE
            if (bar.visibility != View.GONE) bar.visibility = View.GONE
            return
        }
        val text = "$title · $percent%"
        if (label.visibility != View.VISIBLE) label.visibility = View.VISIBLE
        if (label.text.toString() != text) label.text = text
        if (bar.visibility != View.VISIBLE) bar.visibility = View.VISIBLE
        if (bar.progress != percent) bar.progress = percent
    }
}

/**
 * Тексты строки статуса восстановления — без Android, чтобы их можно было
 * проверить юнит-тестом на JVM.
 */
object StatusText {

    /**
     * Первая строка статуса: значок хода, процент и, если есть, ход словами
     * («Файл 3 из 10») через разделитель « · ».
     */
    fun head(mark: String, percent: Int, progressText: String): String =
        if (progressText.isEmpty()) "$mark  $percent%"
        else "$mark  $percent% · $progressText"

    /**
     * Полный текст статуса: первая строка [head], а если имя файла не пустое —
     * вторая строка с уже подогнанным по ширине именем [fittedName].
     */
    fun full(head: String, name: String, fittedName: String): String =
        if (name.isEmpty()) head else head + "\n" + fittedName
}
