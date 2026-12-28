package org.rxsync.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.HorizontalScrollView

/**
 * Горизонтальный ряд меток на карточке: если содержимое не помещается по ширине,
 * ряд сам медленно прокручивается до конца, замирает, возвращается и повторяет.
 * Если помещается — стоит на месте. Пока пользователь касается ряда, автопрокрутка ждёт.
 */
class AutoScrollRow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.horizontalScrollViewStyle
) : HorizontalScrollView(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val speedPxPerSec = 22f * density
    private val holdMs = 1500L

    private var running = false
    private var forward = true
    private var holdUntil = 0L
    private var lastTick = 0L
    private var touchingUntil = 0L

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            tick()
            postDelayed(this, 16)
        }
    }

    private fun maxScroll(): Int {
        val child = getChildAt(0) ?: return 0
        return (child.width - (width - paddingLeft - paddingRight)).coerceAtLeast(0)
    }

    private fun start() {
        if (running) return
        running = true
        lastTick = 0L
        postDelayed(ticker, 16)
    }

    private fun stop() {
        running = false
        removeCallbacks(ticker)
    }

    private fun tick() {
        if (!isShown || maxScroll() <= 0) {
            lastTick = 0L
            return
        }
        val now = SystemClock.uptimeMillis()
        if (lastTick == 0L) {
            lastTick = now
            return
        }
        val dt = ((now - lastTick) / 1000f).coerceAtMost(0.05f)
        lastTick = now
        if (now < holdUntil || now < touchingUntil) return
        val max = maxScroll()
        val step = (speedPxPerSec * dt).toInt().coerceAtLeast(1)
        val x = scrollX
        if (forward) {
            val next = (x + step).coerceAtMost(max)
            scrollTo(next, 0)
            if (next >= max) {
                forward = false
                holdUntil = now + holdMs
            }
        } else {
            val next = (x - step).coerceAtLeast(0)
            scrollTo(next, 0)
            if (next <= 0) {
                forward = true
                holdUntil = now + holdMs
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: android.view.View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) start() else if (visibility != VISIBLE) stop()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // Если ряд после обновления меток стал короче — возвращаемся к началу.
        val max = maxScroll()
        if (max <= 0) {
            scrollTo(0, 0)
            forward = true
        } else if (scrollX > max) {
            scrollTo(max, 0)
        }
    }

    /** Нажатие на ряд не обрабатывается: он только прокручивается, но метод нужен для доступности. */
    override fun performClick(): Boolean = super.performClick()

    // Касание здесь — только пауза автопрокрутки; нажатия на карточку обрабатывает её корневой вид.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) {
            touchingUntil = SystemClock.uptimeMillis() + 2500L
        }
        return super.onTouchEvent(ev)
    }
}
