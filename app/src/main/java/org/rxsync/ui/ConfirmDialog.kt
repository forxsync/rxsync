package org.rxsync.ui

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.LifecycleOwner

/** Окна сообщений и подтверждений, переживающие поворот экрана: экран задаёт номер сценария
 * ([show]) и подписывается на ответы ([listen]). */
object ConfirmDialog {

    const val ACTION_POSITIVE = "positive"
    const val ACTION_NEGATIVE = "negative"
    const val ACTION_NEUTRAL = "neutral"
    const val ACTION_CANCEL = "cancel"

    const val ACTION_SELECT = "select"

    /** Ключ общего канала ответов: окна экрана отвечают в него. */
    internal const val RESULT = "rx_confirm"
    private const val KEY_ID = "id"
    private const val KEY_ACTION = "action"
    private const val KEY_EXTRA = "extra"

    internal const val ARG_ID = "arg_id"
    internal const val ARG_TITLE = "arg_title"
    internal const val ARG_MESSAGE = "arg_message"
    internal const val ARG_POSITIVE = "arg_positive"
    internal const val ARG_NEGATIVE = "arg_negative"
    internal const val ARG_NEUTRAL = "arg_neutral"
    internal const val ARG_CHECKBOX = "arg_checkbox"
    internal const val ARG_EXTRA = "arg_extra"
    internal const val ARG_RESULT_KEY = "arg_result_key"

    fun show(
        activity: FragmentActivity,
        id: String,
        title: CharSequence? = null,
        message: CharSequence? = null,
        positive: CharSequence? = null,
        negative: CharSequence? = null,
        neutral: CharSequence? = null,
        extra: String? = null,
        resultKey: String = RESULT,
        checkbox: CharSequence? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(tagOf(id)) != null) return
        val args = Bundle()
        args.putString(ARG_ID, id)
        args.putString(ARG_TITLE, title?.toString())
        args.putString(ARG_MESSAGE, message?.toString())
        args.putString(ARG_POSITIVE, positive?.toString())
        args.putString(ARG_NEGATIVE, negative?.toString())
        args.putString(ARG_NEUTRAL, neutral?.toString())
        args.putString(ARG_EXTRA, extra)
        args.putString(ARG_RESULT_KEY, resultKey)
        args.putString(ARG_CHECKBOX, checkbox?.toString())
        val f = ConfirmFragment()
        f.arguments = args
        f.show(fm, tagOf(id))
    }

    /** Подписка на ответы окон: вызывать в onCreate, до выхода экрана на передний план. */
    fun listen(
        fm: FragmentManager,
        owner: LifecycleOwner,
        resultKey: String = RESULT,
        onResult: (id: String, action: String, extra: String?) -> Unit
    ) {
        fm.setFragmentResultListener(resultKey, owner) { _, b ->
            val id = b.getString(KEY_ID) ?: return@setFragmentResultListener
            val action = b.getString(KEY_ACTION) ?: return@setFragmentResultListener
            onResult(id, action, b.getString(KEY_EXTRA))
        }
    }

    fun listen(
        activity: FragmentActivity,
        onResult: (id: String, action: String, extra: String?) -> Unit
    ) {
        listen(activity.supportFragmentManager, activity, RESULT, onResult)
    }

    internal fun tagOf(id: String): String = "rx_confirm_$id"

    internal fun send(fm: FragmentManager, resultKey: String, id: String, action: String, extra: String?) {
        val result = Bundle()
        result.putString(KEY_ID, id)
        result.putString(KEY_ACTION, action)
        result.putString(KEY_EXTRA, extra)
        try {
            fm.setFragmentResult(resultKey, result)
        } catch (ignored: IllegalStateException) {
            // Экран уже сохраняет состояние (поворот в момент нажатия) — ответ некому отдать.
        }
    }
}

/** Окно сообщения или подтверждения (см. [ConfirmDialog]). */
class ConfirmFragment : DialogFragment() {

    private var answered = false

    /** Галка под сообщением (если задана в окне): её состояние уходит в ответ вместо extra. */
    private var checkBox: android.widget.CheckBox? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val a = requireArguments()
        val ctx = requireContext()
        val b = ThemedDialog.Builder(ctx)
        a.getString(ConfirmDialog.ARG_TITLE)?.let { b.setTitle(it) }
        val check = a.getString(ConfirmDialog.ARG_CHECKBOX)
        val message = a.getString(ConfirmDialog.ARG_MESSAGE)
        if (check == null) {
            message?.let { b.setMessage(it) }
        } else {
            // Сообщение с галкой «Больше не показывать»: свой вид вместо обычного текста окна.
            val box = android.widget.LinearLayout(ctx)
            box.orientation = android.widget.LinearLayout.VERTICAL
            val d = ctx.resources.displayMetrics.density
            val pad = (20 * d).toInt()
            box.setPadding(pad, (8 * d).toInt(), pad, 0)
            if (message != null) {
                val msg = android.widget.TextView(ctx)
                msg.text = message
                msg.textSize = 15f
                msg.setTextColor(AppTheme.palette().textPrimary)
                box.addView(msg)
            }
            val cb = android.widget.CheckBox(ctx)
            cb.text = check
            cb.textSize = 14f
            cb.isChecked = false
            cb.setTextColor(AppTheme.palette().textPrimary)
            val lp = android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = (8 * d).toInt()
            box.addView(cb, lp)
            checkBox = cb
            b.setView(box)
        }
        a.getString(ConfirmDialog.ARG_POSITIVE)?.let { text ->
            b.setPositiveButton(text) { _, _ -> answer(ConfirmDialog.ACTION_POSITIVE) }
        }
        a.getString(ConfirmDialog.ARG_NEGATIVE)?.let { text ->
            b.setNegativeButton(text) { _, _ -> answer(ConfirmDialog.ACTION_NEGATIVE) }
        }
        a.getString(ConfirmDialog.ARG_NEUTRAL)?.let { text ->
            b.setNeutralButton(text) { _, _ -> answer(ConfirmDialog.ACTION_NEUTRAL) }
        }
        return b.create()
    }

    private fun answer(action: String) {
        if (answered) return
        answered = true
        val a = arguments ?: return
        val id = a.getString(ConfirmDialog.ARG_ID) ?: return
        val resultKey = a.getString(ConfirmDialog.ARG_RESULT_KEY) ?: ConfirmDialog.RESULT
        val cb = checkBox
        val extra = if (cb != null) (if (cb.isChecked) "1" else "0") else a.getString(ConfirmDialog.ARG_EXTRA)
        ConfirmDialog.send(parentFragmentManager, resultKey, id, action, extra)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        // Окно закрыто без выбора: кнопка «Назад» или касание мимо окна.
        answer(ConfirmDialog.ACTION_CANCEL)
    }
}
