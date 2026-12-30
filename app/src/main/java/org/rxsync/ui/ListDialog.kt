package org.rxsync.ui

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity

/**
 * Окна со списком пунктов (меню и выбор одного из нескольких), которые переживают
 * поворот экрана.
 *
 * Устроено так же, как [ConfirmDialog]: экран задаёт номер сценария ([show]) и отвечает
 * на него в общем слушателе [ConfirmDialog.listen]. Выбранный пункт приходит в ответе
 * действием [ConfirmDialog.ACTION_SELECT] с номером пункта в строке [extra].
 */
object ListDialog {

    internal const val ARG_ITEMS = "arg_items"
    internal const val ARG_SELECTED = "arg_selected"
    internal const val ARG_CANCEL = "arg_cancel"

    /**
     * Показывает окно со списком.
     *
     * [selected] — номер отмеченного пункта для выбора одного из нескольких;
     * -1 — просто список пунктов (меню). [cancel] — подпись кнопки отмены (обычно
     * не нужна: меню закрывается выбором пункта или касанием мимо окна).
     */
    fun show(
        activity: FragmentActivity,
        id: String,
        title: CharSequence? = null,
        items: List<CharSequence>,
        selected: Int = -1,
        cancel: CharSequence? = null,
        resultKey: String = ConfirmDialog.RESULT
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(tagOf(id)) != null) return
        val args = Bundle()
        args.putString(ConfirmDialog.ARG_ID, id)
        args.putString(ConfirmDialog.ARG_TITLE, title?.toString())
        args.putStringArrayList(ARG_ITEMS, ArrayList(items.map { it.toString() }))
        args.putInt(ARG_SELECTED, selected)
        args.putString(ARG_CANCEL, cancel?.toString())
        args.putString(ConfirmDialog.ARG_RESULT_KEY, resultKey)
        val f = ListFragment()
        f.arguments = args
        f.show(fm, tagOf(id))
    }

    internal fun tagOf(id: String): String = "rx_list_$id"
}

/**
 * Окно со списком пунктов (см. [ListDialog]). Пункты берутся из аргументов,
 * поэтому после поворота окно показывает тот же список.
 */
class ListFragment : DialogFragment() {

    /** Ответ уже отправлен: закрытие окна после выбора отменой не считается. */
    private var answered = false

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val a = requireArguments()
        val ctx = requireContext()
        val items = a.getStringArrayList(ListDialog.ARG_ITEMS)?.toTypedArray() ?: emptyArray()
        val selected = a.getInt(ListDialog.ARG_SELECTED, -1)
        val b = ThemedDialog.Builder(ctx)
        a.getString(ConfirmDialog.ARG_TITLE)?.let { b.setTitle(it) }
        if (selected >= 0) {
            b.setSingleChoiceItems(items, selected) { _, which -> choose(which) }
        } else {
            b.setItems(items) { _, which -> choose(which) }
        }
        val cancel = a.getString(ListDialog.ARG_CANCEL)
        if (cancel != null) b.setNegativeButton(cancel, null)
        val dlg = b.create()
        if (cancel != null) {
            dlg.setOnShowListener {
                ThemedDialog.applyTo(dlg)
                dlg.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener {
                    answer(ConfirmDialog.ACTION_CANCEL, null)
                    dismissAllowingStateLoss()
                }
            }
        }
        return dlg
    }

    private fun choose(position: Int) {
        answer(ConfirmDialog.ACTION_SELECT, position.toString())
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
        answer(ConfirmDialog.ACTION_CANCEL, null)
    }
}
