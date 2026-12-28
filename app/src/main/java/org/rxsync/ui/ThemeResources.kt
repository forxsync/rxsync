package org.rxsync.ui

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.drawable.GradientDrawable
import org.rxsync.data.ThemeData
import java.util.WeakHashMap

/**
 * Фигура из темы. [cardShadow] — фон карточки (тень высотой карточки),
 * [itemShadow] — кнопка, метка, плашка или значок папки (тень высотой элементов).
 * [oval] и [radiusPx] — форма контура для тени.
 */
class ThemeShape(
    val cardShadow: Boolean = false,
    val itemShadow: Boolean = false,
    val oval: Boolean = false,
    val radiusPx: Float = 0f,
    /**
     * Цвет самого объекта (рамки, а если её нет — заливки) для второго слоя-тени:
     * 0 — второго слоя у этого вида нет. Тень рисуется в этот цвет, но темнее
     * на светлом фоне и светлее на тёмном (см. ThemeColors.shadowOf).
     */
    val contourColor: Int = 0,
    /** Кнопка-акцент (круглый запуск, «+»): значок в ней красится под вид кнопок. */
    val btn: Boolean = false,
    /**
     * Цвет текста плашки («Ошибка», «Без ошибок», …) из палитры: по нему ThemePaint
     * отличает плашку от обычной надписи и не перекрашивает её в акцент по значению
     * статического красного (у акцента и ошибки в светлых темах один и тот же #C62828).
     */
    val plateText: Int = 0
) : GradientDrawable()

/**
 * Обёртка ресурсов, которая отдаёт цвета @color/… из темы приложения
 * и скругляет фоны-фигуры (карточки, метки, рамки папок, плашки, кнопки, диалоги)
 * по настройке «Скругление углов».
 *
 * Lint советует ContextCompat/ResourcesCompat, но здесь это обёртка самих ресурсов:
 * методы вызывают super (обычные ресурсы) намеренно, чтобы вернуть неизменённый
 * ресурс, если тема его не перерисовывает.
 */
@SuppressLint("UseCompatLoadingForDrawables", "UseCompatLoadingForColorStateLists")
class ThemeResources(base: Resources) :
    Resources(base.assets, base.displayMetrics, base.configuration) {

    override fun getColor(id: Int): Int =
        AppTheme.colorFor(id) ?: super.getColor(id)

    override fun getColor(id: Int, theme: Theme?): Int =
        AppTheme.colorFor(id) ?: super.getColor(id, theme)

    override fun getColorStateList(id: Int): ColorStateList =
        AppTheme.colorFor(id)?.let { ColorStateList.valueOf(it) } ?: super.getColorStateList(id)

    override fun getColorStateList(id: Int, theme: Theme?): ColorStateList =
        AppTheme.colorFor(id)?.let { ColorStateList.valueOf(it) } ?: super.getColorStateList(id, theme)

    override fun getDrawable(id: Int): android.graphics.drawable.Drawable? =
        labDrawable(id, null) ?: super.getDrawable(id)

    override fun getDrawable(id: Int, theme: Theme?): android.graphics.drawable.Drawable? =
        labDrawable(id, theme) ?: super.getDrawable(id, theme)

    /** Фигуры, которые рисуются заново по параметрам темы (с общим скруглением). */
    private fun labDrawable(id: Int, theme: Theme?): android.graphics.drawable.Drawable? {
        val palette = AppTheme.palette()
        val s = AppTheme.theme()
        val dp = displayMetrics.density
        val radius = s.cardRadius * dp
        // Цвет второго слоя-тени — цвет самого объекта: рамка, а если рамки нет — заливка.
        fun ownColor(color: Int, strokeColor: Int, hasStroke: Boolean): Int {
            val c = if (hasStroke) strokeColor else color
            val rgb = c and 0x00FFFFFF
            return if ((c ushr 24) == 0 || rgb == 0) (palette.textSecondary and 0x00FFFFFF)
            else (rgb or 0xFF000000.toInt())
        }
        fun shape(
            color: Int,
            strokeColor: Int = 0,
            strokeDp: Float = 0f,
            card: Boolean = false,
            item: Boolean = false,
            oval: Boolean = false,
            contour: Boolean = false,
            btn: Boolean = false,
            plate: Int = 0
        ): GradientDrawable {
            val g = ThemeShape(
                cardShadow = card, itemShadow = item, oval = oval, radiusPx = radius,
                contourColor = if (contour) ownColor(color, strokeColor, strokeDp > 0f) else 0,
                btn = btn, plateText = plate
            )
            g.shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) g.cornerRadius = radius
            g.setColor(color)
            if (strokeDp > 0f) g.setStroke(Math.max(1, Math.round(strokeDp * dp)), strokeColor)
            return g
        }
        // Матовая карточка или градиент: непрозрачная заливка с мягким градиентом и светлым краем.
        val matte = palette.cardGradient
        // Простой вид: без украшений, кнопки — по выбранному виду (прямоугольные, квадратные, ссылки).
        val plain = s.plain != ThemeData.PLAIN_NONE
        val bs = s.btnStyle
        val link = bs == ThemeData.BTN_LINK
        val square = bs == ThemeData.BTN_SQUARE
        val folderAcc = s.folderAccent
        // Чёрно-белое (у фона или у акцента) — папки серые.
        val mono = s.bg.mono || s.accent.mono
        fun grayOf(c: Int): Int {
            val l = ThemeColors.luma(c)
            return ThemeColors.opaque(l, l, l)
        }
        fun folderBox(c0: Int): GradientDrawable {
            // По галке «…в акцентный цвет» папки — акцентного цвета, и в чёрно-белом режиме тоже.
            // В простом виде — тоже акцентом: только чёрный/белый/серый или зелёный терминала.
            val c = if (plain || folderAcc) palette.accentPure else if (mono) grayOf(c0) else c0
            if (s.lightCardButtons && palette.dark) {
                // «Темная по умолчанию Тест»: папки посветлее, чем в тёмной по умолчанию,
                // но не такие светлые, как на белой теме.
                val light = ThemeColors.blend(c, 0xFFFFFFFF.toInt(), 0.30f)
                return shape(ThemeColors.withAlpha(light, 80), ThemeColors.withAlpha(ThemeColors.blend(c, 0xFFFFFFFF.toInt(), 0.12f), 205), 1.4f, item = true, contour = true)
            }
            return shape(ThemeColors.withAlpha(c, 46), ThemeColors.withAlpha(c, 166), 1.4f, item = true, contour = true)
        }
        return when (id) {
            org.rxsync.app.R.drawable.card_bg -> {
                val g = shape(
                    palette.card,
                    if (matte) palette.cardEdge else palette.cardStroke,
                    s.cardStroke.toFloat(),
                    card = true,
                    contour = true
                )
                if (matte) {
                    g.orientation = ThemeColors.gradientOrientation(s.gradientAngle)
                    g.colors = intArrayOf(palette.cardTop, palette.cardBottom)
                } else {
                    val a = s.cardAlpha.coerceIn(0, 100) * 255 / 100
                    g.setColor((palette.card and 0x00FFFFFF) or (a shl 24))
                }
                g
            }
            org.rxsync.app.R.drawable.tag_bg ->
                if (plain) shape(0) else shape(0, palette.tagStroke, 1f, item = true, contour = true)
            org.rxsync.app.R.drawable.folder_box_gold ->
                if (plain) shape(0) else folderBox(0xFFD9A441.toInt())
            org.rxsync.app.R.drawable.folder_box_blue ->
                if (plain) shape(0) else folderBox(0xFF3E8FD6.toInt())
            org.rxsync.app.R.drawable.plate_ok ->
                if (plain) shape(0, plate = palette.ok)
                else shape(palette.okBg, palette.ok, 1f, item = true, contour = true, plate = palette.ok)
            org.rxsync.app.R.drawable.plate_err ->
                if (plain) shape(0, plate = palette.err)
                else shape(palette.errBg, palette.err, 1f, item = true, contour = true, plate = palette.err)
            org.rxsync.app.R.drawable.plate_warn ->
                if (plain) shape(0, plate = palette.warn)
                else shape(palette.warnBg, palette.warn, 1f, item = true, contour = true, plate = palette.warn)
            org.rxsync.app.R.drawable.plate_idle ->
                if (plain) shape(0, plate = palette.idle)
                else shape(palette.idleBg, palette.idle, 1f, item = true, contour = true, plate = palette.idle)
            org.rxsync.app.R.drawable.theme_btn_bg -> when {
                plain && link -> shape(0)
                plain && square -> shape(palette.accent, palette.accent, 1f, item = true)
                plain -> shape(0, palette.accent, 1f, item = true)
                else -> shape(ThemeColors.withAlpha(palette.accent, 40), palette.accent, 1f, item = true, contour = true)
            }
            org.rxsync.app.R.drawable.circle_add -> when {
                plain && link -> shape(0)
                plain -> shape(palette.accent, palette.accent, 1f, item = true)
                else -> shape(palette.accent, oval = true, item = true, contour = true)
            }
            org.rxsync.app.R.drawable.circle_run -> when {
                plain && link -> shape(0)
                plain && square -> shape(palette.accent, palette.accent, 1f, item = true, btn = true)
                plain -> shape(0, palette.accent, 1f, item = true, btn = true)
                else -> shape(palette.accentBg, palette.accent, 1f, oval = true, item = true, contour = true, btn = true)
            }
            org.rxsync.app.R.drawable.circle_tool -> when {
                plain && link -> shape(0)
                plain -> shape(0, palette.tagStroke, 1f, item = true)
                else -> shape(palette.toolBg, palette.tagStroke, 1f, oval = true, item = true, contour = true)
            }
            org.rxsync.app.R.drawable.theme_dialog_bg -> shape(palette.card)
            org.rxsync.app.R.drawable.theme_popup_bg -> shape(palette.card, palette.cardStroke, s.cardStroke.toFloat())
            else -> null
        }
    }

    companion object {
        private val cache = WeakHashMap<Resources, ThemeResources>()

        /** Фигура темы в фоне вида (с разворачиванием обёрток и слоёв). */
        fun shapeOf(d: android.graphics.drawable.Drawable?): ThemeShape? {
            var cur = d
            var guard = 0
            while (cur != null && guard++ < 6) {
                if (cur is ThemeShape) return cur
                cur = when (cur) {
                    is android.graphics.drawable.DrawableWrapper -> cur.drawable
                    is android.graphics.drawable.LayerDrawable ->
                        if (cur.numberOfLayers > 0) cur.getDrawable(0) else null
                    else -> null
                }
            }
            return null
        }

        /** Одна обёртка на исходные ресурсы, чтобы не создавать её на каждый вызов. */
        @Synchronized
        fun wrap(base: Resources): Resources {
            cache[base]?.let { return it }
            val w = ThemeResources(base)
            cache[base] = w
            return w
        }
    }
}
