package org.rxsync.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone

/**
 * Ряд элементов, который переносит их на следующую строку, если они не помещаются
 * по ширине (при крупном системном шрифте, длинных переводах, в узком окне).
 * В отличие от LinearLayout.HORIZONTAL не обрезает правый край.
 */
class WrapRow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

    private val hGap = (4 * resources.displayMetrics.density).toInt().coerceAtLeast(1)
    private val vGap = (4 * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val maxWidth = if (widthMode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else widthSize

        var x = 0
        var y = 0
        var rowHeight = 0
        var usedWidth = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.isGone) continue
            child.measure(
                MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            )
            val w = child.measuredWidth
            val h = child.measuredHeight
            if (x > 0 && x + w > maxWidth) {
                // не помещается — на новую строку
                usedWidth = maxOf(usedWidth, x - hGap)
                x = 0
                y += rowHeight + vGap
                rowHeight = 0
            }
            x += w + hGap
            rowHeight = maxOf(rowHeight, h)
        }
        usedWidth = maxOf(usedWidth, x - hGap)
        val height = if (rowHeight == 0) 0 else y + rowHeight
        val w = if (widthMode == MeasureSpec.EXACTLY) widthSize else usedWidth.coerceAtMost(maxWidth)
        setMeasuredDimension(w, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxWidth = r - l
        var x = 0
        var y = 0
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.isGone) continue
            val w = child.measuredWidth
            val h = child.measuredHeight
            if (x > 0 && x + w > maxWidth) {
                x = 0
                y += rowHeight + vGap
                rowHeight = 0
            }
            child.layout(x, y, x + w, y + h)
            x += w + hGap
            rowHeight = maxOf(rowHeight, h)
        }
    }
}
