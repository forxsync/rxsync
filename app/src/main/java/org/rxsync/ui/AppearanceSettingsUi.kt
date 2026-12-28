package org.rxsync.ui

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.data.ThemeOverride
import org.rxsync.data.ThemeData

/**
 * Блок «Внешний вид» на экране настроек: выбор темы (как в системе / светлая / темная),
 * список готовых тем и под спойлером «Дополнительные настройки темы» — сброс и поправки
 * поверх выбранной темы (чёрно-белое, полосатый фон, градиент, карточка профиля).
 * Поправки хранятся отдельно для светлой и тёмной стороны и применяются к выбранной теме.
 */
object AppearanceSettingsUi {

    /** Открыт ли спойлер «Дополнительные настройки темы» (помнится, пока жив экран). */
    @Volatile
    private var advancedOpen = false

    /** Названия цветов готовых тем: «По умолчанию», «Синяя»… */
    private val THEME_CHOICES = intArrayOf(
        R.string.theme_choice_0, R.string.theme_choice_1, R.string.theme_choice_2,
        R.string.theme_choice_3, R.string.theme_choice_4
    )
    private val TIP_THEME = R.string.appearance_tip_theme
    private val TIP_ADVANCED = R.string.appearance_tip_advanced
    private val TIP_SIMPLE = R.string.appearance_tip_simple
    private val TIP_TERM = R.string.appearance_tip_term
    private val TIP_MONO = R.string.appearance_tip_mono
    private val TIP_STRIPES = R.string.appearance_tip_stripes
    private val TIP_GRADIENT = R.string.appearance_tip_gradient
    private val TIP_ACCENT = R.string.appearance_tip_accent
    private val TIP_CARD = R.string.appearance_tip_card

    /** [onChange] вызывается после каждого изменения; rebuild = true — перестроить блок целиком. */
    fun build(host: ThemedActivity, box: LinearLayout, onChange: (Boolean) -> Unit) {
        val ctx = host
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt().coerceAtLeast(1)
        val pal = AppTheme.palette()
        val radius = AppTheme.theme().cardRadius * density
        box.removeAllViews()

        val mode = AppTheme.mode(ctx)
        val kind = AppTheme.resolvedKind(ctx)
        val choice = AppTheme.choice(ctx, kind)
        val base = ThemeData.themeFor(kind, choice)
        var ovr = AppTheme.overrideFor(ctx, kind)
        val eff = ovr.applyTo(base)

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

        // ---------- 1. Тема: как в системе / светлая / темная ----------
        // При крупном системном шрифте подпись и кнопки ставятся в две строки, а сами
        // кнопки переносятся (WrapRow): иначе правые кнопки уходят за край экрана.
        val twoLines = ctx.resources.configuration.fontScale >= 1.3f
        val row = LinearLayout(ctx)
        row.orientation = if (twoLines) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        row.gravity = if (twoLines) Gravity.START else Gravity.CENTER_VERTICAL
        row.layoutParams = lp(8)
        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        if (twoLines) {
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
        head.addView(InfoTipUi.makeIcon(host, R.string.appearance_theme, TIP_THEME))
        head.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(head)
        val tabsRow = WrapRow(ctx)
        if (twoLines) {
            val tlp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            tlp.topMargin = dp(6)
            tabsRow.layoutParams = tlp
        }
        val tabs = listOf(
            Triple(AppTheme.MODE_SYSTEM, R.string.appearance_mode_system, mode == AppTheme.MODE_SYSTEM),
            Triple(AppTheme.MODE_LIGHT, R.string.appearance_mode_light, mode == AppTheme.MODE_LIGHT),
            Triple(AppTheme.MODE_DARK, R.string.appearance_mode_dark, mode == AppTheme.MODE_DARK)
        )
        var first = true
        for ((key, name, selected) in tabs) {
            val tv = TextView(ctx)
            tv.text = ctx.getString(name)
            tv.textSize = 13f
            tv.gravity = Gravity.CENTER
            tv.setPadding(dp(7), dp(8), dp(7), dp(8))
            tv.setTextColor(if (selected) pal.accent else pal.textPrimary)
            if (selected) {
                // Выбранная кнопка: подложка акцентом и акцентная окантовка.
                tv.setTypeface(tv.typeface, Typeface.BOLD)
                val g = GradientDrawable()
                g.cornerRadius = radius
                g.setColor(ThemeColors.withAlpha(pal.accent, 40))
                g.setStroke(dp(1), pal.accent)
                tv.background = g
            }
            val blp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (!first) blp.leftMargin = dp(4)
            first = false
            tv.layoutParams = blp
            tv.setOnClickListener {
                if (AppTheme.mode(ctx) == key) return@setOnClickListener
                AppTheme.setMode(ctx, key)
                onChange(true)
            }
            tabsRow.addView(tv)
        }
        row.addView(tabsRow)
        box.addView(row)

        // ---------- 2. Список готовых тем для этой стороны (светлой / тёмной) ----------
        // ThemedSpinner: фон списка пунктов берётся из палитры в момент показа (см. ThemedSpinner).
        val spinner = ThemedSpinner(ctx)
        spinner.adapter = AppTheme.spinnerAdapter(ctx, (0 until ThemeData.CHOICE_COUNT).map { ctx.getString(THEME_CHOICES[it]) })
        spinner.setSelection(choice)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val k = AppTheme.resolvedKind(ctx)
                if (AppTheme.choice(ctx, k) == position) return
                AppTheme.setChoice(ctx, k, position)
                onChange(true)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        val sp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        sp.topMargin = dp(4)
        spinner.layoutParams = sp
        val simple = AppTheme.simpleOn(ctx)
        val term = AppTheme.simpleTerm(ctx)
        // Пока включён «Простой вид», готовые темы не выбираются.
        spinner.isEnabled = !simple
        spinner.alpha = if (simple) 0.4f else 1f
        box.addView(spinner)

        // ---------- 2а. Простой вид и «Терминал» ----------
        // При крупном шрифте «Терминал» переносится на вторую строку — иначе обрезается.
        val simpleRow = LinearLayout(ctx)
        simpleRow.orientation = LinearLayout.VERTICAL
        simpleRow.layoutParams = lp(8)
        val simpleLine = LinearLayout(ctx)
        simpleLine.orientation = LinearLayout.HORIZONTAL
        simpleLine.gravity = Gravity.CENTER_VERTICAL
        val simpleBox = CheckBox(ctx)
        simpleBox.text = ctx.getString(R.string.appearance_simple)
        simpleBox.textSize = 14f
        simpleBox.setTextColor(pal.textPrimary)
        simpleBox.isChecked = simple
        simpleLine.addView(simpleBox)
        simpleLine.addView(InfoTipUi.makeIcon(host, R.string.appearance_simple, TIP_SIMPLE))
        simpleLine.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        simpleRow.addView(simpleLine)
        if (simple) {
            val termLine = LinearLayout(ctx)
            termLine.orientation = LinearLayout.HORIZONTAL
            termLine.gravity = Gravity.CENTER_VERTICAL
            val termBox = CheckBox(ctx)
            termBox.text = ctx.getString(R.string.appearance_term)
            termBox.textSize = 14f
            termBox.setTextColor(pal.textPrimary)
            termBox.isChecked = term
            if (twoLines) {
                termLine.addView(termBox)
                termLine.addView(InfoTipUi.makeIcon(host, R.string.appearance_term, TIP_TERM))
                simpleRow.addView(termLine)
            } else {
                simpleLine.addView(termBox)
                simpleLine.addView(InfoTipUi.makeIcon(host, R.string.appearance_term, TIP_TERM))
            }
            termBox.setOnCheckedChangeListener { _, checked ->
                if (AppTheme.simpleTerm(ctx) == checked) return@setOnCheckedChangeListener
                AppTheme.setSimpleTerm(ctx, checked)
                onChange(true)
            }
        }
        simpleBox.setOnCheckedChangeListener { _, checked ->
            if (AppTheme.simpleOn(ctx) == checked) return@setOnCheckedChangeListener
            AppTheme.setSimpleOn(ctx, checked)
            onChange(true)
        }
        box.addView(simpleRow)

        // ---------- 3. Спойлер «Дополнительные настройки темы» ----------
        val spoiler = LinearLayout(ctx)
        spoiler.orientation = LinearLayout.HORIZONTAL
        spoiler.gravity = Gravity.CENTER_VERTICAL
        spoiler.layoutParams = lp(12)
        spoiler.setPadding(0, dp(6), 0, dp(6))
        val spoilerTitle = TextView(ctx)
        spoilerTitle.text = ctx.getString(R.string.appearance_advanced)
        spoilerTitle.textSize = 15f
        spoilerTitle.setTypeface(spoilerTitle.typeface, Typeface.BOLD)
        spoilerTitle.setTextColor(pal.textPrimary)
        // Значок «i» — сразу за надписью, стрелка — у правого края.
        spoiler.addView(spoilerTitle)
        val tip = InfoTipUi.makeIcon(host, R.string.appearance_advanced, TIP_ADVANCED)
        // Размер — как у остальных значков «i» (26 dp вместе с полем нажатия).
        val tipLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        tipLp.width = tip.layoutParams?.width ?: (26 * density).toInt()
        tipLp.height = tip.layoutParams?.height ?: (26 * density).toInt()
        tipLp.leftMargin = dp(6)
        spoiler.addView(tip, tipLp)
        spoiler.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        val arrow = TextView(ctx)
        arrow.text = if (advancedOpen) "▾" else "▸"
        arrow.textSize = 16f
        arrow.setTextColor(pal.accent)
        arrow.setPadding(dp(8), 0, dp(2), 0)
        spoiler.addView(arrow)
        // В простом виде готовые темы и дополнительные настройки не действуют.
        spoiler.isEnabled = !simple
        spoiler.alpha = if (simple) 0.4f else 1f
        spoiler.setOnClickListener {
            if (simple) return@setOnClickListener
            advancedOpen = !advancedOpen
            onChange(true)
        }
        val line = View(ctx)
        line.setBackgroundColor(ThemeColors.withAlpha(pal.textPrimary, 51))
        val lineLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
        box.addView(spoiler)
        box.addView(line, lineLp)
        if (simple) {
            note(R.string.appearance_simple_note)
            return
        }
        if (!advancedOpen) return

        // ---------- 4. Сброс ----------
        val resetRow = LinearLayout(ctx)
        resetRow.orientation = LinearLayout.HORIZONTAL
        resetRow.gravity = Gravity.CENTER_VERTICAL
        resetRow.layoutParams = lp(8)
        val reset = Button(ctx)
        reset.text = ctx.getString(R.string.appearance_reset)
        reset.textSize = 14f
        reset.isAllCaps = false
        reset.minWidth = dp(120)
        reset.minimumWidth = dp(120)
        reset.minimumHeight = 0
        reset.minHeight = 0
        reset.setPadding(dp(16), 0, dp(16), 0)
        reset.setTextColor(pal.accent)
        reset.tag = "themebg:theme_btn_bg"
        reset.backgroundTintList = null
        reset.setBackgroundResource(R.drawable.theme_btn_bg)
        val rlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38))
        reset.layoutParams = rlp
        reset.setOnClickListener {
            AppTheme.setOverride(ctx, kind, null)
            onChange(true)
        }
        resetRow.addView(reset)
        val resetText = TextView(ctx)
        resetText.text = ctx.getString(R.string.appearance_reset_note)
        resetText.textSize = 12f
        resetText.setTextColor(pal.textSecondary)
        val tlp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        tlp.leftMargin = dp(12)
        resetRow.addView(resetText, tlp)
        box.addView(resetRow)

        // ---------- 5. Чёрно-белое ----------
        val mono = eff.bg.mono
        box.addView(checkRow(R.string.appearance_mono, mono, 0, R.string.appearance_mono, TIP_MONO) { checked ->
            save(AppearanceState.setMono(ovr, checked), true)
        })
        if (mono) {
            box.addView(checkRow(
                R.string.appearance_mono_status, !eff.monoStatus, 16,
                R.string.appearance_mono_status, R.string.appearance_tip_mono_status
            ) { checked ->
                save(AppearanceState.setStatusesColored(ovr, checked), false)
            })
        }

        // ---------- 6. Полосатый фон ----------
        val stripesOn = eff.stripes.enabled
        box.addView(checkRow(R.string.appearance_stripes, stripesOn, 0, R.string.appearance_stripes, TIP_STRIPES) { checked ->
            save(AppearanceState.setStripes(ovr, checked), true)
        })
        if (stripesOn) {
            // Текущие значения держим в переменных: иначе второй ползунок возвращал бы
            // прежнее значение первого, и они «тянули» бы друг друга.
            var curStep = (ovr.stripesStep ?: 4).coerceIn(1, 10)
            var curAlpha = (ovr.stripesAlpha ?: 10).coerceIn(0, 30)
            box.addView(slider(R.string.appearance_stripes_step, 1, 10, curStep, "dp") { v ->
                curStep = v
                save(AppearanceState.setStripesValues(ovr, curStep, curAlpha), false)
            }.row)
            box.addView(slider(R.string.appearance_stripes_alpha, 0, 30, curAlpha, "%") { v ->
                curAlpha = v
                save(AppearanceState.setStripesValues(ovr, curStep, curAlpha), false)
            }.row)
        }

        // ---------- 7. Градиент ----------
        val gradOn = ovr.gradientOn ?: (eff.cardGradient > 0 || eff.bgGradient > 0)
        var gradCard = ovr.gradientCard ?: true
        var gradBg = ovr.gradientBg ?: false
        var curStrength = (ovr.gradientStrength ?: 50).coerceIn(5, 100)
        var curAngle = (ovr.gradientAngle ?: eff.gradientAngle).coerceIn(0, 360)
        fun saveGrad(rebuild: Boolean = false) {
            save(AppearanceState.setGradientValues(ovr, gradCard, gradBg, curStrength, curAngle), rebuild)
        }
        // Галки «Градиент», «Карточка», «Фон» переносятся по ширине (WrapRow).
        val gradRow = WrapRow(ctx)
        gradRow.layoutParams = lp(8)
        gradRow.setPadding(0, 0, dp(4), 0)
        val grad = CheckBox(ctx)
        grad.text = ctx.getString(R.string.appearance_gradient)
        grad.textSize = 14f
        grad.setTextColor(pal.textPrimary)
        grad.isChecked = gradOn
        gradRow.addView(grad)
        if (gradOn) {
            val cardCb = CheckBox(ctx)
            cardCb.text = ctx.getString(R.string.appearance_gradient_card)
            cardCb.textSize = 14f
            cardCb.setTextColor(pal.textPrimary)
            cardCb.isChecked = gradCard
            cardCb.setOnCheckedChangeListener { _, v -> gradCard = v; saveGrad() }
            gradRow.addView(cardCb)
            val bgCb = CheckBox(ctx)
            bgCb.text = ctx.getString(R.string.appearance_gradient_bg)
            bgCb.textSize = 14f
            bgCb.setTextColor(pal.textPrimary)
            bgCb.isChecked = gradBg
            bgCb.setOnCheckedChangeListener { _, v -> gradBg = v; saveGrad() }
            gradRow.addView(bgCb)
        }
        gradRow.addView(InfoTipUi.makeIcon(host, R.string.appearance_gradient, TIP_GRADIENT))
        grad.setOnCheckedChangeListener { _, v ->
            if (v) {
                gradCard = true
                gradBg = false
            }
            save(AppearanceState.setGradient(ovr, v, curStrength, curAngle), true)
        }
        box.addView(gradRow)
        if (gradOn) {
            box.addView(slider(R.string.appearance_gradient_strength, 5, 100, curStrength, "%") { v ->
                curStrength = v
                saveGrad()
            }.row)
            box.addView(slider(R.string.appearance_gradient_angle, 0, 360, curAngle, "°") { v ->
                curAngle = v
                saveGrad()
            }.row)
            note(R.string.appearance_gradient_note)
        }

        // ---------- 8. Карточка профиля ----------
        val titleRow = LinearLayout(ctx)
        titleRow.orientation = LinearLayout.HORIZONTAL
        titleRow.gravity = Gravity.CENTER_VERTICAL
        titleRow.layoutParams = lp(18)
        val title = TextView(ctx)
        title.text = ctx.getString(R.string.appearance_card)
        title.textSize = 15f
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.setTextColor(pal.textPrimary)
        titleRow.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(InfoTipUi.makeIcon(host, R.string.appearance_card, TIP_CARD))
        box.addView(titleRow)

        // «Прозрачность»: 0 % — карточка плотная, 100 % — совсем прозрачная
        // (в теме хранится плотность, поэтому значение переворачиваем).
        val curOpacity = eff.cardAlpha.coerceIn(0, 100)
        val transparency = slider(R.string.appearance_card_opacity, 0, 100, AppearanceState.transparencyFor(curOpacity), "%") { v ->
            save(ovr.copy(cardAlpha = AppearanceState.cardAlphaFor(v)), false)
        }
        box.addView(transparency.row)
        // При матовости карточка всегда плотная — ползунок прозрачности не действует.
        transparency.setEnabled(curOpacity >= 0 && eff.matte == 0)
        box.addView(slider(R.string.appearance_card_matte, 0, 100, eff.matte, "%") { v ->
            save(ovr.copy(matte = v), false)
            transparency.setEnabled(v == 0)
        }.row)
        box.addView(slider(R.string.appearance_card_radius, 0, 28, eff.cardRadius, "dp") { v ->
            save(ovr.copy(cardRadius = v), false)
        }.row)
        box.addView(slider(R.string.appearance_card_stroke, 0, 4, eff.cardStroke, "dp") { v ->
            save(ovr.copy(cardStroke = v), false)
        }.row)

        // Одна галка на папки и окантовку меток; ползунок яркости окантовки — при включённой.
        val accentBoth = eff.folderAccent || eff.tagAccent
        box.addView(checkRow(
            R.string.appearance_accent, accentBoth, 0,
            R.string.appearance_accent_title, TIP_ACCENT
        ) { checked ->
            save(AppearanceState.setAccent(ovr, checked), true)
        })
        if (accentBoth) {
            box.addView(slider(R.string.appearance_accent_brightness, -100, 100, eff.tagBorder, "") { v ->
                save(AppearanceState.setAccentBrightness(ovr, v), false)
            }.row)
        }
    }
}
