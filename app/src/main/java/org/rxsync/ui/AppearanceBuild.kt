package org.rxsync.ui

import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.data.ThemeData
import org.rxsync.data.ThemeOverride

/**
 * Общее состояние сборки блока «Внешний вид» на экране настроек: палитра, выбранная
 * тема и её поправки, плотность экрана и действие сохранения поправки. Здесь же —
 * общие построители строк блока (подпись, примечание, галка с «i», ползунок).
 */
internal class AppearanceBuild(
    val host: ThemedActivity,
    val box: LinearLayout,
    val onChange: (Boolean) -> Unit
) {
    val ctx = host
    val density = ctx.resources.displayMetrics.density
    val pal = AppTheme.palette()
    val radius = AppTheme.theme().cardRadius * density

    val mode = AppTheme.mode(ctx)
    val kind = AppTheme.resolvedKind(ctx)
    val choice = AppTheme.choice(ctx, kind)
    val base = ThemeData.themeFor(kind, choice)
    var ovr = AppTheme.overrideFor(ctx, kind)
    val eff = ovr.applyTo(base)

    /** Простой вид: готовые темы и дополнительные настройки не действуют. */
    val simple = AppTheme.simpleOn(ctx)
    val term = AppTheme.simpleTerm(ctx)
    /** Крупный системный шрифт: подписи и кнопки ставятся в две строки. */
    val twoLines = ctx.resources.configuration.fontScale >= 1.3f

    fun dp(v: Int): Int = (v * density).toInt().coerceAtLeast(1)

    /** Сохраняет поправку к теме; rebuild = true — перестроить блок целиком. */
    fun save(o: ThemeOverride, rebuild: Boolean) {
        ovr = o
        AppTheme.setOverride(ctx, kind, o)
        onChange(rebuild)
    }

    fun lp(top: Int, left: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        p.topMargin = dp(top)
        p.leftMargin = dp(left)
        return p
    }

    fun label(text: Int, size: Float, color: Int, top: Int, left: Int = 0): TextView {
        val t = TextView(ctx)
        t.text = ctx.getString(text)
        t.textSize = size
        t.setTextColor(color)
        t.layoutParams = lp(top, left)
        return t
    }

    fun note(text: Int) {
        box.addView(label(text, 12f, pal.textSecondary, 4))
    }

    /** Галка с коротким пояснением «i» справа. */
    fun checkRow(
        text: Int, checked: Boolean, left: Int,
        tipTitle: Int, tipText: Int,
        onChangeChecked: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.layoutParams = lp(8, left)
        val cb = CheckBox(ctx)
        cb.text = ctx.getString(text)
        cb.textSize = 14f
        cb.setTextColor(pal.textPrimary)
        cb.isChecked = checked
        cb.setOnCheckedChangeListener { _, v -> onChangeChecked(v) }
        row.addView(cb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(InfoTipUi.makeIcon(host, tipTitle, tipText))
        return row
    }

    /** Строка «подпись + ползунок»: строку можно погасить, когда настройка сейчас не действует. */
    class SliderRow(val row: LinearLayout, val bar: SeekBar) {
        fun setEnabled(on: Boolean) {
            bar.isEnabled = on
            row.alpha = if (on) 1f else 0.4f
        }
    }

    /** Строка «подпись + ползунок». При перетаскивании вид не пересоздаётся. */
    fun slider(
        title: Int, min: Int, max: Int, value: Int, unit: String = "",
        onValue: (Int) -> Unit
    ): SliderRow {
        val boxRow = LinearLayout(ctx)
        boxRow.orientation = LinearLayout.VERTICAL
        boxRow.layoutParams = lp(8, 16)
        val lab = TextView(ctx)
        lab.textSize = 14f
        lab.setTextColor(pal.textPrimary)
        fun text(v: Int) {
            val signed = if (v > 0 && min < 0) "+$v" else "$v"
            lab.text = ctx.getString(R.string.as_slider_value, ctx.getString(title), signed + unit)
        }
        text(value)
        val bar = SeekBar(ctx)
        // Ползунок красится акцентом из палитры при сборке блока: цвета по теме разметки
        // берут статический акцент и после смены темы остаются прежними.
        val acc = android.content.res.ColorStateList.valueOf(pal.accent)
        bar.progressTintList = acc
        bar.thumbTintList = acc
        bar.max = max - min
        bar.progress = (value - min).coerceIn(0, max - min)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = progress + min
                text(v)
                if (fromUser) onValue(v)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        boxRow.addView(lab)
        boxRow.addView(bar)
        return SliderRow(boxRow, bar)
    }
}
