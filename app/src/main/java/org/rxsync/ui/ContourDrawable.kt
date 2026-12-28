package org.rxsync.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Второй слой под элементом: сначала рисуется такая же фигура, сдвинутая на (dx, dy)
 * и расширенная на expand, затем поверх неё — основная фигура; виден только выступ.
 *
 * Всё рисуется внутри границ вида: система обрезает фон по границам вида, поэтому
 * основная фигура ужимается на [padLeft]/[padTop]/[padRight]/[padBottom], а выступ
 * занимает освободившееся место. Вид получает те же отступы (см. ThemePaint.applyContour),
 * так что содержимое остаётся на месте относительно основной фигуры.
 */
class ContourDrawable(
    base: Drawable,
    private val color: Int,
    private val radiusPx: Float,
    private val oval: Boolean,
    private val dx: Float,
    private val dy: Float,
    private val expand: Float
) : DrawableWrapper(base) {

    val padLeft: Int = ceil(max(0f, expand - dx)).toInt()
    val padTop: Int = ceil(max(0f, expand - dy)).toInt()
    val padRight: Int = ceil(dx + expand).toInt()
    val padBottom: Int = ceil(dy + expand).toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = this@ContourDrawable.color
    }
    private val main = Path()
    private val back = Path()

    val base: Drawable?
        get() = drawable

    override fun draw(canvas: Canvas) {
        val b = bounds
        val l = (b.left + padLeft).toFloat()
        val t = (b.top + padTop).toFloat()
        val r = (b.right - padRight).toFloat()
        val bt = (b.bottom - padBottom).toFloat()
        val d = drawable
        if (d == null || r - l <= 0f || bt - t <= 0f) {
            d?.setBounds(b)
            d?.draw(canvas)
            return
        }
        val rad = min(radiusPx, min(r - l, bt - t) / 2f)
        main.reset()
        back.reset()
        if (oval) {
            main.addOval(l, t, r, bt, Path.Direction.CW)
            back.addOval(
                l - expand + dx, t - expand + dy,
                r + expand + dx, bt + expand + dy, Path.Direction.CW
            )
        } else {
            main.addRoundRect(l, t, r, bt, rad, rad, Path.Direction.CW)
            val rr = rad + expand
            back.addRoundRect(
                l - expand + dx, t - expand + dy,
                r + expand + dx, bt + expand + dy, rr, rr, Path.Direction.CW
            )
        }
        if (back.op(main, Path.Op.DIFFERENCE)) {
            canvas.drawPath(back, paint)
        }
        d.setBounds(l.toInt(), t.toInt(), r.toInt(), bt.toInt())
        d.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        super.setAlpha(alpha)
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        super.setColorFilter(colorFilter)
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
