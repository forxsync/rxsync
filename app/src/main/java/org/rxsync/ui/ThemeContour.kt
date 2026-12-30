package org.rxsync.ui

/**
 * Второй слой под элементами темы: под фоном-фигурой рисуется такой же контур,
 * сдвинутый и расширенный; виден только его выступ. Цвет — акцент у карточек,
 * кнопок и папок, цвет текста у меток и плашек.
 */
internal object ThemeContour {

    // ---------- второй слой под элементами (сдвинутый контур) ----------

    /**
     * Второй слой: под фоном-фигурой рисуется такой же контур, сдвинутый на (dx, dy)
     * и расширенный на expand; виден только его выступ. Цвет — акцент у карточек,
     * кнопок и папок, цвет текста у меток и плашек.
     */
    internal fun applyContour(v: android.view.View, density: Float) {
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
    internal fun surfaceDark(v: android.view.View): Boolean {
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
    internal val contourPadding = java.util.WeakHashMap<android.view.View, IntArray>()

    internal fun setContourPadding(v: android.view.View, l: Int, t: Int, r: Int, b: Int) {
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

    internal fun restoreContourPadding(v: android.view.View) {
        val orig = contourPadding.remove(v) ?: return
        if (v.paddingLeft != orig[0] || v.paddingTop != orig[1] ||
            v.paddingRight != orig[2] || v.paddingBottom != orig[3]) {
            v.setPadding(orig[0], orig[1], orig[2], orig[3])
        }
    }

}
