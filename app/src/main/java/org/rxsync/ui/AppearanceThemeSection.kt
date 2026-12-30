package org.rxsync.ui

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.data.ThemeData

/**
 * Верхняя часть блока «Внешний вид»: выбор темы (как в системе / светлая / темная),
 * список готовых тем для этой стороны и «Простой вид» с «Терминалом».
 */
internal object AppearanceThemeSection {

    private val THEME_CHOICES = intArrayOf(
        R.string.theme_choice_0, R.string.theme_choice_1, R.string.theme_choice_2,
        R.string.theme_choice_3, R.string.theme_choice_4
    )
    private val TIP_THEME = R.string.appearance_tip_theme
    private val TIP_SIMPLE = R.string.appearance_tip_simple
    private val TIP_TERM = R.string.appearance_tip_term

    /** Тема: как в системе / светлая / темная. */
    fun modeRow(b: AppearanceBuild) {
        val ctx = b.ctx
        val pal = b.pal
        // При крупном системном шрифте подпись и кнопки ставятся в две строки, а сами
        // кнопки переносятся (WrapRow): иначе правые кнопки уходят за край экрана.
        val row = LinearLayout(ctx)
        row.orientation = if (b.twoLines) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        row.gravity = if (b.twoLines) Gravity.START else Gravity.CENTER_VERTICAL
        row.layoutParams = b.lp(8)
        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        if (b.twoLines) {
            head.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        } else {
            head.layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val themeLabel = TextView(ctx)
        themeLabel.text = ctx.getString(R.string.appearance_theme)
        themeLabel.textSize = 15f
        themeLabel.setTextColor(pal.textPrimary)
        head.addView(themeLabel)
        head.addView(InfoTipUi.makeIcon(b.host, R.string.appearance_theme, TIP_THEME))
        head.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(head)
        val tabsRow = WrapRow(ctx)
        if (b.twoLines) {
            val tlp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            tlp.topMargin = b.dp(6)
            tabsRow.layoutParams = tlp
        }
        val tabs = listOf(
            Triple(AppTheme.MODE_SYSTEM, R.string.appearance_mode_system, b.mode == AppTheme.MODE_SYSTEM),
            Triple(AppTheme.MODE_LIGHT, R.string.appearance_mode_light, b.mode == AppTheme.MODE_LIGHT),
            Triple(AppTheme.MODE_DARK, R.string.appearance_mode_dark, b.mode == AppTheme.MODE_DARK)
        )
        var first = true
        for ((key, name, selected) in tabs) {
            val tv = TextView(ctx)
            tv.text = ctx.getString(name)
            tv.textSize = 13f
            tv.gravity = Gravity.CENTER
            tv.setPadding(b.dp(7), b.dp(8), b.dp(7), b.dp(8))
            tv.setTextColor(if (selected) pal.accent else pal.textPrimary)
            if (selected) {
                // Выбранная кнопка: подложка акцентом и акцентная окантовка.
                tv.setTypeface(tv.typeface, Typeface.BOLD)
                val g = GradientDrawable()
                g.cornerRadius = b.radius
                g.setColor(ThemeColors.withAlpha(pal.accent, 40))
                g.setStroke(b.dp(1), pal.accent)
                tv.background = g
            }
            val blp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (!first) blp.leftMargin = b.dp(4)
            first = false
            tv.layoutParams = blp
            tv.setOnClickListener {
                if (AppTheme.mode(ctx) == key) return@setOnClickListener
                AppTheme.setMode(ctx, key)
                b.onChange(true)
            }
            tabsRow.addView(tv)
        }
        row.addView(tabsRow)
        b.box.addView(row)
    }

    /** Список готовых тем для этой стороны (светлой / тёмной). */
    fun themeList(b: AppearanceBuild) {
        val ctx = b.ctx
        // ThemedSpinner: фон списка пунктов берётся из палитры в момент показа (см. ThemedSpinner).
        val spinner = ThemedSpinner(ctx)
        spinner.adapter = AppTheme.spinnerAdapter(ctx, (0 until ThemeData.CHOICE_COUNT).map { ctx.getString(THEME_CHOICES[it]) })
        spinner.setSelection(b.choice)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val k = AppTheme.resolvedKind(ctx)
                if (AppTheme.choice(ctx, k) == position) return
                AppTheme.setChoice(ctx, k, position)
                b.onChange(true)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        val sp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        sp.topMargin = b.dp(4)
        spinner.layoutParams = sp
        // Пока включён «Простой вид», готовые темы не выбираются.
        spinner.isEnabled = !b.simple
        spinner.alpha = if (b.simple) 0.4f else 1f
        b.box.addView(spinner)
    }

    /** Простой вид и (при включённом) «Терминал». */
    fun simpleRow(b: AppearanceBuild) {
        val ctx = b.ctx
        val pal = b.pal
        // При крупном шрифте «Терминал» переносится на вторую строку — иначе обрезается.
        val simpleRow = LinearLayout(ctx)
        simpleRow.orientation = LinearLayout.VERTICAL
        simpleRow.layoutParams = b.lp(8)
        val simpleLine = LinearLayout(ctx)
        simpleLine.orientation = LinearLayout.HORIZONTAL
        simpleLine.gravity = Gravity.CENTER_VERTICAL
        val simpleBox = CheckBox(ctx)
        simpleBox.text = ctx.getString(R.string.appearance_simple)
        simpleBox.textSize = 14f
        simpleBox.setTextColor(pal.textPrimary)
        simpleBox.isChecked = b.simple
        simpleLine.addView(simpleBox)
        simpleLine.addView(InfoTipUi.makeIcon(b.host, R.string.appearance_simple, TIP_SIMPLE))
        simpleLine.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        simpleRow.addView(simpleLine)
        if (b.simple) {
            val termLine = LinearLayout(ctx)
            termLine.orientation = LinearLayout.HORIZONTAL
            termLine.gravity = Gravity.CENTER_VERTICAL
            val termBox = CheckBox(ctx)
            termBox.text = ctx.getString(R.string.appearance_term)
            termBox.textSize = 14f
            termBox.setTextColor(pal.textPrimary)
            termBox.isChecked = b.term
            if (b.twoLines) {
                termLine.addView(termBox)
                termLine.addView(InfoTipUi.makeIcon(b.host, R.string.appearance_term, TIP_TERM))
                simpleRow.addView(termLine)
            } else {
                simpleLine.addView(termBox)
                simpleLine.addView(InfoTipUi.makeIcon(b.host, R.string.appearance_term, TIP_TERM))
            }
            termBox.setOnCheckedChangeListener { _, checked ->
                if (AppTheme.simpleTerm(ctx) == checked) return@setOnCheckedChangeListener
                AppTheme.setSimpleTerm(ctx, checked)
                b.onChange(true)
            }
        }
        simpleBox.setOnCheckedChangeListener { _, checked ->
            if (AppTheme.simpleOn(ctx) == checked) return@setOnCheckedChangeListener
            AppTheme.setSimpleOn(ctx, checked)
            b.onChange(true)
        }
        b.box.addView(simpleRow)
    }
}
