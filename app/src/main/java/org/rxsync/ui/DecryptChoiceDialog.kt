package org.rxsync.ui

import android.app.Dialog
import android.content.DialogInterface
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R

/**
 * Окно «Выберите данные для расшифровки», которое переживает поворот экрана.
 *
 * Устроено так же, как [ConfirmDialog]: экран задаёт номер сценария ([show]) и отвечает
 * на него в общем слушателе [ConfirmDialog.listen]. Строки окна (заголовки разделов,
 * пояснения и строки выбора) передаются аргументами, поэтому после поворота окно
 * выглядит так же. Выбор строки приходит действием [ConfirmDialog.ACTION_SELECT]
 * с ключом строки ([Entry.key]) в строке extra; закрытие окна — действием
 * [ConfirmDialog.ACTION_CANCEL].
 */
object DecryptChoiceDialog {

    /** Заголовок раздела (жирный). */
    const val KIND_LABEL = 0

    /** Пояснение (мелкий серый текст). */
    const val KIND_NOTE = 1

    /** Строка выбора: нажатие отдаёт экрану [Entry.key]. */
    const val KIND_ITEM = 2

    /**
     * Строка окна: [where] — вторая строка под заголовком; [key] — ответ экрану;
     * [top] — отступ сверху (в dp) для заголовков и пояснений.
     */
    class Entry(
        val kind: Int,
        val title: String,
        val where: String = "",
        val key: String = "",
        val top: Int = 4
    )

    internal const val ARG_KIND = "kind"
    internal const val ARG_TITLE = "title"
    internal const val ARG_WHERE = "where"
    internal const val ARG_KEY = "key"
    internal const val ARG_TOP = "top"
    internal const val ARG_ENTRIES = "arg_entries"
    internal const val ARG_ID = "arg_id"
    internal const val ARG_RESULT_KEY = "arg_result_key"

    /** Показывает окно выбора данных для расшифровки. */
    fun show(
        activity: FragmentActivity,
        id: String,
        entries: List<Entry>,
        resultKey: String = ConfirmDialog.RESULT
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(tagOf(id)) != null) return
        val list = ArrayList<Bundle>(entries.size)
        for (e in entries) {
            val b = Bundle()
            b.putInt(ARG_KIND, e.kind)
            b.putString(ARG_TITLE, e.title)
            b.putString(ARG_WHERE, e.where)
            b.putString(ARG_KEY, e.key)
            b.putInt(ARG_TOP, e.top)
            list.add(b)
        }
        val args = Bundle()
        args.putString(ARG_ID, id)
        args.putString(ARG_RESULT_KEY, resultKey)
        args.putParcelableArrayList(ARG_ENTRIES, list)
        val f = DecryptChoiceFragment()
        f.arguments = args
        f.show(fm, tagOf(id))
    }

    internal fun tagOf(id: String): String = "rx_decrypt_$id"
}

/**
 * Окно выбора данных для расшифровки (см. [DecryptChoiceDialog]). Строки берутся
 * из аргументов, поэтому после поворота окно показывает тот же список.
 */
class DecryptChoiceFragment : DialogFragment() {

    /** Ответ уже отправлен: закрытие окна после выбора отменой не считается. */
    private var answered = false

    @Suppress("DEPRECATION")
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val a = requireArguments()
        val ctx = requireContext()
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt().coerceAtLeast(1)
        val pal = AppTheme.palette()
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        val pad = dp(16)
        box.setPadding(pad, dp(6), pad, dp(6))
        val entries = a.getParcelableArrayList<Bundle>(DecryptChoiceDialog.ARG_ENTRIES).orEmpty()

        fun label(text: String, size: Float, color: Int, bold: Boolean, top: Int) {
            val tv = TextView(ctx)
            tv.text = text
            tv.textSize = size
            tv.setTextColor(color)
            if (bold) tv.setTypeface(tv.typeface, Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(top)
            tv.layoutParams = lp
            box.addView(tv)
        }

        fun item(title: String, where: String, key: String) {
            val row = LinearLayout(ctx)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(0, dp(8), 0, dp(8))
            try {
                val out = TypedValue()
                if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
                    row.setBackgroundResource(out.resourceId)
                }
            } catch (ignored: Exception) {
                // Фон строки по умолчанию, если тема не задала атрибут.
            }
            val t = TextView(ctx)
            t.text = title
            t.textSize = 15f
            t.setTextColor(pal.accent)
            row.addView(t)
            if (where.isNotEmpty()) {
                val w = TextView(ctx)
                w.text = where
                w.textSize = 12f
                w.setTypeface(Typeface.MONOSPACE)
                w.setTextColor(pal.textSecondary)
                row.addView(w)
            }
            row.setOnClickListener {
                answer(ConfirmDialog.ACTION_SELECT, key)
                dismissAllowingStateLoss()
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            row.layoutParams = lp
            box.addView(row)
        }

        for (e in entries) {
            val kind = e.getInt(DecryptChoiceDialog.ARG_KIND, DecryptChoiceDialog.KIND_LABEL)
            val title = e.getString(DecryptChoiceDialog.ARG_TITLE).orEmpty()
            val where = e.getString(DecryptChoiceDialog.ARG_WHERE).orEmpty()
            val key = e.getString(DecryptChoiceDialog.ARG_KEY).orEmpty()
            val top = e.getInt(DecryptChoiceDialog.ARG_TOP, 4)
            when (kind) {
                DecryptChoiceDialog.KIND_LABEL -> label(title, 14f, pal.textPrimary, true, top)
                DecryptChoiceDialog.KIND_NOTE -> label(title, 12f, pal.textSecondary, false, top)
                else -> item(title, where, key)
            }
        }

        val scroll = ScrollView(ctx)
        scroll.addView(box)
        val b = ThemedDialog.Builder(ctx)
        b.setTitle(R.string.settings_restore_title)
        b.setView(scroll)
        b.setNegativeButton(R.string.common_close, null)
        val dlg = b.create()
        dlg.setOnShowListener {
            ThemedDialog.applyTo(dlg)
            dlg.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener {
                answer(ConfirmDialog.ACTION_CANCEL, null)
                dismissAllowingStateLoss()
            }
        }
        return dlg
    }

    private fun answer(action: String, extra: String?) {
        if (answered) return
        answered = true
        val a = arguments ?: return
        val id = a.getString(DecryptChoiceDialog.ARG_ID) ?: return
        val resultKey = a.getString(DecryptChoiceDialog.ARG_RESULT_KEY) ?: ConfirmDialog.RESULT
        ConfirmDialog.send(parentFragmentManager, resultKey, id, action, extra)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        // Окно закрыто без выбора: кнопка «Назад» или касание мимо окна.
        answer(ConfirmDialog.ACTION_CANCEL, null)
    }
}
