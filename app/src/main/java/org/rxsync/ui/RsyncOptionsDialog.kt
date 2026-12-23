package org.rxsync.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.TypedValue
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Справочник опций rsync с описаниями и диалог выбора (множественные галки).
 * Служебные опции показываются серым, всегда включены и не переключаются.
 */
object RsyncOptionsDialog {

    class Opt(val flag: String, val title: String, val desc: String, val service: Boolean = false)

    /** Порядок отображения. */
    val ALL = listOf(
        Opt("-v", "подробный вывод", "выводить, какие файлы передаются"),
        Opt("-r", "рекурсивно", "обходить папки рекурсивно"),
        Opt("-t", "сохранять время", "сохранять время изменения"),
        Opt("-h", "размеры читаемо", "размеры в читаемом виде"),
        Opt("-z", "сжатие", "сжимать при передаче"),
        Opt("-a", "архивный режим", "права, владельцы, время, ссылки; включает -r, -t и --no-perms"),
        Opt("--no-perms", "без прав", "не менять права на приёмнике"),
        Opt("--delete", "удалять лишнее", "удалять лишние файлы на приёмнике"),
        Opt("--partial", "частичные файлы", "сохранять часть файла при обрыве"),
        Opt("-u", "не трогать новые", "не трогать файлы, которые на приёмнике новее"),
        Opt("-n", "пробный запуск", "пробный запуск без изменений"),
        Opt("--stats", "итоговая статистика", "служебная: нужна для итогов в журнале", true),
        Opt("--info=progress2", "прогресс", "служебная: нужна для процентов и скорости", true),
        Opt("-8", "8-битные имена", "служебная: имена файлов в журнале без экранирования", true)
    )

    /** Флаги, которые включает архивный режим -a. */
    private val ARCHIVE_IMPLIED = listOf("-r", "-t", "--no-perms")

    fun show(ctx: Context, current: List<String>, onResult: (List<String>) -> Unit) {
        val selected = current.toMutableSet()
        val dp = ctx.resources.displayMetrics.density
        val grey = attrColor(ctx, android.R.attr.textColorSecondary)
        val normal = attrColor(ctx, android.R.attr.textColorPrimary)

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        val pad = (16 * dp).toInt()
        box.setPadding(pad, pad / 2, pad, pad / 2)

        val header = TextView(ctx)
        header.text = Tr.t("Опции rsync")
        header.textSize = 18f
        header.setTextColor(normal)
        header.setPadding(0, pad / 2, 0, pad / 2)
        box.addView(header)

        val boxes = HashMap<String, CheckBox>()

        fun title(o: Opt): CharSequence {
            val flag = o.flag + " — "
            val s = SpannableString(flag + Tr.t(o.title))
            s.setSpan(StyleSpan(Typeface.BOLD), 0, flag.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return s
        }

        for (o in ALL) {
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

            val desc = TextView(ctx)
            desc.text = Tr.t(o.desc)
            desc.textSize = 11f
            desc.setTextColor(grey)
            desc.setPadding((32 * dp).toInt(), 0, 0, (4 * dp).toInt())
            if (o.service) desc.alpha = 0.6f
            box.addView(desc)
        }

        fun applyArchiveState() {
            val archive = boxes["-a"]?.isChecked == true
            for (f in ARCHIVE_IMPLIED) {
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

        ThemedDialog.Builder(ctx)
            .setView(scroll)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Готово") { _, _ ->
                // Порядок — как в справочнике; служебные в профиль не пишутся (они всегда при запуске).
                val archive = boxes["-a"]?.isChecked == true
                val result = ArrayList<String>()
                for (o in ALL) {
                    if (o.service) continue
                    if (boxes[o.flag]?.isChecked != true) continue
                    if (archive && ARCHIVE_IMPLIED.contains(o.flag)) continue
                    result.add(o.flag)
                }
                onResult(result)
            }
            .show()
    }

    private fun attrColor(ctx: Context, attr: Int): Int {
        val tv = TypedValue()
        ctx.theme.resolveAttribute(attr, tv, true)
        return if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) tv.data
        else if (tv.resourceId != 0) ctx.getColor(tv.resourceId) else 0xFF888888.toInt()
    }
}
