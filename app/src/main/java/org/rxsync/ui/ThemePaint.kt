package org.rxsync.ui

import android.graphics.Color
import kotlin.math.roundToInt
import org.rxsync.app.R
import org.rxsync.data.ThemeData

/**
 * Отрисовка по теме: тени текста и видов, второй слой-контур, подмена статических
 * цветов из разметки, перекраска видов. Действующая тема и палитра — в [AppTheme].
 */
object ThemePaint {

    // ---------- тень текста ----------

    /**
     * Цвет тени для цвета текста. Без тон-поправки (tone = 0) тень подбирается сама:
     * у чёрного текста — средне-серая, у белого — светло-серая, у цветного — темнее
     * своего оттенка. Ползунок «Тон тени текста» сдвигает её к белому (−100) или чёрному (+100).
     */
    fun textShadowColorFor(textColor: Int, alphaPct: Int, tone: Int, onDark: Boolean = false): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(textColor or 0xFF000000.toInt(), hsv)
        var base: Int
        if (hsv[1] < 0.18f) {
            base = when {
                hsv[2] < 0.4f -> 0xFF6E6E6E.toInt()
                // На тёмном фоне у светлого текста тень — белая копия, а не серая.
                hsv[2] > 0.7f -> if (onDark) 0xFFFFFFFF.toInt() else 0xFFC9C9C9.toInt()
                else -> if (onDark) 0xFFFFFFFF.toInt() else 0xFF9E9E9E.toInt()
            }
        } else if (onDark && hsv[2] >= 0.4f) {
            // Цветной текст на тёмном: тень светлее и бледнее самого текста.
            hsv[2] = (hsv[2] * 1.05f + 0.10f).coerceAtMost(1f)
            hsv[1] = (hsv[1] * 0.9f).coerceAtMost(1f)
            base = ThemeColors.blend(Color.HSVToColor(hsv), 0xFFFFFFFF.toInt(), 0.30f)
        } else {
            hsv[2] = (hsv[2] * 0.62f).coerceAtLeast(0.12f)
            hsv[1] = (hsv[1] * 1.05f).coerceAtMost(1f)
            base = Color.HSVToColor(hsv)
        }
        val tn = tone.coerceIn(-100, 100)
        if (tn > 0) base = ThemeColors.blend(base, 0xFF000000.toInt(), tn / 100f)
        else if (tn < 0) base = ThemeColors.blend(base, 0xFFFFFFFF.toInt(), -tn / 100f)
        val a = alphaPct.coerceIn(0, 100) * 255 / 100
        return ThemeColors.withAlpha(base, a)
    }

    /** Ставит тень из темы одному TextView; при плотности 0 — снимает тень. */
    fun applyTextShadow(tv: android.widget.TextView, density: Float) {
        val s = AppTheme.theme()
        val a = s.textShadowAlpha.coerceIn(0, 100)
        if (a <= 0) {
            tv.setShadowLayer(0f, 0f, 0f, 0)
            return
        }
        val dx = s.textShadowDx * density
        val dy = s.textShadowDy * density
        if (AppTheme.palette().dark && !s.oldRules) {
            // Тёмный фон: тень светлая, плотная и почти без размытия — буква выглядит
            // двойной (чёткая светлая копия чуть правее и ниже). Широкое размытие на
            // тёмном фоне даёт «пухлые», расплывчатые буквы.
            val dense = (a * 3 / 2 + 20).coerceIn(0, 100)
            tv.setShadowLayer(
                Math.max(1f, 0.6f * density),
                dx, dy,
                textShadowColorFor(tv.currentTextColor, dense, s.textShadowTone, onDark = true)
            )
        } else {
            tv.setShadowLayer(
                Math.max(1f, 1.5f * density),
                dx, dy,
                textShadowColorFor(tv.currentTextColor, a, s.textShadowTone)
            )
        }
    }

    // ---------- тени карточки, кнопок, меток и папок ----------

    /** Цвет тени по силе из темы: в темной теме — светлая (свечение), в светлой — чёрная. */
    fun shadowColorFor(pct: Int, dark: Boolean): Int {
        val p = pct.coerceIn(0, 100)
        return if (dark) Color.argb((110f * p / 100f).roundToInt(), 255, 255, 255)
        else Color.argb((170f * p / 100f).roundToInt(), 0, 0, 0)
    }

    /**
     * Тень по высоте (dp) через elevation + собственный контур (roundRect или овал).
     * Контур рисуем сами: у фона-фигуры он бывает без скругления, и тень пропадает.
     */
    fun applyShadow(
        v: android.view.View,
        density: Float,
        elevationDp: Int,
        radiusPx: Float,
        oval: Boolean = false
    ) {
        val s = AppTheme.theme()
        val pal = AppTheme.palette()
        v.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                if (view.width == 0 || view.height == 0) return
                if (oval) outline.setOval(0, 0, view.width, view.height)
                else outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        v.clipToOutline = false
        v.elevation = elevationDp.coerceAtLeast(0) * density
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val c = shadowColorFor(s.shadowAlpha, pal.dark)
            v.outlineSpotShadowColor = c
            v.outlineAmbientShadowColor = c
        }
        v.invalidateOutline()
        if (elevationDp > 0 && s.shadowAlpha > 0) unclip(v)
    }

    /**
     * Снимает обрезание тени у родителей вверх по дереву. Списки и прокрутку
     * не трогаем: иначе их содержимое при листании вылезает за свои границы.
     */
    fun unclip(v: android.view.View) {
        // Снимаем обрезание только у контейнеров, помеченных в разметке тегом
        // «themeunclip» (карточка профиля, верхняя строка).
        // Списки, прокрутку и корень экрана не трогаем: иначе содержимое при
        // листании вылезает за свои границы и наезжает на соседние блоки.
        var p = v.parent
        var depth = 0
        while (p is android.view.ViewGroup && depth++ < 8) {
            if (p.tag == "themeunclip") p.clipChildren = false
            p = p.parent
        }
    }

    /** Тень карточки (высота shadowElevation) — по контуру фона-фигуры или скруглению темы. */
    fun applyCardShadow(v: android.view.View, density: Float) {
        val s = AppTheme.theme()
        val shape = ThemeResources.shapeOf(v.background)
        applyShadow(
            v, density, s.shadowElevation,
            shape?.radiusPx ?: (s.cardRadius * density), shape?.oval == true
        )
    }

    /** Тень элемента (кнопки, метки, плашки, папки) высотой itemShadowElevation. */
    fun applyItemShadow(v: android.view.View, density: Float, radiusDp: Int = -100) {
        val s = AppTheme.theme()
        val shape = ThemeResources.shapeOf(v.background)
        val r = shape?.radiusPx ?: ((if (radiusDp == -100) s.cardRadius else radiusDp) * density)
        applyShadow(v, density, s.itemShadowElevation, r, shape?.oval == true)
    }

    // ---------- второй слой под элементами (сдвинутый контур) — в ThemeContour ----------

    /** Второй слой под фоном-фигурой: сдвинутый и расширенный контур (см. [ThemeContour]). */
    fun applyContour(v: android.view.View, density: Float) = ThemeContour.applyContour(v, density)

    // ---------- подмена статических цветов и перекраска — в ThemeRepaint ----------

    /** Цвет из разметки, замененный цветом палитры по совпадению с исходным (см. [ThemeRepaint]). */
    fun mapStaticColor(c: Int): Int? = ThemeRepaint.mapStaticColor(c)

    /** Полный проход по виду: цвета, фоны, второй слой, тени, тень текста. */
    fun applyShadows(v: android.view.View, density: Float, allowed: Boolean) =
        ThemeRepaint.applyShadows(v, density, allowed)

    /** Фильтр «чёрно-белое»: полностью убирает цвет у значка. */
    fun monoFilter(): android.graphics.ColorFilter {
        val m = android.graphics.ColorMatrix()
        m.setSaturation(0f)
        return android.graphics.ColorMatrixColorFilter(m)
    }

    /** Цвет линии под полем ввода: в фокусе — акцент темы, без фокуса — цвет подсказок. */
    fun fieldTint(p: Palette): android.content.res.ColorStateList {
        val states = arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf())
        return android.content.res.ColorStateList(states, intArrayOf(p.accent, p.textSecondary))
    }

    /** Цвет галок и радиокнопок: акцент темы, у выключенных — серый. */
    fun compoundTint(): android.content.res.ColorStateList {
        val p = AppTheme.palette()
        val states = arrayOf(
            intArrayOf(-android.R.attr.state_enabled),
            intArrayOf()
        )
        // В простом виде неактивная галка — приглушённым акцентом (в «Терминале» зеленоватым).
        val off = if (AppTheme.theme().plain != ThemeData.PLAIN_NONE) ThemeColors.blend(p.accent, p.bg, 0.55f) else p.idle
        val colors = intArrayOf(off, p.accent)
        return android.content.res.ColorStateList(states, colors)
    }

    /** Фон всплывающего окна (AlertDialog) по теме — как фон карточек. */
    fun dialogBackground(density: Float): android.graphics.drawable.Drawable = cardShape(density)

    /** Фон выпадающего списка по теме — как фон карточек. */
    fun popupBackground(density: Float): android.graphics.drawable.Drawable = cardShape(density)

    private fun cardShape(density: Float): android.graphics.drawable.Drawable {
        val s = AppTheme.theme()
        val pal = AppTheme.palette()
        val radius = s.cardRadius * density
        val g = ThemeShape(cardShadow = false, itemShadow = false, oval = false, radiusPx = radius)
        g.shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        g.cornerRadius = radius
        if (pal.cardGradient) {
            g.orientation = ThemeColors.gradientOrientation(s.gradientAngle)
            g.colors = intArrayOf(pal.cardTop, pal.cardBottom)
        } else {
            g.setColor(pal.card)
        }
        if (s.cardStroke > 0) g.setStroke(Math.max(1, Math.round(s.cardStroke * density)), if (pal.cardGradient) pal.cardEdge else pal.cardStroke)
        return g
    }
}
