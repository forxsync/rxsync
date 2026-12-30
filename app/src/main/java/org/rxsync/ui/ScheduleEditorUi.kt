package org.rxsync.ui

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.data.Schedule
import java.util.Locale

/**
 * Редактор расписания для экрана настроек и экрана профиля: строки
 * «Ежедневно / Еженедельно», время, для еженедельной строки — день недели.
 * Нажатие на время открывает выбор времени, на день — выбор дня недели.
 * Крестик у строки (когда строк больше одной) убирает её.
 * После каждого изменения вызывается [onChange] — вызывающая сторона перерисовывает список.
 *
 * Выбор дня недели и выбор времени — окна-фрагменты ([ListDialog], [TimePickDialog]):
 * переживают поворот экрана, ответ приходит экрану в общем слушателе
 * [ConfirmDialog.listen]. Номер сценария содержит номер строки расписания
 * ([dayId], [timeId]).
 */
object ScheduleEditorUi {

    /** Начало номера сценария «выбор дня недели» строки расписания. */
    const val DAY_PREFIX = "sched:day:"

    /** Начало номера сценария «выбор времени» строки расписания. */
    const val TIME_PREFIX = "sched:time:"

    /** Номер сценария выбора дня недели для строки [index]. */
    fun dayId(index: Int): String = DAY_PREFIX + index

    /** Номер сценария выбора времени для строки [index]. */
    fun timeId(index: Int): String = TIME_PREFIX + index

    /** Номер строки расписания из номера сценария; -1, если номер не подходит. */
    fun rowIndexOf(id: String, prefix: String): Int =
        if (id.startsWith(prefix)) id.removePrefix(prefix).toIntOrNull() ?: -1 else -1

    fun build(
        ctx: FragmentActivity,
        box: LinearLayout,
        rows: MutableList<Schedule.Row>,
        onChange: () -> Unit
    ) {
        box.removeAllViews()
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int): Int = Math.round(v * density)

        for (i in rows.indices) {
            val row = rows[i]
            val line = LinearLayout(ctx)
            line.orientation = LinearLayout.HORIZONTAL
            line.gravity = Gravity.CENTER_VERTICAL
            box.addView(
                line,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            val spinner = ThemedSpinner(ctx)
            spinner.adapter = AppTheme.spinnerAdapter(ctx, listOf(ctx.getString(R.string.sched_daily), ctx.getString(R.string.sched_weekly)))
            spinner.setSelection(if (row.weekly) 1 else 0)
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val weekly = position == 1
                    if (weekly != rows[i].weekly) {
                        rows[i] = rows[i].copy(weekly = weekly)
                        onChange()
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {
                }
            }
            line.addView(
                spinner,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )

            fun chip(text: String, leftMarginDp: Int): TextView {
                val tv = TextView(ctx)
                tv.text = text
                tv.typeface = Typeface.MONOSPACE
                tv.textSize = 14f
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.accent))
                tv.setBackgroundResource(R.drawable.tag_bg)
                tv.setPadding(dp(8), dp(3), dp(8), dp(3))
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                lp.leftMargin = dp(leftMarginDp)
                tv.layoutParams = lp
                return tv
            }

            val time = chip(String.format(Locale.US, "%02d:%02d", row.hour, row.minute), 8)
            time.setOnClickListener {
                TimePickDialog.show(ctx, timeId(i), row.hour, row.minute)
            }
            line.addView(time)

            if (row.weekly) {
                val day = chip(Schedule.dayLabel(ctx, row.day), 6)
                day.setOnClickListener {
                    ListDialog.show(
                        ctx,
                        dayId(i),
                        title = ctx.getString(R.string.sched_day_title),
                        items = Schedule.dayLabels(ctx).toList(),
                        selected = row.day - 1,
                        cancel = ctx.getString(R.string.common_cancel)
                    )
                }
                line.addView(day)
            }

            if (rows.size > 1) {
                val remove = TextView(ctx)
                remove.text = "✕"
                remove.textSize = 16f
                remove.setTextColor(AppTheme.palette().textSecondary)
                remove.setPadding(dp(8), dp(3), dp(8), dp(3))
                remove.contentDescription = ctx.getString(R.string.sched_remove)
                remove.setOnClickListener {
                    rows.removeAt(i)
                    onChange()
                }
                line.addView(
                    remove,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
            }
        }
        // Строки собраны в коде уже после общего прохода темы по экрану:
        // перекрашиваем фоны, второй слой, тени и цвет списка здесь же.
        ThemePaint.applyShadows(box, density, true)
    }
}
