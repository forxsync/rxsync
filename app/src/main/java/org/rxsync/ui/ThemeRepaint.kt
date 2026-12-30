package org.rxsync.ui

import org.rxsync.app.R
import org.rxsync.data.ThemeData

/**
 * Перекраска видов по теме: подмена статических цветов из разметки, цвета текста,
 * кнопок, полей ввода и значков, фоны-фигуры, списки и галки; общий проход по дереву вида.
 */
internal object ThemeRepaint {

    // ---------- подмена статических цветов из разметки ----------

    /**
     * Цвета в разметке (@color/lab_text_primary и т. п.) берутся из ресурсов напрямую
     * и не видят тему приложения. Здесь они заменяются на цвета палитры по совпадению
     * с исходными значениями из colors.xml.
     */
    internal fun mapStaticColor(c: Int): Int? {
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
    internal fun tryTint(body: () -> Unit) {
        try {
            body()
        } catch (ignored: Exception) {
        }
    }

    /** Перекрашивает текст и значки вида по палитре. */
    internal fun recolor(v: android.view.View) {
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
                val tint = ThemePaint.fieldTint(pal)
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
    internal fun refixBackground(v: android.view.View) {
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
    internal fun applyShadows(v: android.view.View, density: Float, allowed: Boolean) {
        refixBackground(v)
        recolor(v)
        if (v is android.widget.Spinner) {
            tryTint {
                v.setPopupBackgroundDrawable(ThemePaint.popupBackground(density))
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
                val tint = ThemePaint.compoundTint()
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
        if (shape != null && shape.contourColor != 0) ThemePaint.applyContour(v, density)
        if (shape != null && shape.cardShadow) ThemePaint.applyCardShadow(v, density)
        else if (shape != null && shape.itemShadow) ThemePaint.applyItemShadow(v, density)
        if (allowed && v is android.widget.TextView) ThemePaint.applyTextShadow(v, density)
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) applyShadows(v.getChildAt(i), density, allowed)
        }
    }

}
