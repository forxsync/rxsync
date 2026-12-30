package org.rxsync.ui

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R

/**
 * Окна с одним полем ввода, которые переживают поворот экрана: имя файла, имя ключа,
 * пароль, парольная фраза, имя папки.
 *
 * Устроено так же, как [ConfirmDialog]: экран задаёт номер сценария ([show]) и отвечает
 * на него в общем слушателе [ConfirmDialog.listen]. Введённый текст приходит в ответе
 * вместо строки [extra]; при отмене и закрытии окна ответ пустой.
 */
object InputDialog {

    internal const val ARG_HINT = "arg_hint"
    internal const val ARG_INITIAL = "arg_initial"
    internal const val ARG_PASSWORD = "arg_password"
    internal const val ARG_EMPTY_MSG = "arg_empty_msg"

    /**
     * Показывает окно с полем ввода.
     *
     * [initial] — текст поля при открытии; [password] — ввод скрывается звёздочками
     * и не восстанавливается после поворота; [emptyMessage] — сообщение, если поле пустое
     * при нажатии основной кнопки (окно при этом не закрывается).
     */
    fun show(
        activity: FragmentActivity,
        id: String,
        title: CharSequence? = null,
        message: CharSequence? = null,
        hint: CharSequence? = null,
        initial: String = "",
        password: Boolean = false,
        emptyMessage: CharSequence? = null,
        positive: CharSequence? = null,
        negative: CharSequence? = null,
        resultKey: String = ConfirmDialog.RESULT
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(tagOf(id)) != null) return
        val args = Bundle()
        args.putString(ConfirmDialog.ARG_ID, id)
        args.putString(ConfirmDialog.ARG_TITLE, title?.toString())
        args.putString(ConfirmDialog.ARG_MESSAGE, message?.toString())
        args.putString(ConfirmDialog.ARG_POSITIVE, positive?.toString())
        args.putString(ConfirmDialog.ARG_NEGATIVE, negative?.toString())
        args.putString(ARG_HINT, hint?.toString())
        args.putString(ARG_INITIAL, initial)
        args.putBoolean(ARG_PASSWORD, password)
        args.putString(ARG_EMPTY_MSG, emptyMessage?.toString())
        args.putString(ConfirmDialog.ARG_RESULT_KEY, resultKey)
        val f = InputFragment()
        f.arguments = args
        f.show(fm, tagOf(id))
    }

    internal fun tagOf(id: String): String = "rx_input_$id"
}

/**
 * Окно с одним полем ввода (см. [InputDialog]).
 *
 * Поле создаётся по аргументам окна, поэтому после поворота окно снова показывается
 * с тем же заголовком и подсказкой. Обычный ввод при повороте сохраняется, пароль —
 * нет: он не попадает в сохранённое состояние экрана.
 */
class InputFragment : DialogFragment() {

    /** Ответ уже отправлен: закрытие окна после нажатия кнопки отменой не считается. */
    private var answered = false

    private var input: EditText? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val a = requireArguments()
        val ctx = requireContext()
        val edit = EditText(ctx)
        edit.id = R.id.dialog_input
        edit.setSingleLine(true)
        val initial = a.getString(InputDialog.ARG_INITIAL).orEmpty()
        edit.setText(initial)
        val hint = a.getString(InputDialog.ARG_HINT)
        if (hint != null) edit.hint = hint
        if (a.getBoolean(InputDialog.ARG_PASSWORD, false)) {
            edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            // Явно прячем ввод звёздочками: на части прошивок одного inputType мало.
            edit.transformationMethod = PasswordTransformationMethod.getInstance()
            // Пароль не должен попадать в сохранённое состояние экрана (поворот, смерть процесса).
            edit.isSaveEnabled = false
        } else {
            edit.inputType = InputType.TYPE_CLASS_TEXT
        }
        val density = ctx.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val box = FrameLayout(ctx)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(edit)
        input = edit

        val b = ThemedDialog.Builder(ctx)
        a.getString(ConfirmDialog.ARG_TITLE)?.let { b.setTitle(it) }
        a.getString(ConfirmDialog.ARG_MESSAGE)?.let { b.setMessage(it) }
        b.setView(box)
        a.getString(ConfirmDialog.ARG_POSITIVE)?.let { b.setPositiveButton(it, null) }
        a.getString(ConfirmDialog.ARG_NEGATIVE)?.let { b.setNegativeButton(it, null) }
        val dlg = b.create()
        dlg.setOnShowListener {
            ThemedDialog.applyTo(dlg)
            dlg.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener { onPositive() }
            dlg.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener {
                answer(ConfirmDialog.ACTION_NEGATIVE, null)
                dismissAllowingStateLoss()
            }
        }
        return dlg
    }

    private fun onPositive() {
        val a = arguments ?: return
        val text = input?.text?.toString().orEmpty()
        val emptyMsg = a.getString(InputDialog.ARG_EMPTY_MSG)
        if (emptyMsg != null && text.trim().isEmpty()) {
            Toast.makeText(requireContext(), emptyMsg, Toast.LENGTH_SHORT).show()
            return
        }
        answer(ConfirmDialog.ACTION_POSITIVE, text)
        dismissAllowingStateLoss()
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
