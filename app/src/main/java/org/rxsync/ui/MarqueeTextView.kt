package org.rxsync.ui

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/**
 * Название профиля на карточке: если текст не помещается по ширине, он медленно
 * «едет» влево, задерживается в конце, возвращается и снова стоит в начале.
 * Если помещается — стоит на месте. Скорость и паузы — в dp, от размера экрана не зависят.
 */
class MarqueeTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle
) : AppCompatTextView(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val speedPxPerSec = 26f * density
    private val holdMs = 1600L
    private val gapPx = 24f * density

    private var offset = 0f
    private var maxOffset = 0f
    private var forward = true
    private var holdUntil = 0L
    private var lastTick = 0L
    private var running = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            tick()
            postDelayed(this, 16)
        }
    }

    private fun measureOverflow() {
        val avail = width - paddingLeft - paddingRight
        if (avail <= 0) {
            maxOffset = 0f
            offset = 0f
            return
        }
        val full = paint.measureText(text?.toString() ?: "")
        maxOffset = if (full > avail) full - avail + gapPx else 0f
        if (maxOffset <= 0f) offset = 0f
    }

    private fun tick() {
        if (!isShown) {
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
        if (maxOffset <= 0f) return
        if (now < holdUntil) return
        if (forward) {
            offset += speedPxPerSec * dt
            if (offset >= maxOffset) {
                offset = maxOffset
                forward = false
                holdUntil = now + holdMs
            }
        } else {
            offset -= speedPxPerSec * dt
            if (offset <= 0f) {
                offset = 0f
                forward = true
                holdUntil = now + holdMs
            }
        }
        invalidate()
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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        measureOverflow()
    }

    override fun setText(text: CharSequence?, type: BufferType?) {
        super.setText(text, type)
        offset = 0f
        forward = true
        holdUntil = SystemClock.uptimeMillis() + holdMs
        post { measureOverflow() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        measureOverflow()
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

    override fun onDraw(canvas: Canvas) {
        if (maxOffset <= 0f || offset <= 0f) {
            super.onDraw(canvas)
            return
        }
        // В режиме прокрутки текст рисуется целиком со сдвигом: штатная разметка
        // TextView обрезает строку по ширине, и доехать до конца было бы нечем.
        val txt = text ?: return
        val base = layout?.getLineBaseline(0)?.toFloat()
            ?: ((height + paddingTop - paddingBottom) / 2f - (paint.descent() + paint.ascent()) / 2f)
        canvas.drawText(txt, 0, txt.length, paddingLeft - offset, base, paint)
    }
}
