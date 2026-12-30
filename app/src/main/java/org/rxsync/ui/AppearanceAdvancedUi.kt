package org.rxsync.ui

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.rxsync.app.R

/**
 * Спойлер «Дополнительные настройки темы» и поправки под ним: сброс, чёрно-белое
 * и полосатый фон. Градиент — в [AppearanceGradientUi], карточка профиля — в
 * [AppearanceCardUi].
 */
internal object AppearanceAdvancedUi {

    /** Открыт ли спойлер «Дополнительные настройки темы» (помнится, пока жив экран). */
    @Volatile
    private var advancedOpen = false

    private val TIP_ADVANCED = R.string.appearance_tip_advanced
    private val TIP_MONO = R.string.appearance_tip_mono
    private val TIP_STRIPES = R.string.appearance_tip_stripes

    /**
     * Заголовок спойлера. true — спойлер открыт и поправки надо показать;
     * false — дальше блок не строится (простой вид — с примечанием, спойлер закрыт).
     */
    fun spoiler(b: AppearanceBuild): Boolean {
        val ctx = b.ctx
        val pal = b.pal
        val spoiler = LinearLayout(ctx)
        spoiler.orientation = LinearLayout.HORIZONTAL
        spoiler.gravity = Gravity.CENTER_VERTICAL
        spoiler.layoutParams = b.lp(12)
        spoiler.setPadding(0, b.dp(6), 0, b.dp(6))
        val spoilerTitle = TextView(ctx)
        spoilerTitle.text = ctx.getString(R.string.appearance_advanced)
        spoilerTitle.textSize = 15f
        spoilerTitle.setTypeface(spoilerTitle.typeface, Typeface.BOLD)
        spoilerTitle.setTextColor(pal.textPrimary)
        // Значок «i» — сразу за надписью, стрелка — у правого края.
        spoiler.addView(spoilerTitle)
        val tip = InfoTipUi.makeIcon(b.host, R.string.appearance_advanced, TIP_ADVANCED)
        // Размер — как у остальных значков «i» (26 dp вместе с полем нажатия).
        val tipLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        tipLp.width = tip.layoutParams?.width ?: (26 * b.density).toInt()
        tipLp.height = tip.layoutParams?.height ?: (26 * b.density).toInt()
        tipLp.leftMargin = b.dp(6)
        spoiler.addView(tip, tipLp)
        spoiler.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        val arrow = TextView(ctx)
        arrow.text = if (advancedOpen) "▾" else "▸"
        arrow.textSize = 16f
        arrow.setTextColor(pal.accent)
        arrow.setPadding(b.dp(8), 0, b.dp(2), 0)
        spoiler.addView(arrow)
        // В простом виде готовые темы и дополнительные настройки не действуют.
        spoiler.isEnabled = !b.simple
        spoiler.alpha = if (b.simple) 0.4f else 1f
        spoiler.setOnClickListener {
            if (b.simple) return@setOnClickListener
            advancedOpen = !advancedOpen
            b.onChange(true)
        }
        val line = View(ctx)
        line.setBackgroundColor(ThemeColors.withAlpha(pal.textPrimary, 51))
        val lineLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, b.dp(1))
        b.box.addView(spoiler)
        b.box.addView(line, lineLp)
        if (b.simple) {
            b.note(R.string.appearance_simple_note)
            return false
        }
        return advancedOpen
    }

    /** Кнопка сброса поправок к выбранной теме. */
    fun reset(b: AppearanceBuild) {
        val ctx = b.ctx
        val pal = b.pal
        val resetRow = LinearLayout(ctx)
        resetRow.orientation = LinearLayout.HORIZONTAL
        resetRow.gravity = Gravity.CENTER_VERTICAL
        resetRow.layoutParams = b.lp(8)
        val reset = Button(ctx)
        reset.text = ctx.getString(R.string.appearance_reset)
        reset.textSize = 14f
        reset.isAllCaps = false
        reset.minWidth = b.dp(120)
        reset.minimumWidth = b.dp(120)
        reset.minimumHeight = 0
        reset.minHeight = 0
        reset.setPadding(b.dp(16), 0, b.dp(16), 0)
        reset.setTextColor(pal.accent)
        reset.tag = "themebg:theme_btn_bg"
        reset.backgroundTintList = null
        reset.setBackgroundResource(R.drawable.theme_btn_bg)
        val rlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, b.dp(38))
        reset.layoutParams = rlp
        reset.setOnClickListener {
            AppTheme.setOverride(ctx, b.kind, null)
            b.onChange(true)
        }
        resetRow.addView(reset)
        val resetText = TextView(ctx)
        resetText.text = ctx.getString(R.string.appearance_reset_note)
        resetText.textSize = 12f
        resetText.setTextColor(pal.textSecondary)
        val tlp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        tlp.leftMargin = b.dp(12)
        resetRow.addView(resetText, tlp)
        b.box.addView(resetRow)
    }

    /** Чёрно-белое: сама настройка и (при включённой) цветные статусы. */
    fun mono(b: AppearanceBuild) {
        val eff = b.eff
        val mono = eff.bg.mono
        b.box.addView(b.checkRow(R.string.appearance_mono, mono, 0, R.string.appearance_mono, TIP_MONO) { checked ->
            b.save(AppearanceState.setMono(b.ovr, checked), true)
        })
        if (mono) {
            b.box.addView(b.checkRow(
                R.string.appearance_mono_status, !eff.monoStatus, 16,
                R.string.appearance_mono_status, R.string.appearance_tip_mono_status
            ) { checked ->
                b.save(AppearanceState.setStatusesColored(b.ovr, checked), false)
            })
        }
    }

    /** Полосатый фон: галка и два ползунка (шаг и плотность полос). */
    fun stripes(b: AppearanceBuild) {
        val stripesOn = b.eff.stripes.enabled
        b.box.addView(b.checkRow(R.string.appearance_stripes, stripesOn, 0, R.string.appearance_stripes, TIP_STRIPES) { checked ->
            b.save(AppearanceState.setStripes(b.ovr, checked), true)
        })
        if (stripesOn) {
            // Текущие значения держим в переменных: иначе второй ползунок возвращал бы
            // прежнее значение первого, и они «тянули» бы друг друга.
            var curStep = (b.ovr.stripesStep ?: 4).coerceIn(1, 10)
            var curAlpha = (b.ovr.stripesAlpha ?: 10).coerceIn(0, 30)
            b.box.addView(b.slider(R.string.appearance_stripes_step, 1, 10, curStep, "dp") { v ->
                curStep = v
                b.save(AppearanceState.setStripesValues(b.ovr, curStep, curAlpha), false)
            }.row)
            b.box.addView(b.slider(R.string.appearance_stripes_alpha, 0, 30, curAlpha, "%") { v ->
                curAlpha = v
                b.save(AppearanceState.setStripesValues(b.ovr, curStep, curAlpha), false)
            }.row)
        }
    }
}
