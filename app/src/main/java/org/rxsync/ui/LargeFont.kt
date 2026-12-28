package org.rxsync.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Приспособление разметки к крупному системному шрифту (например, 200 %).
 * Горизонтальные строки, помеченные в разметке тегом «stacklarge», при крупном шрифте
 * становятся вертикальными: подпись и поле (или поле и кнопка) встают друг под другом,
 * иначе правый край обрезается. При обычном шрифте разметка не меняется.
 */
object LargeFont {

    /** Порог, с которого строки перестраиваются в столбик. */
    const val SCALE = 1.3f

    private const val TAG = "stacklarge"

    fun isLarge(ctx: Context): Boolean =
        ctx.resources.configuration.fontScale >= SCALE

    /** Обходит дерево вида и перестраивает помеченные строки. */
    fun stackTaggedRows(ctx: Context, root: View) {
        if (!isLarge(ctx)) return
        if (root is LinearLayout && root.tag == TAG) {
            stack(root)
            return
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) stackTaggedRows(ctx, root.getChildAt(i))
        }
    }

    private fun stack(row: LinearLayout) {
        row.orientation = LinearLayout.VERTICAL
        val gap = (8 * row.resources.displayMetrics.density).toInt()
        for (i in 0 until row.childCount) {
            val child = row.getChildAt(i)
            val lp = child.layoutParams as? LinearLayout.LayoutParams ?: continue
            if (lp.width == 0 || lp.weight > 0f) {
                lp.width = LinearLayout.LayoutParams.MATCH_PARENT
            }
            lp.weight = 0f
            lp.leftMargin = 0
            if (i > 0) lp.topMargin = maxOf(lp.topMargin, gap)
            child.layoutParams = lp
        }
    }
}
