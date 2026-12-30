package org.rxsync.ui

import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.rxsync.app.R

/** Карточка профиля: заголовок, прозрачность, матовость, скругление, окантовка и акцент. */
internal object AppearanceCardUi {

    private val TIP_CARD = R.string.appearance_tip_card
    private val TIP_ACCENT = R.string.appearance_tip_accent

    fun build(b: AppearanceBuild) {
        val ctx = b.ctx
        val pal = b.pal
        val eff = b.eff
        val titleRow = LinearLayout(ctx)
        titleRow.orientation = LinearLayout.HORIZONTAL
        titleRow.gravity = Gravity.CENTER_VERTICAL
        titleRow.layoutParams = b.lp(18)
        val title = TextView(ctx)
        title.text = ctx.getString(R.string.appearance_card)
        title.textSize = 15f
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.setTextColor(pal.textPrimary)
        titleRow.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(InfoTipUi.makeIcon(b.host, R.string.appearance_card, TIP_CARD))
        b.box.addView(titleRow)

        // «Прозрачность»: 0 % — карточка плотная, 100 % — совсем прозрачная
        // (в теме хранится плотность, поэтому значение переворачиваем).
        val curOpacity = eff.cardAlpha.coerceIn(0, 100)
        val transparency = b.slider(R.string.appearance_card_opacity, 0, 100, AppearanceState.transparencyFor(curOpacity), "%") { v ->
            b.save(b.ovr.copy(cardAlpha = AppearanceState.cardAlphaFor(v)), false)
        }
        b.box.addView(transparency.row)
        // При матовости карточка всегда плотная — ползунок прозрачности не действует.
        transparency.setEnabled(curOpacity >= 0 && eff.matte == 0)
        b.box.addView(b.slider(R.string.appearance_card_matte, 0, 100, eff.matte, "%") { v ->
            b.save(b.ovr.copy(matte = v), false)
            transparency.setEnabled(v == 0)
        }.row)
        b.box.addView(b.slider(R.string.appearance_card_radius, 0, 28, eff.cardRadius, "dp") { v ->
            b.save(b.ovr.copy(cardRadius = v), false)
        }.row)
        b.box.addView(b.slider(R.string.appearance_card_stroke, 0, 4, eff.cardStroke, "dp") { v ->
            b.save(b.ovr.copy(cardStroke = v), false)
        }.row)

        // Одна галка на папки и окантовку меток; ползунок яркости окантовки — при включённой.
        val accentBoth = eff.folderAccent || eff.tagAccent
        b.box.addView(b.checkRow(
            R.string.appearance_accent, accentBoth, 0,
            R.string.appearance_accent_title, TIP_ACCENT
        ) { checked ->
            b.save(AppearanceState.setAccent(b.ovr, checked), true)
        })
        if (accentBoth) {
            b.box.addView(b.slider(R.string.appearance_accent_brightness, -100, 100, eff.tagBorder, "") { v ->
                b.save(AppearanceState.setAccentBrightness(b.ovr, v), false)
            }.row)
        }
    }
}
