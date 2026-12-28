package org.rxsync.ui

import android.app.TimePickerDialog
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.rxsync.app.R
import org.rxsync.data.Schedule
import java.util.Locale

/**
 * Редактор расписания для экрана настроек и экрана профиля: строки
 * «Ежедневно / Еженедельно», время, для еженедельной строки — день недели.
 * Нажатие на время открывает выбор времени, на день — выбор дня недели.
 * Крестик у строки (когда строк больше одной) убирает её.
 * После каждого изменения вызывается [onChange] — вызывающая сторона перерисовывает список.
 */
object ScheduleEditorUi {

    fun build(
        ctx: Context,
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
                TimePickerDialog(ctx, { _, hour, minute ->
                    rows[i] = rows[i].copy(hour = hour, minute = minute)
                    onChange()
                }, row.hour, row.minute, true).show()
            }
            line.addView(time)

            if (row.weekly) {
                val day = chip(Schedule.dayLabel(ctx, row.day), 6)
                day.setOnClickListener {
                    ThemedDialog.Builder(ctx)
                        .setTitle(R.string.sched_day_title)
                        .setSingleChoiceItems(Schedule.dayLabels(ctx), row.day - 1) { dialog, which ->
                            dialog.dismiss()
                            rows[i] = rows[i].copy(day = which + 1)
                            onChange()
                        }
                        .setNegativeButton(R.string.common_cancel, null)
                        .show()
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
