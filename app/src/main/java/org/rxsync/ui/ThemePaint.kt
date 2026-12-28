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

    // ---------- второй слой под элементами (сдвинутый контур) ----------

    /**
     * Второй слой: под фоном-фигурой рисуется такой же контур, сдвинутый на (dx, dy)
     * и расширенный на expand; виден только его выступ. Цвет — акцент у карточек,
     * кнопок и папок, цвет текста у меток и плашек.
     */
    fun applyContour(v: android.view.View, density: Float) {
        val cur = v.background
        val shape = ThemeResources.shapeOf(cur)
        // Снять ранее поставленный слой, если он был.
        val base: android.graphics.drawable.Drawable? =
            if (cur is ContourDrawable) cur.base else cur
        fun clear() {
            if (cur is ContourDrawable) v.background = base
            restoreContourPadding(v)
        }
        if (shape == null || shape.contourColor == 0) {
            clear()
            return
        }
        val s = AppTheme.theme()
        val alpha = s.contourAlpha.coerceIn(0, 100)
        if (!s.contourEnabled || alpha <= 0 || shape.radiusPx < 0f) {
            clear()
            return
        }
        val expand = s.contourExpand.coerceIn(0, 4) * density
        val dx = s.contourDx.coerceIn(0, 8) * density
        val dy = s.contourDy.coerceIn(0, 8) * density
        if (dx == 0f && dy == 0f && expand == 0f) {
            clear()
            return
        }
        // Тень — всегда в цвет самого объекта: на светлом фоне темнее, на тёмном светлее.
        val color = ThemeColors.withAlpha(ThemeColors.shadowOf(shape.contourColor, surfaceDark(v)), alpha * 255 / 100)
        if (base != null) {
            // Второй слой рисуется внутри границ вида, поэтому вид получает те же
            // отступы, на которые ужата основная фигура: содержимое остаётся на месте.
            val layer = ContourDrawable(base, color, shape.radiusPx, shape.oval, dx, dy, expand)
            v.background = layer
            setContourPadding(v, layer.padLeft, layer.padTop, layer.padRight, layer.padBottom)
        }
    }

    /**
     * Тёмная ли поверхность под видом: у элементов на карточке — сама карточка,
     * у карточки и всего остального — основной фон. Смотрим вверх по родителям
     * до первой карточки (вид с фоном-карточкой).
     */
    private fun surfaceDark(v: android.view.View): Boolean {
        var p: android.view.ViewParent? = v.parent
        var depth = 0
        while (p != null && depth++ < 12) {
            val view = p as? android.view.View
            if (view != null) {
                val sh = ThemeResources.shapeOf(view.background)
                if (sh != null && sh.cardShadow) {
                    val cs: IntArray? = sh.colors
                    val c: Int = if (cs != null && cs.isNotEmpty()) cs[0]
                    else (sh.color?.defaultColor ?: 0)
                    return ThemeColors.luma(c) < 128
                }
            }
            p = p.parent
        }
        return AppTheme.palette().dark
    }

    /** Отступы видов с вторым слоем до добавки (запоминаются один раз на вид). */
    private val contourPadding = java.util.WeakHashMap<android.view.View, IntArray>()

    private fun setContourPadding(v: android.view.View, l: Int, t: Int, r: Int, b: Int) {
        val orig = contourPadding[v]
            ?: intArrayOf(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom)
                .also { contourPadding[v] = it }
        val nl = orig[0] + l
        val nt = orig[1] + t
        val nr = orig[2] + r
        val nb = orig[3] + b
        if (v.paddingLeft != nl || v.paddingTop != nt || v.paddingRight != nr || v.paddingBottom != nb) {
            v.setPadding(nl, nt, nr, nb)
        }
    }

    private fun restoreContourPadding(v: android.view.View) {
        val orig = contourPadding.remove(v) ?: return
        if (v.paddingLeft != orig[0] || v.paddingTop != orig[1] ||
            v.paddingRight != orig[2] || v.paddingBottom != orig[3]) {
            v.setPadding(orig[0], orig[1], orig[2], orig[3])
        }
    }

    // ---------- подмена статических цветов из разметки ----------

    /**
     * Цвета в разметке (@color/lab_text_primary и т. п.) берутся из ресурсов напрямую
     * и не видят тему приложения. Здесь они заменяются на цвета палитры по совпадению
     * с исходными значениями из colors.xml.
     */
    fun mapStaticColor(c: Int): Int? {
        val pal = AppTheme.palette()
        val rgb = c and 0x00FFFFFF
        return when (rgb) {
            0x1B1B1D -> pal.textPrimary
            0x6B6F78 -> pal.textSecondary
            0xC62828 -> pal.accent
            0x9E1414 -> pal.brand
            0x2E7D32 -> pal.ok
            0xB26A00 -> pal.warn
            0x757575 -> pal.idle
            0xE8E8EA -> pal.textPrimary
            0x000000 -> pal.textPrimary
            else -> null
        }
    }

    /** Окраска вида не обязательна: не поддержал свойство — вид остаётся как есть. */
    private inline fun tryTint(body: () -> Unit) {
        try {
            body()
        } catch (ignored: Exception) {
        }
    }

    /** Перекрашивает текст и значки вида по палитре. */
    private fun recolor(v: android.view.View) {
        val t = AppTheme.theme()
        val pal = AppTheme.palette()
        val plain = t.plain != ThemeData.PLAIN_NONE
        val square = plain && t.btnStyle == ThemeData.BTN_SQUARE
        val link = plain && t.btnStyle == ThemeData.BTN_LINK
        if (v is android.widget.Button) {
            // Кнопка AppCompat красит фон цветом темы (backgroundTint) и затирает нашу фигуру — снимаем.
            tryTint { v.backgroundTintList = null }
            // Простой вид: квадратная кнопка с заливкой — текст цветом фона, кнопка-ссылка —
            // подчёркнутый текст акцентом. Иначе — как обычно, текст акцентом.
            val want = if (square) pal.bg else pal.accent
            if (v.currentTextColor != want) v.setTextColor(want)
            val flags = v.paintFlags
            val nf = if (link) flags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                else flags and android.graphics.Paint.UNDERLINE_TEXT_FLAG.inv()
            if (nf != flags) v.paintFlags = nf
        } else if (v is android.widget.EditText) {
            // Поля ввода: текст из палитры во всех темах — цвет из стиля FieldInput статический
            // и в тёмной теме давал тёмный текст на тёмном фоне (блоки формы раздуваются
            // после общей перекраски экрана).
            val txt = pal.textPrimary
            if (v.currentTextColor != txt) v.setTextColor(txt)
            if (plain) {
                // Простой вид: подсказка — полупрозрачным текстом, линия под полем — акцентом.
                v.setHintTextColor(ThemeColors.withAlpha(txt, 150))
                val tint = android.content.res.ColorStateList.valueOf(pal.accent)
                tryTint { if (v.backgroundTintList != tint) v.backgroundTintList = tint }
            } else {
                val hint = pal.textSecondary
                if (v.currentHintTextColor != hint) v.setHintTextColor(hint)
                // Линия под полем: в фокусе — акцент темы, иначе — цвет подсказок (без этого
                // список цветов поля брался из темы разметки со статическим акцентом).
                val tint = fieldTint(pal)
                tryTint { if (v.backgroundTintList != tint) v.backgroundTintList = tint }
            }
        } else if (v is android.widget.TextView) {
            val cur = v.currentTextColor
            // Плашка статуса: цвет текста из палитры (ok / warn / err / idle) по её фону.
            // По значению цвета его не отличить от акцента: в светлых темах ошибка и акцент
            // оба #C62828, и подмена статических цветов делала «Ошибку» акцентной.
            val plate = ThemeResources.shapeOf(v.background)?.plateText ?: 0
            if (plate != 0) {
                if (cur != plate) v.setTextColor(plate)
            } else {
                val mapped = mapStaticColor(cur)
                if (mapped != null && mapped != cur) v.setTextColor(ThemeColors.withAlpha(mapped, (cur ushr 24) and 0xFF))
            }
        }
        if (v is android.widget.ImageView) {
            val tint = v.imageTintList
            if (tint != null) {
                val cur = tint.defaultColor
                var mapped = mapStaticColor(cur)
                // Значок на кнопке-запуске (круглая с заливкой в обычной теме): в простом виде
                // на квадратной кнопке с заливкой — цветом фона, на остальных — акцентом.
                val ps = (v.parent as? android.view.View)?.let { ThemeResources.shapeOf(it.background) }
                if (ps != null && ps.btn) mapped = if (square) pal.bg else pal.accent
                if (mapped != null && mapped != cur) {
                    v.imageTintList = android.content.res.ColorStateList.valueOf(mapped)
                }
            }
        }
    }

    /** Фон-фигура из разметки (помечен тегом «themebg:имя»): пересоздаём из темы. */
    private fun refixBackground(v: android.view.View) {
        val tag = v.tag
        if (tag is String && tag.startsWith("themebg:")) {
            val res = when (tag.removePrefix("themebg:")) {
                "card_bg" -> R.drawable.card_bg
                "tag_bg" -> R.drawable.tag_bg
                "folder_box_gold" -> R.drawable.folder_box_gold
                "folder_box_blue" -> R.drawable.folder_box_blue
                "plate_ok" -> R.drawable.plate_ok
                "plate_err" -> R.drawable.plate_err
                "plate_warn" -> R.drawable.plate_warn
                "plate_idle" -> R.drawable.plate_idle
                "theme_btn_bg" -> R.drawable.theme_btn_bg
                "circle_add" -> R.drawable.circle_add
                "circle_run" -> R.drawable.circle_run
                "circle_tool" -> R.drawable.circle_tool
                else -> 0
            }
            if (res != 0) v.setBackgroundResource(res)
        }
    }

    /** Полный проход по виду: цвета, фоны, второй слой, тени, тень текста. */
    fun applyShadows(v: android.view.View, density: Float, allowed: Boolean) {
        refixBackground(v)
        recolor(v)
        if (v is android.widget.Spinner) {
            tryTint {
                v.setPopupBackgroundDrawable(popupBackground(density))
                val a = v.adapter
                if (a != null && a !is ThemedSpinnerAdapter && a !is ThemedSpinnerArrayAdapter) {
                    // Подмена адаптера сбрасывает выбранный пункт на первый — возвращаем как был.
                    val pos = v.selectedItemPosition
                    v.adapter = ThemedSpinnerAdapter(a)
                    if (pos > 0) v.setSelection(pos)
                }
            }
        }
        if (v is android.widget.CompoundButton) {
            // Галки и радиокнопки красятся акцентом темы. Цвет из ресурсов темы
            // framework запоминает и после смены темы может оставить прежний акцент,
            // поэтому ставим свой список цветов из палитры (выключенные — серые).
            tryTint {
                val tint = compoundTint()
                if (v.buttonTintList != tint) v.buttonTintList = tint
            }
        }
        if (v is android.widget.ProgressBar && v !is android.widget.SeekBar) {
            // Полоса хода красится акцентом темы поверх дорожки цвета рамки карточки.
            tryTint {
                val acc = android.content.res.ColorStateList.valueOf(AppTheme.palette().accent)
                if (v.progressTintList != acc) v.progressTintList = acc
                val track = android.content.res.ColorStateList.valueOf(AppTheme.palette().cardStroke)
                if (v.progressBackgroundTintList != track) v.progressBackgroundTintList = track
            }
        }
        if (v is android.widget.SeekBar) {
            // Ползунок красится акцентом темы, а не статическим цветом из разметки.
            tryTint {
                val acc = android.content.res.ColorStateList.valueOf(AppTheme.palette().accent)
                if (v.progressTintList != acc) v.progressTintList = acc
                if (v.thumbTintList != acc) v.thumbTintList = acc
            }
        }
        val shape = ThemeResources.shapeOf(v.background)
        if (shape != null && shape.contourColor != 0) applyContour(v, density)
        if (shape != null && shape.cardShadow) applyCardShadow(v, density)
        else if (shape != null && shape.itemShadow) applyItemShadow(v, density)
        if (allowed && v is android.widget.TextView) applyTextShadow(v, density)
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) applyShadows(v.getChildAt(i), density, allowed)
        }
    }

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
