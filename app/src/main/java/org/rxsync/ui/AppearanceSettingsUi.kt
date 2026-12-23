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
import android.widget.Spinner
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

    private const val TIP_THEME =
        "«Как в системе» — светлая или тёмная, как в телефоне. В списке — цвет акцента для этой " +
            "стороны: «По умолчанию», «Синяя», «Бирюзовая», «Зеленая», «Желтая». " +
            "У светлой и тёмной стороны свой выбор."

    private const val TIP_ADVANCED =
        "Правки для выбранной готовой темы. Хранятся отдельно для светлой и тёмной стороны. " +
            "«Сброс» возвращает выбранную тему к значениям по умолчанию. Пока включён «Простой " +
            "вид», готовые темы и эти настройки не действуют."

    private const val TIP_SIMPLE =
        "Утилитарное оформление без украшений"

    private const val TIP_TERM =
        "Тема «Терминал» — чёрный экран и ярко-зелёный текст. На светлой стороне — белый экран " +
            "и тёмно-зелёный текст."

    private const val TIP_MONO =
        "Обесцвечивает всё приложение. Плашки статусов на карточках остаются цветными, " +
            "если ниже стоит галка «Метки статуса оставить цветными»."

    private const val TIP_STRIPES =
        "Вертикальные полосы поверх фона окна. «Шаг полос» — расстояние между ними, " +
            "«Яркость полос» — насколько они заметны."

    private const val TIP_GRADIENT =
        "Фон карточек («Карточка») и/или окна («Фон») с переходом оттенка. " +
            "«Сила градиента» — насколько, «Направление градиента» — какая сторона светлее " +
            "(0° — верх, 90° — лево, 180° — низ, 270° — право). Можно включить оба."

    private const val TIP_ACCENT =
        "Папки «источник → назначение» на карточке и окантовка верхнего ряда меток — " +
            "в акцентный цвет темы. Работает и при «Чёрно-белом». Ползунок меняет яркость окантовки."

    private const val TIP_CARD =
        "Прозрачность, матовость, скругление углов и толщина обводки карточек профиля."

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

        fun label(text: String, size: Float, color: Int, top: Int, left: Int = 0): TextView {
            val t = TextView(ctx)
            t.text = Tr.t(text)
            t.textSize = size
            t.setTextColor(color)
            t.layoutParams = lp(top, left)
            return t
        }

        fun note(text: String) {
            box.addView(label(text, 12f, pal.textSecondary, 4))
        }

        /** Галка с коротким пояснением «i» справа. */
        fun checkRow(
            text: String, checked: Boolean, left: Int,
            tipTitle: String, tipText: String,
            onChangeChecked: (Boolean) -> Unit
        ): LinearLayout {
            val row = LinearLayout(ctx)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.layoutParams = lp(8, left)
            val cb = CheckBox(ctx)
            cb.text = Tr.t(text)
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
            title: String, min: Int, max: Int, value: Int, unit: String = "",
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
                lab.text = Tr.t(title) + ": $signed$unit"
            }
            text(value)
            val bar = SeekBar(ctx)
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
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.layoutParams = lp(8)
        val themeLabel = TextView(ctx)
        themeLabel.text = Tr.t("Тема")
        themeLabel.textSize = 15f
        themeLabel.setTextColor(pal.textPrimary)
        row.addView(themeLabel)
        row.addView(InfoTipUi.makeIcon(host, "Тема", TIP_THEME))
        row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        val tabs = listOf(
            Triple(AppTheme.MODE_SYSTEM, "Как в системе", mode == AppTheme.MODE_SYSTEM),
            Triple(AppTheme.MODE_LIGHT, "Светлая", mode == AppTheme.MODE_LIGHT),
            Triple(AppTheme.MODE_DARK, "Темная", mode == AppTheme.MODE_DARK)
        )
        var first = true
        for ((key, name, selected) in tabs) {
            val tv = TextView(ctx)
            tv.text = Tr.t(name)
            tv.textSize = 13f
            tv.gravity = Gravity.CENTER
            tv.setPadding(dp(7), dp(8), dp(7), dp(8))
            tv.setTextColor(if (selected) pal.accent else pal.textPrimary)
            if (selected) {
                // Выбранная кнопка: подложка акцентом и акцентная окантовка.
                tv.setTypeface(tv.typeface, Typeface.BOLD)
                val g = GradientDrawable()
                g.cornerRadius = radius
                g.setColor(AppTheme.withAlpha(pal.accent, 40))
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
            row.addView(tv)
        }
        box.addView(row)

        // ---------- 2. Список готовых тем для этой стороны (светлой / тёмной) ----------
        // ThemedSpinner: фон списка пунктов берётся из палитры в момент показа (см. ThemedSpinner).
        val spinner = ThemedSpinner(ctx)
        spinner.adapter = AppTheme.spinnerAdapter(ctx, ThemeData.CHOICE_LABELS.map { Tr.t(it) })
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
        val simpleRow = LinearLayout(ctx)
        simpleRow.orientation = LinearLayout.HORIZONTAL
        simpleRow.gravity = Gravity.CENTER_VERTICAL
        simpleRow.layoutParams = lp(8)
        val simpleBox = CheckBox(ctx)
        simpleBox.text = Tr.t("Простой вид")
        simpleBox.textSize = 14f
        simpleBox.setTextColor(pal.textPrimary)
        simpleBox.isChecked = simple
        simpleRow.addView(simpleBox)
        simpleRow.addView(InfoTipUi.makeIcon(host, "Простой вид", TIP_SIMPLE))
        simpleRow.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        if (simple) {
            val termBox = CheckBox(ctx)
            termBox.text = Tr.t("Терминал")
            termBox.textSize = 14f
            termBox.setTextColor(pal.textPrimary)
            termBox.isChecked = term
            simpleRow.addView(termBox)
            simpleRow.addView(InfoTipUi.makeIcon(host, "Терминал", TIP_TERM))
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
        spoilerTitle.text = Tr.t("Дополнительные настройки темы")
        spoilerTitle.textSize = 15f
        spoilerTitle.setTypeface(spoilerTitle.typeface, Typeface.BOLD)
        spoilerTitle.setTextColor(pal.textPrimary)
        // Значок «i» — сразу за надписью, стрелка — у правого края.
        spoiler.addView(spoilerTitle)
        val tip = InfoTipUi.makeIcon(host, "Дополнительные настройки темы", TIP_ADVANCED)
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
        line.setBackgroundColor(AppTheme.withAlpha(pal.textPrimary, 51))
        val lineLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
        box.addView(spoiler)
        box.addView(line, lineLp)
        if (simple) {
            note(
                "Простой вид включён: выбранная готовая тема и дополнительные настройки сейчас " +
                    "не действуют. Светлая или тёмная сторона берётся из строки «Тема» выше, " +
                    "галка «Терминал» справа переключает тему «Терминал»."
            )
            return
        }
        if (!advancedOpen) return

        // ---------- 4. Сброс ----------
        val resetRow = LinearLayout(ctx)
        resetRow.orientation = LinearLayout.HORIZONTAL
        resetRow.gravity = Gravity.CENTER_VERTICAL
        resetRow.layoutParams = lp(8)
        val reset = Button(ctx)
        reset.text = Tr.t("Сброс")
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
        resetText.text = Tr.t("Сбросить настройки выбранной темы на значения по умолчанию")
        resetText.textSize = 12f
        resetText.setTextColor(pal.textSecondary)
        val tlp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        tlp.leftMargin = dp(12)
        resetRow.addView(resetText, tlp)
        box.addView(resetRow)

        // ---------- 5. Чёрно-белое ----------
        val mono = eff.bg.mono
        box.addView(checkRow("Чёрно-белое", mono, 0, "Чёрно-белое", TIP_MONO) { checked ->
            if (checked) save(ovr.copy(mono = true), true)
            else save(ovr.copy(mono = false, statusesColored = null), true)
        })
        if (mono) {
            box.addView(checkRow(
                "Метки статуса оставить цветными", !eff.monoStatus, 16,
                "Метки статуса оставить цветными",
                "Нижний ряд меток на карточке («Без ошибок», «Ошибка»…) остаётся цветным. " +
                    "Если снять галку, он тоже станет серым."
            ) { checked ->
                save(ovr.copy(statusesColored = checked), false)
            })
        }

        // ---------- 6. Полосатый фон ----------
        val stripesOn = eff.stripes.enabled
        box.addView(checkRow("Полосатый фон", stripesOn, 0, "Полосатый фон", TIP_STRIPES) { checked ->
            if (checked) {
                save(ovr.copy(
                    stripesOn = true,
                    stripesStep = (ovr.stripesStep ?: 4).coerceIn(1, 10),
                    stripesAlpha = (ovr.stripesAlpha ?: 10).coerceIn(0, 30)
                ), true)
            } else {
                save(ovr.copy(stripesOn = false), true)
            }
        })
        if (stripesOn) {
            // Текущие значения держим в переменных: иначе второй ползунок возвращал бы
            // прежнее значение первого, и они «тянули» бы друг друга.
            var curStep = (ovr.stripesStep ?: 4).coerceIn(1, 10)
            var curAlpha = (ovr.stripesAlpha ?: 10).coerceIn(0, 30)
            box.addView(slider("Шаг полос", 1, 10, curStep, "dp") { v ->
                curStep = v
                save(ovr.copy(stripesOn = true, stripesStep = curStep, stripesAlpha = curAlpha), false)
            }.row)
            box.addView(slider("Яркость полос", 0, 30, curAlpha, "%") { v ->
                curAlpha = v
                save(ovr.copy(stripesOn = true, stripesStep = curStep, stripesAlpha = curAlpha), false)
            }.row)
        }

        // ---------- 7. Градиент ----------
        val gradOn = ovr.gradientOn ?: (eff.cardGradient > 0 || eff.bgGradient > 0)
        var gradCard = ovr.gradientCard ?: true
        var gradBg = ovr.gradientBg ?: false
        var curStrength = (ovr.gradientStrength ?: 50).coerceIn(5, 100)
        var curAngle = (ovr.gradientAngle ?: eff.gradientAngle).coerceIn(0, 360)
        fun saveGrad(rebuild: Boolean = false) {
            save(ovr.copy(gradientOn = true, gradientCard = gradCard, gradientBg = gradBg,
                gradientStrength = curStrength, gradientAngle = curAngle), rebuild)
        }
        val gradRow = LinearLayout(ctx)
        gradRow.orientation = LinearLayout.HORIZONTAL
        gradRow.gravity = Gravity.CENTER_VERTICAL
        gradRow.layoutParams = lp(8)
        gradRow.setPadding(0, 0, dp(4), 0)
        val grad = CheckBox(ctx)
        grad.text = Tr.t("Градиент")
        grad.textSize = 14f
        grad.setTextColor(pal.textPrimary)
        grad.isChecked = gradOn
        gradRow.addView(grad)
        if (gradOn) {
            val cardCb = CheckBox(ctx)
            cardCb.text = Tr.t("Карточка")
            cardCb.textSize = 14f
            cardCb.setTextColor(pal.textPrimary)
            cardCb.isChecked = gradCard
            val clp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            clp.leftMargin = dp(8)
            cardCb.layoutParams = clp
            cardCb.setOnCheckedChangeListener { _, v -> gradCard = v; saveGrad() }
            gradRow.addView(cardCb)
            val bgCb = CheckBox(ctx)
            bgCb.text = Tr.t("Фон")
            bgCb.textSize = 14f
            bgCb.setTextColor(pal.textPrimary)
            bgCb.isChecked = gradBg
            val blp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            blp.leftMargin = dp(8)
            bgCb.layoutParams = blp
            bgCb.setOnCheckedChangeListener { _, v -> gradBg = v; saveGrad() }
            gradRow.addView(bgCb)
        }
        gradRow.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        gradRow.addView(InfoTipUi.makeIcon(host, "Градиент", TIP_GRADIENT))
        grad.setOnCheckedChangeListener { _, v ->
            if (v) {
                gradCard = true
                gradBg = false
                save(ovr.copy(gradientOn = true, gradientCard = true, gradientBg = false,
                    gradientStrength = curStrength, gradientAngle = curAngle), true)
            } else {
                save(ovr.copy(gradientOn = false, gradientCard = false, gradientBg = false), true)
            }
        }
        box.addView(gradRow)
        if (gradOn) {
            box.addView(slider("Сила градиента", 5, 100, curStrength, "%") { v ->
                curStrength = v
                saveGrad()
            }.row)
            box.addView(slider("Направление градиента", 0, 360, curAngle, "°") { v ->
                curAngle = v
                saveGrad()
            }.row)
            note("Направление: 0° — светлее сверху, 90° — слева, 180° — снизу, 270° — справа.")
        }

        // ---------- 8. Карточка профиля ----------
        val titleRow = LinearLayout(ctx)
        titleRow.orientation = LinearLayout.HORIZONTAL
        titleRow.gravity = Gravity.CENTER_VERTICAL
        titleRow.layoutParams = lp(18)
        val title = TextView(ctx)
        title.text = Tr.t("Карточка профиля")
        title.textSize = 15f
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.setTextColor(pal.textPrimary)
        titleRow.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(InfoTipUi.makeIcon(host, "Карточка профиля", TIP_CARD))
        box.addView(titleRow)

        // «Прозрачность»: 0 % — карточка плотная, 100 % — совсем прозрачная
        // (в теме хранится плотность, поэтому значение переворачиваем).
        val curOpacity = eff.cardAlpha.coerceIn(0, 100)
        val transparency = slider("Прозрачность карточки", 0, 100, 100 - curOpacity, "%") { v ->
            save(ovr.copy(cardAlpha = (100 - v).coerceIn(0, 100)), false)
        }
        box.addView(transparency.row)
        // При матовости карточка всегда плотная — ползунок прозрачности не действует.
        transparency.setEnabled(curOpacity >= 0 && eff.matte == 0)
        box.addView(slider("Матовость карточки", 0, 100, eff.matte, "%") { v ->
            save(ovr.copy(matte = v), false)
            transparency.setEnabled(v == 0)
        }.row)
        box.addView(slider("Скругление углов", 0, 28, eff.cardRadius, "dp") { v ->
            save(ovr.copy(cardRadius = v), false)
        }.row)
        box.addView(slider("Толщина обводки", 0, 4, eff.cardStroke, "dp") { v ->
            save(ovr.copy(cardStroke = v), false)
        }.row)

        // Одна галка на папки и окантовку меток; ползунок яркости окантовки — при включённой.
        val accentBoth = eff.folderAccent || eff.tagAccent
        box.addView(checkRow(
            "Папки на карточке и окантовку меток — в акцентный цвет", accentBoth, 0,
            "Папки и окантовка меток", TIP_ACCENT
        ) { checked ->
            save(ovr.copy(folderAccent = checked, tagAccent = checked), true)
        })
        if (accentBoth) {
            box.addView(slider("Яркость окантовки меток", -100, 100, eff.tagBorder, "") { v ->
                save(ovr.copy(folderAccent = true, tagAccent = true, tagBorder = v), false)
            }.row)
        }
    }
}
