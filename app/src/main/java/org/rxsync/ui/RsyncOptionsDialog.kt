package org.rxsync.ui

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.sync.RsyncOptionValues

/** Справочник опций rsync и окно их выбора, переживающее поворот; ответ приходит в
 * [ConfirmDialog.listen] со списком опций через пробел. */
object RsyncOptionsDialog {

    class Opt(
        val flag: String,
        @StringRes val title: Int,
        @StringRes val desc: Int,
        val service: Boolean = false,
        val value: Boolean = false,
        @StringRes val hint: Int = 0
    )

    val ALL = listOf(
        Opt("-v", R.string.rsopt_verbose_output, R.string.rsopt_list_which_files_are_transferred),
        Opt("-r", R.string.rsopt_recursive, R.string.rsopt_walk_folders_recursively),
        Opt("-t", R.string.rsopt_preserve_times, R.string.rsopt_preserve_modification_times),
        Opt("-h", R.string.rsopt_human_readable_sizes, R.string.rsopt_human_readable_sizes_2),
        Opt("-z", R.string.rsopt_compression, R.string.rsopt_compress_during_transfer),
        Opt("-a", R.string.rsopt_archive_mode, R.string.rsopt_permissions_owners_times_links_includes),
        Opt("--no-perms", R.string.rsopt_no_permissions, R.string.rsopt_do_not_change_permissions_on_the_receive),
        Opt("--delete", R.string.rsopt_delete_extra, R.string.rsopt_delete_extra_files_on_the_receiver),
        Opt("--backup", R.string.rsopt_backup, R.string.rsopt_backup_desc),
        Opt("--partial", R.string.rsopt_partial_files, R.string.rsopt_keep_partial_file_on_interruption),
        Opt("-u", R.string.rsopt_do_not_touch_newer, R.string.rsopt_do_not_touch_files_that_are_newer_on_the),
        Opt("-n", R.string.rsopt_dry_run, R.string.rsopt_dry_run_without_changes),
        Opt("--max-size", R.string.rsopt_max_size, R.string.rsopt_max_size_desc, value = true, hint = R.string.rsopt_value_hint),
        Opt("--min-size", R.string.rsopt_min_size, R.string.rsopt_min_size_desc, value = true, hint = R.string.rsopt_value_hint_min),
        Opt("--stats", R.string.rsopt_summary_statistics, R.string.rsopt_service_needed_for_the_log_summary, true),
        Opt("--info=progress2", R.string.rsopt_progress, R.string.rsopt_service_needed_for_percentages_and_speed, true),
        Opt("-8", R.string.rsopt_8_bit_names, R.string.rsopt_service_file_names_in_the_log_without_es, true)
    )

    internal val ARCHIVE_IMPLIED = listOf("-r", "-t", "--no-perms")

    internal const val ARG_CURRENT = "arg_current"
    internal const val ARG_SELECTED = "arg_selected"
    internal const val ARG_VALUES = "arg_values"

    fun show(
        activity: FragmentActivity,
        id: String,
        current: List<String>,
        resultKey: String = ConfirmDialog.RESULT
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(tagOf(id)) != null) return
        val args = Bundle()
        args.putString(ConfirmDialog.ARG_ID, id)
        args.putStringArrayList(ARG_CURRENT, ArrayList(current))
        args.putString(ConfirmDialog.ARG_RESULT_KEY, resultKey)
        val f = RsyncOptionsFragment()
        f.arguments = args
        f.show(fm, tagOf(id))
    }

    internal fun tagOf(id: String): String = "rx_rsync_options_$id"
}

class RsyncOptionsFragment : DialogFragment() {

    private var answered = false

    private val selected = LinkedHashSet<String>()

    private val values = HashMap<String, String>()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val a = requireArguments()
        val ctx = requireContext()
        selected.clear()
        val saved = savedInstanceState?.getStringArrayList(RsyncOptionsDialog.ARG_SELECTED)
        val savedValues = savedInstanceState?.getStringArrayList(RsyncOptionsDialog.ARG_VALUES)
        if (saved != null) {
            selected.addAll(saved)
            for (item in savedValues.orEmpty()) {
                val i = item.indexOf('=')
                if (i > 0) values[item.substring(0, i)] = item.substring(i + 1)
            }
        } else {
            selected.addAll(a.getStringArrayList(RsyncOptionsDialog.ARG_CURRENT).orEmpty())
            // «Опция=значение»: значение — в поле ввода, опция — в набор отмеченных.
            for (o in RsyncOptionsDialog.ALL) {
                if (!o.value) continue
                val hit = selected.firstOrNull { it.startsWith(o.flag + "=") } ?: continue
                selected.remove(hit)
                selected.add(o.flag)
                values[o.flag] = hit.substringAfter("=")
            }
        }
        val dp = ctx.resources.displayMetrics.density
        val grey = attrColor(ctx, android.R.attr.textColorSecondary)
        val normal = attrColor(ctx, android.R.attr.textColorPrimary)

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        val pad = (16 * dp).toInt()
        box.setPadding(pad, pad / 2, pad, pad / 2)

        val header = TextView(ctx)
        header.text = ctx.getString(R.string.profile_options_pick)
        header.textSize = 18f
        header.setTextColor(normal)
        header.setPadding(0, pad / 2, 0, pad / 2)
        box.addView(header)

        val boxes = HashMap<String, CheckBox>()

        fun title(o: RsyncOptionsDialog.Opt): CharSequence {
            val flag = o.flag + " — "
            val s = SpannableString(flag + ctx.getString(o.title))
            s.setSpan(StyleSpan(Typeface.BOLD), 0, flag.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return s
        }

        for (o in RsyncOptionsDialog.ALL) {
            val cb = CheckBox(ctx)
            cb.textSize = 13f
            cb.text = title(o)
            cb.setTextColor(if (o.service) grey else normal)
            if (o.service) {
                cb.isChecked = true
                cb.isEnabled = false
                cb.alpha = 0.6f
            } else {
                cb.isChecked = selected.contains(o.flag)
                cb.setOnCheckedChangeListener { _, checked ->
                    if (checked) selected.add(o.flag) else selected.remove(o.flag)
                }
            }
            box.addView(cb)
            boxes[o.flag] = cb

            if (o.value) {
                val edit = EditText(ctx)
                edit.textSize = 13f
                edit.setText(values[o.flag].orEmpty())
                edit.hint = ctx.getString(if (o.hint != 0) o.hint else R.string.rsopt_value_hint)
                edit.inputType = InputType.TYPE_CLASS_TEXT
                edit.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                val left = (32 * dp).toInt()
                edit.setPadding(left, edit.paddingTop, 0, edit.paddingBottom)
                edit.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        val text = s?.toString().orEmpty()
                        values[o.flag] = text
                        // Значение введено — опция сама становится отмеченной.
                        if (text.isNotBlank() && cb.isChecked != true) cb.isChecked = true
                    }
                })
                box.addView(edit)
            }

            val desc = TextView(ctx)
            desc.text = ctx.getString(o.desc)
            desc.textSize = 11f
            desc.setTextColor(grey)
            desc.setPadding((32 * dp).toInt(), 0, 0, (4 * dp).toInt())
            if (o.service) desc.alpha = 0.6f
            box.addView(desc)
        }

        fun applyArchiveState() {
            val archive = boxes["-a"]?.isChecked == true
            for (f in RsyncOptionsDialog.ARCHIVE_IMPLIED) {
                val cb = boxes[f] ?: continue
                cb.isEnabled = !archive
                cb.alpha = if (archive) 0.55f else 1f
            }
        }
        boxes["-a"]?.setOnCheckedChangeListener { _, checked ->
            if (checked) selected.add("-a") else selected.remove("-a")
            applyArchiveState()
        }
        applyArchiveState()

        val scroll = ScrollView(ctx)
        scroll.addView(box)

        val b = ThemedDialog.Builder(ctx)
        b.setView(scroll)
        b.setNegativeButton(R.string.common_cancel, null)
        b.setPositiveButton(R.string.common_done, null)
        val dlg = b.create()
        dlg.setOnShowListener {
            ThemedDialog.applyTo(dlg)
            dlg.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener { onDone(boxes) }
            dlg.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener {
                answer(ConfirmDialog.ACTION_CANCEL, null)
                dismissAllowingStateLoss()
            }
        }
        return dlg
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(RsyncOptionsDialog.ARG_SELECTED, ArrayList(selected))
        outState.putStringArrayList(
            RsyncOptionsDialog.ARG_VALUES,
            ArrayList(values.map { it.key + "=" + it.value })
        )
    }

    private fun onDone(boxes: HashMap<String, CheckBox>) {
        // Порядок — как в справочнике; служебные в профиль не пишутся (они всегда при запуске).
        val archive = boxes["-a"]?.isChecked == true
        val result = ArrayList<String>()
        for (o in RsyncOptionsDialog.ALL) {
            if (o.service) continue
            if (boxes[o.flag]?.isChecked != true) continue
            if (archive && RsyncOptionsDialog.ARCHIVE_IMPLIED.contains(o.flag)) continue
            if (o.value) {
                val v = values[o.flag].orEmpty().trim()
                if (!RsyncOptionValues.valid(o.flag, v)) {
                    val msg = if (v.isEmpty()) R.string.rsopt_value_empty else R.string.rsopt_value_bad
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    return
                }
                result.add(RsyncOptionValues.arg(o.flag, v))
            } else result.add(o.flag)
        }
        answer(ConfirmDialog.ACTION_POSITIVE, result.joinToString(" "))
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

    private fun attrColor(ctx: Context, attr: Int): Int {
        val tv = TypedValue()
        ctx.theme.resolveAttribute(attr, tv, true)
        return if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) tv.data
        else if (tv.resourceId != 0) ctx.getColor(tv.resourceId) else 0xFF888888.toInt()
    }
}
