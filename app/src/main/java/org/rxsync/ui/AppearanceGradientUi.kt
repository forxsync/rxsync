package org.rxsync.ui

import android.widget.CheckBox
import org.rxsync.app.R

/** Градиент: галки «Градиент», «Карточка», «Фон» и ползунки силы и угла. */
internal object AppearanceGradientUi {

    private val TIP_GRADIENT = R.string.appearance_tip_gradient

    fun build(b: AppearanceBuild) {
        val ctx = b.ctx
        val pal = b.pal
        val eff = b.eff
        val gradOn = b.ovr.gradientOn ?: (eff.cardGradient > 0 || eff.bgGradient > 0)
        var gradCard = b.ovr.gradientCard ?: true
        var gradBg = b.ovr.gradientBg ?: false
        var curStrength = (b.ovr.gradientStrength ?: 50).coerceIn(5, 100)
        var curAngle = (b.ovr.gradientAngle ?: eff.gradientAngle).coerceIn(0, 360)
        fun saveGrad(rebuild: Boolean = false) {
            b.save(AppearanceState.setGradientValues(b.ovr, gradCard, gradBg, curStrength, curAngle), rebuild)
        }
        // Галки «Градиент», «Карточка», «Фон» переносятся по ширине (WrapRow).
        val gradRow = WrapRow(ctx)
        gradRow.layoutParams = b.lp(8)
        gradRow.setPadding(0, 0, b.dp(4), 0)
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
        gradRow.addView(InfoTipUi.makeIcon(b.host, R.string.appearance_gradient, TIP_GRADIENT))
        grad.setOnCheckedChangeListener { _, v ->
            if (v) {
                gradCard = true
                gradBg = false
            }
            b.save(AppearanceState.setGradient(b.ovr, v, curStrength, curAngle), true)
        }
        b.box.addView(gradRow)
        if (gradOn) {
            b.box.addView(b.slider(R.string.appearance_gradient_strength, 5, 100, curStrength, "%") { v ->
                curStrength = v
                saveGrad()
            }.row)
            b.box.addView(b.slider(R.string.appearance_gradient_angle, 0, 360, curAngle, "°") { v ->
                curAngle = v
                saveGrad()
            }.row)
            b.note(R.string.appearance_gradient_note)
        }
    }
}
