package org.rxsync.ui

import android.app.Dialog
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity

/**
 * Окно выбора времени (системное окно в 24-часовом виде), которое переживает поворот
 * экрана: время в строке расписания.
 *
 * Устроено так же, как [ConfirmDialog]: экран задаёт номер сценария ([show]) и отвечает
 * на него в общем слушателе [ConfirmDialog.listen]. Выбранное время приходит действием
 * [ConfirmDialog.ACTION_POSITIVE] строкой «часы|минуты»; отмена — [ConfirmDialog.ACTION_CANCEL].
 */
object TimePickDialog {

    internal const val ARG_HOUR = "arg_hour"
    internal const val ARG_MINUTE = "arg_minute"

    /** Показывает выбор времени; [hour] и [minute] — время при открытии. */
    fun show(
        activity: FragmentActivity,
        id: String,
        hour: Int,
        minute: Int,
        resultKey: String = ConfirmDialog.RESULT
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(tagOf(id)) != null) return
        val args = Bundle()
        args.putString(ConfirmDialog.ARG_ID, id)
        args.putInt(ARG_HOUR, hour)
        args.putInt(ARG_MINUTE, minute)
        args.putString(ConfirmDialog.ARG_RESULT_KEY, resultKey)
        val f = TimePickFragment()
        f.arguments = args
        f.show(fm, tagOf(id))
    }

    internal fun tagOf(id: String): String = "rx_time_$id"

    /** Время из строки ответа «часы|минуты»; null, если строка не подходит. */
    fun parse(extra: String?): Pair<Int, Int>? {
        val text = extra ?: return null
        val sep = text.indexOf('|')
        if (sep <= 0) return null
        val hour = text.substring(0, sep).toIntOrNull() ?: return null
        val minute = text.substring(sep + 1).toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }
}

/**
 * Окно выбора времени (см. [TimePickDialog]). Показывается системным окном выбора
 * времени; время при открытии берётся из аргументов, поэтому после поворота окно
 * показывает то же время, что и в строке расписания.
 */
class TimePickFragment : DialogFragment() {

    /** Ответ уже отправлен: закрытие окна после выбора отменой не считается. */
    private var answered = false

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val a = requireArguments()
        val hour = a.getInt(TimePickDialog.ARG_HOUR, 0)
        val minute = a.getInt(TimePickDialog.ARG_MINUTE, 0)
        val dlg = TimePickerDialog(requireContext(), { _, h, m ->
            answer(ConfirmDialog.ACTION_POSITIVE, "$h|$m")
        }, hour, minute, true)
        dlg.setCanceledOnTouchOutside(true)
        return dlg
    }

    private fun answer(action: String, extra: String?) {
        if (answered) return
        answered = true
        val a = arguments ?: return
        val id = a.getString(ConfirmDialog.ARG_ID) ?: return
        val resultKey = a.getString(ConfirmDialog.ARG_RESULT_KEY) ?: ConfirmDialog.RESULT
        ConfirmDialog.send(parentFragmentManager, resultKey, id, action, extra)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        // Окно закрыто без выбора: кнопка «Назад» или касание мимо окна.
        answer(ConfirmDialog.ACTION_CANCEL, null)
    }
}
