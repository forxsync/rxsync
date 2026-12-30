package org.rxsync.ui

import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView

/**
 * Аниматор списка карточек профилей. Смена и появление карточки в стандартном аниматоре
 * проходят через прозрачность (alpha) самой карточки и заканчиваются полностью непрозрачной
 * карточкой; той же прозрачностью задано приглушение неактивного профиля, и оно пропадало
 * до следующей перерисовки карточки. Обе анимации выключены: карточка перерисовывается
 * на месте с той прозрачностью, что задана при привязке.
 */
internal class ProfileItemAnimator : DefaultItemAnimator() {

    init {
        supportsChangeAnimations = false
    }

    /** Без анимации появления: прозрачность карточки остаётся заданной при привязке. */
    override fun animateAdd(holder: RecyclerView.ViewHolder): Boolean = false
}
