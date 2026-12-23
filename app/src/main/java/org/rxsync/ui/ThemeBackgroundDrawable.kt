package org.rxsync.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import org.rxsync.data.ThemeData
import java.util.Random

/**
 * Фон приложения из темы: цвет, поверх него (по желанию) полосы и шум.
 * Рисуется как обычный Drawable: фон окна.
 */
class ThemeBackgroundDrawable(
    private val density: Float,
    var theme: ThemeData,
    var palette: Palette
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }
    private val noisePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var noiseShader: BitmapShader? = null
    private var noiseKey = ""

    /** Обновляет палитру и параметры (когда тема поменялась). */
    fun set(theme: ThemeData, palette: Palette) {
        this.theme = theme
        this.palette = palette
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (theme.bgGradient > 0) {
            // Градиент: светлее в начале направления (0° — сверху), темнее в конце.
            val ang = Math.toRadians(theme.gradientAngle.toDouble())
            val dx = Math.sin(ang).toFloat()
            val dy = Math.cos(ang).toFloat()
            val cx = (b.left + b.right) / 2f
            val cy = (b.top + b.bottom) / 2f
            val half = Math.abs(dx) * b.width() / 2f + Math.abs(dy) * b.height() / 2f
            fillPaint.shader = android.graphics.LinearGradient(
                cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half,
                palette.bgTop, palette.bgBottom, android.graphics.Shader.TileMode.CLAMP
            )
        } else {
            fillPaint.shader = null
            fillPaint.color = palette.bg
        }
        canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), fillPaint)

        if (theme.stripes.enabled && theme.stripes.alpha > 0) drawStripes(canvas, b)
        if (theme.noise.enabled && theme.noise.alpha > 0 && theme.noise.density > 0) drawNoise(canvas, b)
    }

    private fun drawStripes(canvas: Canvas, b: Rect) {
        val step = (theme.stripes.step * density).coerceAtLeast(2f)
        val half = step / 2f
        stripePaint.color = palette.stripe
        stripePaint.strokeWidth = half
        val cx = (b.left + b.right) / 2f
        val cy = (b.top + b.bottom) / 2f
        val radius = kotlin.math.sqrt(((b.width() * b.width() + b.height() * b.height()) / 4.0)).toFloat() + step
        val save = canvas.save()
        canvas.rotate(theme.stripes.angle.toFloat(), cx, cy)
        canvas.clipRect(cx - radius, cy - radius, cx + radius, cy + radius)
        var y = cy - radius
        while (y <= cy + radius) {
            canvas.drawLine(cx - radius, y, cx + radius, y, stripePaint)
            y += step
        }
        canvas.restoreToCount(save)
    }

    /**
     * Шум: мелкие точки «соль-перец» по всему фону. Плитка из случайных пикселей
     * (не сетка и не квадраты), поэтому узор не распадается на блоки.
     */
    private fun drawNoise(canvas: Canvas, b: Rect) {
        val shader = noiseShader() ?: return
        noisePaint.shader = shader
        canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), noisePaint)
    }

    private fun noiseShader(): BitmapShader? {
        val n = theme.noise
        val dens = n.density.coerceIn(0, 100)
        val alpha = n.alpha.coerceIn(0, 100)
        val scale = n.scale.coerceIn(1, 4)
        val key = dens.toString() + "|" + alpha + "|" + scale + "|" + palette.dark
        if (key == noiseKey && noiseShader != null) return noiseShader
        val size = 192
        val bmp = try {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            return null
        }
        val px = IntArray(size * size)
        val rnd = java.util.Random(System.nanoTime())
        val chance = dens / 100f
        val baseA = alpha * 255 / 100
        for (i in px.indices) {
            if (rnd.nextFloat() < chance) {
                // Точка светлее или темнее фона, сила — случайная от половины до полной.
                val a = (baseA * (0.5f + rnd.nextFloat() * 0.5f)).toInt().coerceIn(0, 255)
                val white = rnd.nextBoolean()
                px[i] = if (white) ((a shl 24) or 0x00FFFFFF) else (a shl 24)
            } else {
                px[i] = 0
            }
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        if (scale > 1) {
            val m = Matrix()
            m.setScale(scale.toFloat(), scale.toFloat())
            shader.setLocalMatrix(m)
        }
        noiseShader = shader
        noiseKey = key
        return shader
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        fun create(context: Context, theme: ThemeData, palette: Palette): ThemeBackgroundDrawable =
            ThemeBackgroundDrawable(context.resources.displayMetrics.density, theme, palette)
    }
}
